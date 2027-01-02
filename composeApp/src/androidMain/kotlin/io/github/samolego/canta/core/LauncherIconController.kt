package io.github.samolego.canta.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Changes only launcher entry components; the app package and its other activities stay enabled. */
internal class LauncherIconController(context: Context) {
    private val operationLock = Mutex()
    private val packageManager = context.packageManager
    private val ownPackageName = context.packageName
    private val preferences = context.getSharedPreferences("launcher_icon_visibility", Context.MODE_PRIVATE)

    suspend fun entries(): List<LauncherEntry> = withContext(Dispatchers.IO) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, PackageManager.MATCH_DISABLED_COMPONENTS)
        }
        val activities = matches.mapNotNull { resolveInfo ->
            val activity: ActivityInfo = resolveInfo.activityInfo ?: return@mapNotNull null
            val packageName = activity.packageName
            if (packageName == ownPackageName || !PACKAGE_NAME.matches(packageName) ||
                !COMPONENT_NAME.matches(activity.name)
            ) return@mapNotNull null
            val component = ComponentName(packageName, activity.name)
            val state = enabledState(component)
            val wasManaged = preferences.getStringSet(preferenceKey(packageName), emptySet()).orEmpty()
                .any { it.startsWith(component.flattenToString() + ":") }
            if (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && !activity.enabled && !wasManaged) {
                return@mapNotNull null
            }
            component to activity
        }
        val saved = activities.groupBy { it.first.packageName }.mapNotNull { (packageName, rows) ->
            val allComponents = rows.map { it.first }.distinct()
            val controlled = managedComponents(packageName).filter { it.component in allComponents }
            val activeComponents = allComponents.filter { enabledState(it) in ENABLED_STATES }
            val hidden = activeComponents.isEmpty() && controlled.isNotEmpty() &&
                allComponents.all { enabledState(it) in DISABLED_STATES }
            val supported = activeComponents.isNotEmpty() || controlled.isNotEmpty()
            val appName = rows.firstOrNull { enabledState(it.first) in ENABLED_STATES }?.second
                ?.loadLabel(packageManager)?.toString()
                ?: rows.first().second.loadLabel(packageManager).toString()
            LauncherEntry(
                packageName = packageName,
                appName = appName,
                componentName = rows.first().first.className,
                hidden = hidden,
                supported = supported,
            )
        }
        val savedPackages = saved.mapTo(HashSet()) { it.packageName }
        val hiddenPackages = preferences.all.keys.asSequence()
            .filter { it.startsWith(PREFERENCE_PREFIX) }
            .map { it.removePrefix(PREFERENCE_PREFIX) }
            .filter { it !in savedPackages }
            .mapNotNull { packageName ->
                val managed = managedComponents(packageName)
                if (managed.isEmpty() || managed.any { enabledState(it.component) !in DISABLED_STATES }) return@mapNotNull null
                val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString() }
                    .getOrNull() ?: packageName
                LauncherEntry(packageName, label, managed.first().component.className, hidden = true, supported = true)
            }.toList()
        (saved + hiddenPackages).distinctBy { it.packageName }.sortedBy { it.appName.lowercase() }
    }

    fun hidden(packageName: String): Boolean? {
        val components = launcherComponents(packageName) ?: return null
        if (components.isEmpty()) return null
        val managed = managedComponents(packageName).filter { it.component in components }
        if (managed.isEmpty() && components.all { enabledState(it) in DISABLED_STATES }) return null
        return managed.any { item ->
            when (item.status) {
                ManagedStatus.PENDING_DISABLE -> true
                ManagedStatus.DISABLED_BY_FEATURE, ManagedStatus.PENDING_RESTORE ->
                    enabledState(item.component) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
        }
    }

    suspend fun setHidden(
        packageName: String,
        userId: Int,
        hidden: Boolean,
        run: suspend (String) -> TweakRun,
    ): TweakRun = operationLock.withLock {
        val components = launcherComponents(packageName)
            ?: return@withLock TweakRun(ok = false, failure = TweakFailure.Unsupported)
        if (components.isEmpty()) return@withLock TweakRun(ok = false, failure = TweakFailure.Unsupported)
        val key = preferenceKey(packageName)
        var managed = managedComponents(packageName).filter { it.component in components }

        if (hidden) {
            for (component in components) {
                val existing = managed.firstOrNull { it.component == component }
                val current = enabledState(component)
                if (existing?.status == ManagedStatus.DISABLED_BY_FEATURE && current in DISABLED_STATES) continue
                if (existing?.status == ManagedStatus.PENDING_RESTORE) {
                    val previousVerb = if (existing.previousState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                        "default-state"
                    } else {
                        "enable"
                    }
                    val previousResult = run(command(previousVerb, userId, component))
                    if (previousResult.mayStillRun) return@withLock previousResult
                    if (!previousResult.ok && !previousResult.replayedPriorCall) return@withLock previousResult
                    if ((previousResult.ok || previousResult.replayedPriorCall) &&
                        enabledState(component) != existing.previousState
                    ) return@withLock TweakRun(ok = false, output = previousResult.output, failure = TweakFailure.Broken)
                    managed = managed.filterNot { it.component == component }
                    if (!persistManagedComponents(key, managed)) {
                        return@withLock TweakRun(ok = false, failure = TweakFailure.Broken)
                    }
                }
                val previous = existing?.previousState ?: current.takeIf {
                    it == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT ||
                        it == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } ?: continue
                val pending = ManagedComponent(component, previous, ManagedStatus.PENDING_DISABLE)
                managed = (managed.filterNot { it.component == component } + pending)
                if (!persistManagedComponents(key, managed)) {
                    return@withLock TweakRun(ok = false, failure = TweakFailure.Broken)
                }
                val result = try {
                    run(command("disable", userId, component))
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                }
                if (result.mayStillRun) return@withLock result
                if (!result.ok) {
                    if (enabledState(component) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                        managed = (managed.filterNot { it.component == component } +
                            ManagedComponent(component, previous, ManagedStatus.DISABLED_BY_FEATURE))
                    } else {
                        managed = managed.filterNot { it.component == component }
                    }
                    persistManagedComponents(key, managed)
                    return@withLock result
                }
                if (result.replayedPriorCall && result.ok &&
                    enabledState(component) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                ) {
                    managed = managed.filterNot { it.component == component }
                    persistManagedComponents(key, managed)
                    return@withLock TweakRun(ok = false, output = result.output, failure = TweakFailure.Broken)
                }
                if (!result.replayedPriorCall && enabledState(component) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    managed = managed.filterNot { it.component == component }
                    persistManagedComponents(key, managed)
                    return@withLock TweakRun(ok = false, output = result.output, failure = TweakFailure.Broken)
                }
                managed = (managed.filterNot { it.component == component } +
                    ManagedComponent(component, previous, ManagedStatus.DISABLED_BY_FEATURE))
                if (!persistManagedComponents(key, managed)) {
                    return@withLock TweakRun(ok = false, output = result.output, failure = TweakFailure.Broken)
                }
            }
            return@withLock if (managed.any { it.status == ManagedStatus.DISABLED_BY_FEATURE }) {
                TweakRun(ok = true)
            } else {
                TweakRun(ok = false, failure = TweakFailure.Unsupported)
            }
        }

        if (managed.isEmpty()) return@withLock TweakRun(ok = false, failure = TweakFailure.Unsupported)
        for (item in managed.toList()) {
            val current = enabledState(item.component)
            if (item.status == ManagedStatus.PENDING_DISABLE && current != item.previousState &&
                current != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            ) {
                managed = managed.filterNot { it.component == item.component }
                if (!persistManagedComponents(key, managed)) {
                    return@withLock TweakRun(ok = false, failure = TweakFailure.Broken)
                }
                continue
            }
            if (item.status == ManagedStatus.PENDING_DISABLE && current == item.previousState) {
                val result = run(command("disable", userId, item.component))
                if (result.mayStillRun) return@withLock result
                if (!result.ok && !result.replayedPriorCall) return@withLock result
                if ((result.ok || result.replayedPriorCall) &&
                    enabledState(item.component) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                ) {
                    return@withLock TweakRun(ok = false, output = result.output, failure = TweakFailure.Broken)
                }
                managed = (managed.filterNot { it.component == item.component } +
                    item.copy(status = ManagedStatus.DISABLED_BY_FEATURE))
                if (!persistManagedComponents(key, managed)) {
                    return@withLock TweakRun(ok = false, failure = TweakFailure.Broken)
                }
            }

            val owned = managed.firstOrNull { it.component == item.component } ?: continue
            val state = enabledState(owned.component)
            if (owned.status == ManagedStatus.PENDING_RESTORE) {
                if (state == owned.previousState) {
                    managed = managed.filterNot { it.component == owned.component }
                    if (!persistManagedComponents(key, managed)) {
                        return@withLock TweakRun(ok = false, failure = TweakFailure.Broken)
                    }
                    continue
                }
                if (state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                    val pendingVerb = if (owned.previousState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                        "default-state"
                    } else {
                        "enable"
                    }
                    val pendingResult = run(command(pendingVerb, userId, owned.component))
                    if (pendingResult.mayStillRun) return@withLock pendingResult
                    if (!pendingResult.ok && !pendingResult.replayedPriorCall) return@withLock pendingResult
                    if ((pendingResult.ok || pendingResult.replayedPriorCall) &&
                        enabledState(owned.component) != owned.previousState
                    ) {
                        return@withLock TweakRun(ok = false, output = pendingResult.output, failure = TweakFailure.Broken)
                    }
                    managed = managed.filterNot { it.component == owned.component }
                    if (!persistManagedComponents(key, managed)) {
                        return@withLock TweakRun(ok = false, failure = TweakFailure.Broken)
                    }
                    continue
                }
                managed = managed.filterNot { it.component == owned.component }
                if (!persistManagedComponents(key, managed)) {
                    return@withLock TweakRun(ok = false, failure = TweakFailure.Broken)
                }
                continue
            }
            if (state != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                managed = managed.filterNot { it.component == owned.component }
                if (!persistManagedComponents(key, managed)) {
                    return@withLock TweakRun(ok = false, failure = TweakFailure.Broken)
                }
                continue
            }
            val restoring = owned.copy(status = ManagedStatus.PENDING_RESTORE)
            managed = (managed.filterNot { it.component == owned.component } + restoring)
            if (!persistManagedComponents(key, managed)) {
                return@withLock TweakRun(ok = false, failure = TweakFailure.Broken)
            }
            val verb = if (owned.previousState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) {
                "default-state"
            } else {
                "enable"
            }
            val result = run(command(verb, userId, owned.component))
            if (result.mayStillRun) return@withLock result
            if (!result.ok && !result.replayedPriorCall) {
                managed = (managed.filterNot { it.component == owned.component } +
                    owned.copy(status = ManagedStatus.DISABLED_BY_FEATURE))
                persistManagedComponents(key, managed)
                return@withLock result
            }
            if ((result.ok || result.replayedPriorCall) &&
                enabledState(owned.component) != owned.previousState
            ) {
                return@withLock TweakRun(ok = false, output = result.output, failure = TweakFailure.Broken)
            }
            managed = managed.filterNot { it.component == owned.component }
            if (!persistManagedComponents(key, managed)) {
                return@withLock TweakRun(ok = false, failure = TweakFailure.Broken)
            }
        }
        TweakRun(ok = true)
    }

    private fun launcherComponents(packageName: String): List<ComponentName>? {
        if (packageName == ownPackageName || !PACKAGE_NAME.matches(packageName)) return null
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(packageName)
        val matches = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                intent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(intent, PackageManager.MATCH_DISABLED_COMPONENTS)
        }
        return matches.mapNotNull { resolveInfo ->
            val activity: ActivityInfo = resolveInfo.activityInfo ?: return@mapNotNull null
            if (activity.packageName != packageName || !COMPONENT_NAME.matches(activity.name)) {
                return@mapNotNull null
            }
            val component = ComponentName(activity.packageName, activity.name)
            if (enabledState(component) == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && !activity.enabled) {
                null
            } else component
        }.distinct()
    }

    private fun managedComponents(packageName: String): List<ManagedComponent> {
        if (!PACKAGE_NAME.matches(packageName)) return emptyList()
        return preferences.getStringSet(preferenceKey(packageName), emptySet()).orEmpty().mapNotNull { entry ->
            val parts = entry.split(':')
            if (parts.size != 3) return@mapNotNull null
            val component = ComponentName.unflattenFromString(parts[0])
                ?.takeIf { it.packageName == packageName && COMPONENT_NAME.matches(it.className) }
                ?: return@mapNotNull null
            val previousState = parts[1].toIntOrNull() ?: return@mapNotNull null
            if (previousState != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT &&
                previousState != PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            ) return@mapNotNull null
            val status = ManagedStatus.entries.firstOrNull { it.code == parts[2].toIntOrNull() }
                ?: return@mapNotNull null
            ManagedComponent(component, previousState, status)
        }
    }

    private fun persistManagedComponents(key: String, components: List<ManagedComponent>): Boolean {
        val editor = preferences.edit()
        if (components.isEmpty()) editor.remove(key)
        else editor.putStringSet(
            key,
            components.map { "${it.component.flattenToString()}:${it.previousState}:${it.status.code}" }.toSet(),
        )
        return editor.commit()
    }

    private fun enabledState(component: ComponentName): Int = packageManager.getComponentEnabledSetting(component)

    private fun command(verb: String, userId: Int, component: ComponentName): String =
        "pm $verb --user $userId ${shellQuote(component.flattenToString())}"

    private fun preferenceKey(packageName: String): String = "$PREFERENCE_PREFIX$packageName"

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private data class ManagedComponent(
        val component: ComponentName,
        val previousState: Int,
        val status: ManagedStatus,
    )

    private enum class ManagedStatus(val code: Int) {
        PENDING_DISABLE(0),
        DISABLED_BY_FEATURE(1),
        PENDING_RESTORE(2),
    }

    private companion object {
        const val PREFERENCE_PREFIX = "launcher_components:"
        val ENABLED_STATES = setOf(
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
        )
        val DISABLED_STATES = setOf(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED,
        )
        val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")
        val COMPONENT_NAME = Regex("[A-Za-z0-9_$.]+")
    }
}

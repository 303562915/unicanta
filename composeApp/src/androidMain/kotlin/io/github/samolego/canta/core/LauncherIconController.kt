package io.github.samolego.canta.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.ui.graphics.asImageBitmap
import io.github.samolego.canta.packages.loadIconBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Changes only launcher entry components; the app package and its other activities stay enabled. */
internal class LauncherIconController(context: Context) {
    private val packageManager = context.packageManager
    private val ownPackageName = context.packageName
    private val applicationPath = context.applicationInfo.sourceDir
    private val preferences = context.getSharedPreferences("launcher_icon_visibility", Context.MODE_PRIVATE)

    suspend fun entries(run: suspend (String) -> TweakRun): List<LauncherEntry> = operationLock.withLock {
        val recovered = run(processCommand("recover"))
        check(recovered.ok && !recovered.mayStillRun) { "Launcher recovery is unavailable" }
        withContext(Dispatchers.IO) {
            val byPackage = launcherActivities().groupBy { it.packageName }
            // A global query may return only the visible aliases of a partly hidden package.
            // Use the same package-scoped lookup as restore for every saved package.
            val savedPackages = preferences.all.keys
                .filter { it.startsWith(PREFERENCE_PREFIX) }
                .mapTo(mutableSetOf()) { it.removePrefix(PREFERENCE_PREFIX) }
            (byPackage.keys + savedPackages).mapNotNull { packageName ->
                if (packageName == ownPackageName || !PACKAGE_NAME.matches(packageName)) return@mapNotNull null
                val activities = if (packageName in savedPackages) launcherActivities(packageName) else byPackage.getValue(packageName)
                launcherEntry(packageName, activities)
            }.sortedBy { it.appName.lowercase() }
        }
    }

    private fun launcherEntry(packageName: String, activities: List<ActivityInfo>): LauncherEntry? {
        val states = mutableMapOf<ComponentName, Int>()
        var labelSource: ActivityInfo? = null
        for (activity in activities) {
            val component = ComponentName(packageName, activity.name)
            if (component in states) continue
            // Package visibility can change between the query and the state lookup.
            val state = try {
                enabledState(component)
            } catch (_: IllegalArgumentException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
            if (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && !activity.enabled) continue
            states[component] = state
            if (labelSource == null || state !in DISABLED_STATES) labelSource = activity
        }
        val source = labelSource ?: return null
        val hidden = hiddenState(packageName, states)
        return LauncherEntry(
            packageName = packageName,
            appName = appName(packageName, source, activities),
            componentName = source.name,
            hidden = hidden == true,
            supported = hidden != null,
            icon = runCatching {
                packageManager.loadIconBitmap(source.applicationInfo, 96)?.asImageBitmap()
            }.getOrNull(),
        )
    }

    private fun appName(packageName: String, source: ActivityInfo, activities: List<ActivityInfo>): String {
        fun label(load: () -> CharSequence?): String? = runCatching { load()?.toString()?.trim() }
            .getOrNull()?.takeIf { it.isNotBlank() && it != packageName }
        return label { source.loadLabel(packageManager) }
            ?: label { packageManager.getApplicationLabel(source.applicationInfo) }
            ?: activities.firstNotNullOfOrNull { activity -> label { activity.loadLabel(packageManager) } }
            ?: label { packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)) }
            ?: packageName
    }

    fun hidden(packageName: String): Boolean? {
        val states = launcherComponentStates(packageName) ?: return null
        return hiddenState(packageName, states)
    }

    suspend fun launch(
        packageName: String,
        userId: Int,
        run: suspend (String) -> TweakRun,
    ): TweakRun = operationLock.withLock {
        if (userId != 0 || packageName == ownPackageName || !PACKAGE_NAME.matches(packageName)) {
            return@withLock TweakRun(ok = false, failure = TweakFailure.Unsupported)
        }
        val recovery = run(processCommand("recover"))
        if (!recovery.ok || recovery.mayStillRun) return@withLock recovery
        withContext(Dispatchers.IO) {
            val activities = launcherActivities(packageName)
            val managed = managedComponents(packageName).mapTo(mutableSetOf()) { it.component }
            val candidates = activities.mapNotNull { activity ->
                val component = ComponentName(packageName, activity.name)
                val state = enabledState(component)
                val rank = when {
                    isEnabled(component, activity) -> 0
                    hasEnabledAliasTarget(packageName, activity) -> 1
                    component in managed && state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> 2
                    else -> return@mapNotNull null
                }
                Triple(component, state, rank)
            }
            val selected = candidates.minByOrNull { it.third }
                ?: return@withContext TweakRun(ok = false, failure = TweakFailure.Unsupported)
            val mode = if (selected.first in managed) "managed" else "visible"
            run(processCommand(
                "launch", packageName, selected.first.flattenToString(), selected.second.toString(), mode,
            ))
        }
    }

    private fun isEnabled(component: ComponentName, activity: ActivityInfo): Boolean =
        activity.applicationInfo.enabled && when (enabledState(component)) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> activity.enabled
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            else -> false
        }

    @Suppress("DEPRECATION")
    private fun hasEnabledAliasTarget(packageName: String, activity: ActivityInfo): Boolean {
        val target = activity.targetActivity ?: return false
        val name = if (target.startsWith('.')) packageName + target else target
        if (!COMPONENT_NAME.matches(name)) return false
        val component = ComponentName(packageName, name)
        return runCatching {
            val info = packageManager.getActivityInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS)
            info.packageName == packageName && isEnabled(component, info)
        }.getOrDefault(false)
    }

    private fun hiddenState(packageName: String, states: Map<ComponentName, Int>): Boolean? {
        if (states.isEmpty()) return null
        val managed = managedComponents(packageName).filter { it.component in states }
        if (managed.isEmpty() && states.values.all { it in DISABLED_STATES }) return null
        // Allow recovery even if a multi-entry hide stopped after just one component.
        return managed.any { item ->
            when (item.status) {
                ManagedStatus.PENDING_DISABLE -> true
                ManagedStatus.DISABLED_BY_FEATURE, ManagedStatus.PENDING_RESTORE ->
                    states[item.component] == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
        }
    }

    suspend fun setHidden(
        packageName: String,
        userId: Int,
        hidden: Boolean,
        run: suspend (String) -> TweakRun,
    ): TweakRun = operationLock.withLock {
        if (userId != 0) return@withLock TweakRun(ok = false, failure = TweakFailure.Unsupported)
        val recovery = run(processCommand("recover"))
        if (!recovery.ok || recovery.mayStillRun) return@withLock recovery
        val components = launcherComponentStates(packageName)?.keys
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

    private fun launcherActivities(packageName: String? = null): List<ActivityInfo> {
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
            if (packageName != null && activity.packageName != packageName) return@mapNotNull null
            activity.takeIf { COMPONENT_NAME.matches(it.name) }
        }
    }

    private fun launcherComponentStates(packageName: String): Map<ComponentName, Int>? {
        if (packageName == ownPackageName || !PACKAGE_NAME.matches(packageName)) return null
        val states = mutableMapOf<ComponentName, Int>()
        for (activity in launcherActivities(packageName)) {
            val component = ComponentName(packageName, activity.name)
            val state = enabledState(component)
            if (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && !activity.enabled) continue
            states[component] = state
        }
        return states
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

    private fun command(verb: String, userId: Int, component: ComponentName): String {
        require(userId == 0)
        val state = when (verb) {
            "disable" -> PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            "enable" -> PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            "default-state" -> PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            else -> error("Unsupported launcher state")
        }
        return processCommand("set-state", component.packageName, component.flattenToString(), state.toString())
    }

    private fun processCommand(action: String, vararg arguments: String): String =
        "CLASSPATH=${shellQuote(applicationPath)} /system/bin/app_process /system/bin " +
            "io.github.samolego.canta.core.LauncherAppProcess " +
            (listOf(action, ownPackageName) + arguments).joinToString(" ", transform = ::shellQuote)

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
        // The Root and root-Shizuku handlers share preferences and must also share this mutex.
        val operationLock = Mutex()
        const val PREFERENCE_PREFIX = "launcher_components:"
        val DISABLED_STATES = setOf(
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED,
        )
        val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")
        val COMPONENT_NAME = Regex("[A-Za-z0-9_$.]+")
    }
}

package io.github.samolego.canta.core

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import androidx.annotation.Keep
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/** Restricted root entry point loaded from the installed, read-only base APK, never from /data/local/tmp. */
@Keep
object LauncherAppProcess {
    private val packageNamePattern = Regex("[A-Za-z0-9_]+(?:[.][A-Za-z0-9_]+)+")
    private val componentNamePattern = Regex("[A-Za-z0-9_$.]+")
    private const val JOURNAL_VERSION = 1
    private const val TEMPORARY_STATE = PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    @JvmStatic
    fun main(args: Array<String>) {
        val code = try {
            execute(args)
            println("CANTA_LAUNCHER_OK")
            0
        } catch (failure: Throwable) {
            System.err.println("CANTA_LAUNCHER_FAILED: ${failure.message ?: failure.javaClass.simpleName}")
            1
        }
        // ActivityThread creates non-daemon threads. Exit only after lock/recovery finally blocks.
        exitProcess(code)
    }

    private fun execute(args: Array<String>) {
        check(Process.myUid() == 0) { "Root UID is required" }
        require(args.size >= 2) { "Missing launcher command" }
        val action = args[0]
        val owner = args[1]
        require(packageNamePattern.matches(owner))
        val pm = systemContext().packageManager
        @Suppress("DEPRECATION")
        val ownerInfo = pm.getApplicationInfo(owner, 0)
        check(ownerInfo.uid / 100_000 == 0) { "Only the primary Android user is supported" }
        check(File(ownerInfo.sourceDir).canonicalPath == File(System.getenv("CLASSPATH").orEmpty()).canonicalPath) {
            "Launcher entry must run from its installed owner APK"
        }
        val directory = privateDirectory(owner)
        // Never replace this inode. All launch AND hide/restore commands use this same lock.
        RandomAccessFile(File(directory, "operation.lock"), "rw").use { lockFile ->
            acquireLock(lockFile.channel).use {
                val journal = AtomicFile(File(directory, "pending"))
                recover(pm, directory, journal)
                if (action == "recover") {
                    require(args.size == 2)
                    return
                }
                require(args.size >= 5)
                val target = args[2]
                require(target != owner && packageNamePattern.matches(target))
                val component = ComponentName.unflattenFromString(args[3])
                    ?.takeIf { it.packageName == target && componentNamePattern.matches(it.className) }
                    ?: error("Invalid launcher component")
                val source = launcherInfo(pm, target, component)
                when (action) {
                    "set-state" -> {
                        require(args.size == 5)
                        val state = args[4].toInt()
                        require(state in setOf(
                            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        ))
                        setState(pm, component, state)
                    }
                    "launch" -> {
                        require(args.size == 6)
                        val expected = args[4].toInt()
                        val allowTemporaryEnable = args[5] == "managed"
                        check(args[5] == "managed" || args[5] == "visible")
                        check(pm.getComponentEnabledSetting(component) == expected) { "Launcher state changed" }
                        check(source.applicationInfo.enabled) { "Application is disabled" }
                        @Suppress("DEPRECATION")
                        val targetInfo = pm.getPackageInfo(target, 0)
                        check(targetInfo.applicationInfo?.uid?.div(100_000) == 0) { "Primary user is required" }
                        if (isEnabled(pm, component, source)) {
                            startAndWait(component)
                            return
                        }
                        // A hidden alias often points at an enabled, same-package Activity.
                        // Opening it needs no component mutation or desktop visibility change.
                        val aliasTarget = source.targetActivity?.let { name ->
                            val fullName = if (name.startsWith('.')) target + name else name
                            ComponentName(target, fullName).takeIf { componentNamePattern.matches(it.className) }
                        }
                        if (aliasTarget != null) {
                            @Suppress("DEPRECATION")
                            val info = pm.getActivityInfo(aliasTarget, PackageManager.MATCH_DISABLED_COMPONENTS)
                            check(info.packageName == target)
                            if (isEnabled(pm, aliasTarget, info)) {
                                startAndWait(aliasTarget)
                                return
                            }
                        }
                        check(allowTemporaryEnable && expected == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                            "This disabled entry is not owned by launcher management"
                        }
                        val pending = Pending(
                            component = component, previous = expected,
                            uid = checkNotNull(targetInfo.applicationInfo).uid,
                            firstInstallTime = targetInfo.firstInstallTime, lastUpdateTime = targetInfo.lastUpdateTime,
                        )
                        LauncherLaunchTransaction(
                            previous = expected, temporary = TEMPORARY_STATE,
                            read = { pm.getComponentEnabledSetting(component) },
                            write = { state ->
                                check(sameInstallation(pm, pending)) { "Package identity changed during launch; recovery retained" }
                                setState(pm, component, state)
                            },
                            persistPending = { writePending(directory, journal, pending) },
                            clearPending = { deletePending(directory, journal) },
                        ).launch { startAndWait(component) }
                    }
                    else -> error("Unsupported launcher command")
                }
            }
        }
    }

    private fun acquireLock(channel: FileChannel): FileLock {
        val deadline = SystemClock.elapsedRealtime() + 20_000L
        do {
            channel.tryLock()?.let { return it }
            Thread.sleep(50L)
        } while (SystemClock.elapsedRealtime() < deadline)
        error("A previous launcher command still holds the lock")
    }

    @Suppress("DEPRECATION")
    private fun launcherInfo(pm: PackageManager, target: String, component: ComponentName): ActivityInfo {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(target)
        return pm.queryIntentActivities(intent, PackageManager.MATCH_DISABLED_COMPONENTS)
            .mapNotNull { it.activityInfo }
            .firstOrNull { it.packageName == target && it.name == component.className }
            ?: error("Component is not an installed launcher entry")
    }

    private fun isEnabled(pm: PackageManager, component: ComponentName, info: ActivityInfo): Boolean =
        info.applicationInfo.enabled && when (pm.getComponentEnabledSetting(component)) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> info.enabled
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            else -> false
        }

    private fun setState(pm: PackageManager, component: ComponentName, state: Int) {
        pm.setComponentEnabledSetting(component, state, PackageManager.DONT_KILL_APP)
        check(pm.getComponentEnabledSetting(component) == state) { "Component override was not applied" }
    }

    private fun startAndWait(component: ComponentName) {
        // `am start -W` delegates here. Invoke cmd directly so no intermediate shell can be orphaned.
        val process = ProcessBuilder(
            "/system/bin/cmd", "activity", "start-activity", "-W", "--user", "0",
            "-a", Intent.ACTION_MAIN, "-c", Intent.CATEGORY_LAUNCHER,
            "-f", "0x10200000", "-n", component.flattenToString(),
        ).redirectErrorStream(true).start()
        val output = StringBuilder()
        val readFailure = AtomicReference<Throwable?>(null)
        val reader = thread(name = "launcher-start-output", isDaemon = true) {
            try {
                process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        if (output.length < 32_768) output.appendLine(line.take(4096))
                    }
                }
            } catch (failure: Throwable) {
                readFailure.set(failure)
            }
        }
        try {
            check(process.waitFor(15, TimeUnit.SECONDS)) { "Application start timed out" }
            reader.join(1_000)
            check(!reader.isAlive && readFailure.get() == null) { "Application start result was incomplete" }
            check(launcherStartConfirmed(process.exitValue(), output.toString())) {
                "Application start was not confirmed: ${output.toString().take(1024)}"
            }
        } finally {
            if (process.isAlive) {
                process.destroy()
                if (!process.waitFor(1, TimeUnit.SECONDS)) process.destroyForcibly()
            }
            process.inputStream.close()
        }
    }

    private data class Pending(
        val component: ComponentName, val previous: Int, val uid: Int,
        val firstInstallTime: Long, val lastUpdateTime: Long,
    )

    private fun writePending(directory: File, journal: AtomicFile, pending: Pending) {
        val stream = journal.startWrite()
        try {
            val data = DataOutputStream(stream)
            data.writeInt(JOURNAL_VERSION)
            data.writeUTF(pending.component.flattenToString())
            data.writeInt(pending.previous)
            data.writeInt(pending.uid)
            data.writeLong(pending.firstInstallTime)
            data.writeLong(pending.lastUpdateTime)
            data.flush()
            stream.fd.sync()
            journal.finishWrite(stream)
            syncDirectory(directory)
        } catch (failure: Throwable) {
            journal.failWrite(stream)
            throw failure
        }
    }

    @Suppress("DEPRECATION")
    private fun recover(pm: PackageManager, directory: File, journal: AtomicFile) {
        val stream = try { journal.openRead() } catch (_: java.io.FileNotFoundException) { return }
        val pending = DataInputStream(stream).use { data ->
            check(data.readInt() == JOURNAL_VERSION) { "Unknown launcher recovery format" }
            val component = ComponentName.unflattenFromString(data.readUTF()) ?: error("Invalid recovery component")
            check(packageNamePattern.matches(component.packageName) && componentNamePattern.matches(component.className))
            val previous = data.readInt()
            check(previous == PackageManager.COMPONENT_ENABLED_STATE_DISABLED)
            Pending(component, previous, data.readInt(), data.readLong(), data.readLong())
        }
        if (!sameInstallation(pm, pending)) {
            // Never apply an old override to a removed, reinstalled or updated package.
            // Archive durably before clearing so one obsolete record cannot block every other app.
            archivePending(directory, journal, pending)
            return
        }
        launcherInfo(pm, pending.component.packageName, pending.component)
        val current = pm.getComponentEnabledSetting(pending.component)
        if (current != pending.previous && current != TEMPORARY_STATE) {
            // An external actor has installed a different override. Respect it and release the queue.
            archivePending(directory, journal, pending)
            return
        }
        LauncherLaunchTransaction.restore(
            pending.previous, TEMPORARY_STATE,
            { pm.getComponentEnabledSetting(pending.component) },
            { state ->
                check(sameInstallation(pm, pending)) { "Package identity changed during recovery" }
                setState(pm, pending.component, state)
            },
        )
        deletePending(directory, journal)
    }

    private fun archivePending(directory: File, journal: AtomicFile, pending: Pending) {
        val archived = AtomicFile(File(directory, "last-conflict"))
        writePending(directory, archived, pending)
        deletePending(directory, journal)
        System.err.println("CANTA_LAUNCHER_RECOVERY_ARCHIVED: package identity or component override changed")
    }

    @Suppress("DEPRECATION")
    private fun sameInstallation(pm: PackageManager, pending: Pending): Boolean {
        val installed = try { pm.getPackageInfo(pending.component.packageName, 0) }
        catch (_: PackageManager.NameNotFoundException) { return false }
        return installed.applicationInfo?.uid == pending.uid &&
            installed.firstInstallTime == pending.firstInstallTime && installed.lastUpdateTime == pending.lastUpdateTime
    }

    private fun deletePending(directory: File, journal: AtomicFile) {
        journal.delete()
        check(!journal.baseFile.exists()) { "Launcher recovery could not be cleared" }
        syncDirectory(directory)
    }

    private fun privateDirectory(owner: String): File {
        // /data/system is not writable by shell/apps, unlike /data/local/tmp.
        val directory = File("/data/system", "unicanta-launcher-$owner")
        try { Os.mkdir(directory.path, 448 /* 0700 */) }
        catch (failure: ErrnoException) { if (failure.errno != OsConstants.EEXIST) throw failure }
        val stat = Os.lstat(directory.path)
        check(OsConstants.S_ISDIR(stat.st_mode) && stat.st_uid == 0 && (stat.st_mode and 511) == 448) {
            "Launcher recovery directory is not root-private"
        }
        syncDirectory(checkNotNull(directory.parentFile))
        return directory
    }

    private fun syncDirectory(directory: File) {
        val descriptor = Os.open(directory.path, OsConstants.O_RDONLY, 0)
        try {
            check(OsConstants.S_ISDIR(Os.fstat(descriptor).st_mode)) { "Launcher recovery path is not a directory" }
            Os.fsync(descriptor)
        } finally {
            Os.close(descriptor)
        }
    }

    @SuppressLint("PrivateApi")
    private fun systemContext(): Context {
        if (Looper.getMainLooper() == null) {
            @Suppress("DEPRECATION")
            Looper.prepareMainLooper()
        }
        val activityThread = Class.forName("android.app.ActivityThread")
        val current = activityThread.getMethod("systemMain").invoke(null)
        return activityThread.getMethod("getSystemContext").invoke(current) as Context
    }
}

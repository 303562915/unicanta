package io.github.samolego.canta.core

import io.github.samolego.canta.core.root.RootShell

/**
 * Promotes a user app to an overlay-mounted system app without reinstalling it.
 *
 * The copy layout (all APKs from the install directory plus its native libraries, in
 * `system/app/<package>/`) follows the open-source Scalpel `promote` implementation and the
 * older App Systemizer module. A module avoids writing the read-only system partition: Magisk,
 * KernelSU and APatch mount it over `/system` on the next boot.
 */
internal object AndroidSystemizer {

    private const val MODULES_DIR = "/data/adb/modules"
    private const val MODULE_PREFIX = "unicanta_systemizer_"
    private const val CONVERSION_TIMEOUT_MILLIS = 180_000L

    /** Every segment of a normal Android application id: this keeps shell paths quote-free. */
    private val PACKAGE_NAME = Regex("""^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$""")

    suspend fun prepare(packageName: String): SystemizeOutcome {
        if (!PACKAGE_NAME.matches(packageName)) {
            return SystemizeOutcome(false, "包名不合法：$packageName")
        }
        val moduleId = moduleIdFor(packageName)
        val result = RootShell.session.run(prepareScript(packageName, moduleId), CONVERSION_TIMEOUT_MILLIS)
        val output = (result.stdout + "\n" + result.stderr).trim().take(1200)
        return if (result.exitCode == 0) {
            SystemizeOutcome(true, output)
        } else {
            SystemizeOutcome(false, output.ifBlank { "Root 命令退出码 ${result.exitCode}" })
        }
    }

    /**
     * Removes the overlay module created by [prepare], leaving the installed user copy and its data
     * untouched. The module is moved out of `/data/adb/modules` before deletion so an interrupted
     * delete cannot leave a half-module for the next boot.
     */
    suspend fun revert(packageName: String): SystemizeOutcome {
        if (!PACKAGE_NAME.matches(packageName)) {
            return SystemizeOutcome(false, "包名不合法：$packageName")
        }
        val moduleId = moduleIdFor(packageName)
        val result = RootShell.session.run(revertScript(packageName, moduleId), CONVERSION_TIMEOUT_MILLIS)
        val output = (result.stdout + "\n" + result.stderr).trim().take(1200)
        return if (result.exitCode == 0) {
            SystemizeOutcome(true, output)
        } else {
            SystemizeOutcome(false, output.ifBlank { "Root 命令退出码 ${result.exitCode}" })
        }
    }

    /**
     * Schedules `reboot` outside the root shell's command loop. Reboot kills the shell before it
     * can print the completion marker, so returning from the normal [RootShell] call is not a
     * reliable success signal; daemonising the command first is.
     */
    suspend fun reboot(): SystemizeOutcome {
        val script = """
            command -v reboot >/dev/null 2>&1 || {
                echo '找不到 reboot 命令'
                exit 13
            }
            (sleep 1; reboot) >/dev/null 2>&1 &
        """.trimIndent()
        val result = RootShell.session.run(script, timeoutMs = 15_000L)
        val output = (result.stdout + "\n" + result.stderr).trim()
        return if (result.exitCode == 0) {
            SystemizeOutcome(true)
        } else {
            SystemizeOutcome(false, output.ifBlank { "Root 命令退出码 ${result.exitCode}" })
        }
    }

    private fun moduleIdFor(packageName: String): String {
        val safe = buildString {
            packageName.lowercase().forEach { ch ->
                append(if (ch.isLetterOrDigit()) ch else '_')
            }
        }.take(32)
        val hash = Integer.toHexString(packageName.hashCode())
        return "$MODULE_PREFIX${safe}_$hash"
    }

    /**
     * Revert script. Only deletes a module after checking that its id and app path match the
     * package being reverted; anything unexpected is left alone for the user to inspect.
     */
    private fun revertScript(packageName: String, moduleId: String): String {
        val template = """
            set -eu
            PKG='__PKG__'
            MODID='__MODID__'
            MODROOT='__D__MODULES_DIR'
            MOD="__D__MODROOT/__D__MODID"

            if [ ! -d "__D__MODROOT" ]; then
                echo "需要 Magisk、KernelSU 或 APatch 的模块目录 __D__MODROOT"
                exit 11
            fi
            if [ "__D__(id -u 2>/dev/null || true)" != "0" ]; then
                echo '没有获得 Root 权限'
                exit 12
            fi
            if [ ! -e "__D__MOD" ]; then
                echo '未发现 UniCanta 系统化模块，可能已经移除'
                exit 0
            fi
            if [ -L "__D__MOD" ] || [ ! -f "__D__MOD/module.prop" ] || ! grep -Fqx "id=__MODID__" "__D__MOD/module.prop" || [ ! -f "__D__MOD/system/app/__D__PKG/base.apk" ]; then
                echo "模块校验失败，未移除：__D__MOD"
                exit 22
            fi

            TRASH="/data/adb/.__D__MODID.removed.__D____D__"
            if [ -e "__D__TRASH" ] || [ -L "__D__TRASH" ]; then
                echo "移除暂存路径已存在，未处理：__D__TRASH"
                exit 23
            fi
            mv "__D__MOD" "__D__TRASH"
            if ! rm -rf "__D__TRASH" >/dev/null 2>&1; then
                echo "系统化模块已移出，但暂存清理失败：__D__TRASH"
                exit 24
            fi
            sync
            echo "已移除系统化模块；重启后恢复为普通用户应用：__D__PKG"
        """.trimIndent()
        return template
            .replace("__D__MODULES_DIR", MODULES_DIR)
            .replace("__D__", "$")
            .replace("__PKG__", packageName)
            .replace("__MODID__", moduleId)
    }

    /**
     * Writes the module into a staging directory first and moves it into `/data/adb/modules`
     * only after every copy, permission and context step has succeeded. An interrupted copy is
     * therefore never picked up by the next boot.
     *
     * `__D__` is replaced with `$` below, so the script stays readable without Kotlin's raw-string
     * dollar escaping getting in the way.
     */
    private fun prepareScript(packageName: String, moduleId: String): String {
        val template = """
            set -eu
            PKG='__PKG__'
            MODID='__MODID__'
            MODROOT='__D__MODULES_DIR'
            MOD="__D__MODROOT/__D__MODID"

            if [ ! -d "__D__MODROOT" ]; then
                echo "需要 Magisk、KernelSU 或 APatch 的模块目录 __D__MODROOT"
                exit 11
            fi
            if [ "__D__(id -u 2>/dev/null || true)" != "0" ]; then
                echo '没有获得 Root 权限'
                exit 12
            fi

            if pm list packages -s 2>/dev/null | tr -d '\r' | grep -Fqx "package:__D__PKG"; then
                echo '这个应用已经是系统应用'
                exit 13
            fi

            if [ -e "__D__MOD" ]; then
                if [ -e "__D__MOD/disable" ] || [ -e "__D__MOD/remove" ]; then
                    echo "系统化模块已存在但处于停用或待移除状态，请在 Root 管理器启用后重试：__D__MOD"
                    exit 20
                fi
                if [ ! -f "__D__MOD/module.prop" ] || [ ! -f "__D__MOD/system/app/__D__PKG/base.apk" ] || ! grep -Fqx "id=__MODID__" "__D__MOD/module.prop"; then
                    echo "系统化模块目录存在但不完整，请先从 Root 管理器移除旧模块后重试：__D__MOD"
                    exit 21
                fi
                echo "系统化模块已存在且已启用：__D__MOD"
                exit 0
            fi

            BASE="__D__(pm path "__D__PKG" 2>/dev/null | tr -d '\r' | sed -n 's/^package://p' | grep '/base\.apk$' | head -n 1 || true)"
            if [ -z "__D__BASE" ]; then
                echo '系统找不到这个应用的 APK 路径'
                exit 14
            fi
            SRC="__D__(dirname "__D__BASE")"
            case "__D__SRC" in
                /data/app/*) ;;
                *)
                    echo '只能转换安装目录位于 /data/app 的应用'
                    exit 15
                    ;;
            esac
            if [ ! -f "__D__BASE" ] || [ ! -d "__D__SRC" ]; then
                echo '应用安装目录不完整'
                exit 16
            fi

            NEW="__D__MODROOT/.__D__MODID.new.__D____D__"
            if [ -e "__D__NEW" ]; then
                rm -rf "__D__NEW" >/dev/null 2>&1 || {
                    echo "无法清理上一次的暂存目录：__D__NEW"
                    exit 19
                }
            fi
            DONE=0
            cleanup() {
                if [ "__D__DONE" = "0" ]; then
                    rm -rf "__D__NEW" >/dev/null 2>&1 || true
                fi
            }
            trap cleanup EXIT HUP INT TERM

            mkdir -p "__D__NEW/system/app/__D__PKG"
            for apk in "__D__SRC"/*.apk; do
                if [ -f "__D__apk" ]; then
                    cp -f "__D__apk" "__D__NEW/system/app/__D__PKG/"
                fi
            done
            if [ ! -f "__D__NEW/system/app/__D__PKG/base.apk" ]; then
                echo '没有复制到 base.apk'
                exit 17
            fi
            if [ -d "__D__SRC/lib" ]; then
                cp -R -L "__D__SRC/lib" "__D__NEW/system/app/__D__PKG/lib"
            fi

            printf '%s\n' \
                'id=__MODID__' \
                'name=UniCanta Systemizer (__PKG__)' \
                'version=1.0' \
                'versionCode=1' \
                'author=UniCanta' \
                'description=Mount __PKG__ as a system app' > "__D__NEW/module.prop"

            chown -R 0:0 "__D__NEW" 2>/dev/null || true
            find "__D__NEW" -type d -exec chmod 0755 {} \;
            find "__D__NEW" -type f -exec chmod 0644 {} \;
            if command -v chcon >/dev/null 2>&1; then
                find "__D__NEW/system" -exec chcon u:object_r:system_file:s0 {} \; 2>/dev/null || true
            elif command -v toybox >/dev/null 2>&1; then
                find "__D__NEW/system" -exec toybox chcon u:object_r:system_file:s0 {} \; 2>/dev/null || true
            fi

            mv "__D__NEW" "__D__MOD"
            DONE=1
            sync
            echo "系统模块已准备完成：__D__MOD"
        """.trimIndent()
        return template
            .replace("__D__MODULES_DIR", MODULES_DIR)
            .replace("__D__", "$")
            .replace("__PKG__", packageName)
            .replace("__MODID__", moduleId)
    }
}

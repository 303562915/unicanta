package io.github.samolego.canta.data.violet

import kotlin.random.Random

/** 一行分区表读数；[sizeBytes] 为 0 表示设备没给出可读大小。 */
data class PartitionEntry(val name: String, val path: String, val sizeBytes: Long)

/** 模块安装目标平台，wire 是写进 UI 状态用的稳定串。 */
enum class ModuleEngine(val wire: String) {
    MAGISK("magisk"),
    KERNELSU("kernelsu"),
    APATCH("apatch"),
}

/**
 * 从 violet_Box 迁移过来的固定 shell 协议。
 *
 * 所有脚本都只接收应用自己生成的、经过校验的参数；用户输入不会直接拼进 shell。
 * 这些功能依赖 root 或 Shizuku 的 shell 身份，通过 [io.github.samolego.canta.core.CantaHandler.runTweakCommand]
 * 执行，平台差异（magisk / ksud / apd、不同 root 管理器）在脚本里回退。
 */
object VioletTools {
    const val PREF_SENSOR_PACKAGES = "violet_sensor_packages"
    const val PREF_ANDROID_ID_BACKUP = "violet_android_id_backup"
    const val PREF_SPOOF_BRAND = "violet_spoof_brand"
    const val PREF_SPOOF_MANUFACTURER = "violet_spoof_manufacturer"
    const val PREF_SPOOF_MODEL = "violet_spoof_model"
    const val PREF_SPOOF_DEVICE = "violet_spoof_device"
    const val PREF_SPOOF_FINGERPRINT = "violet_spoof_fingerprint"

    private const val SPOOF_MODULE_ID = "unicanta_device_spoof"
    private const val HEREDOC = "UNICANTA_EOF"

    /** 单引号 shell 转义；只用于固定协议里的参数，不用于自由文本拼命令。 */
    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    fun readSelinuxScript(): String = "getenforce"

    fun setSelinuxScript(enforce: Boolean): String =
        "setenforce ${if (enforce) 1 else 0} || exit 1\ngetenforce"

    fun selinuxMode(output: String): String? = when (output.trim().lowercase()) {
        "enforcing" -> "enforcing"
        "permissive" -> "permissive"
        else -> null
    }

    fun androidIdGetScript(): String = "settings get secure android_id"

    fun isValidAndroidId(id: String): Boolean = id.trim().matches(Regex("(?i)^[0-9a-f]{16}$"))

    fun androidIdSetScript(id: String): String =
        "settings put secure android_id ${shellQuote(id.trim())}"

    fun randomAndroidId(): String =
        (1..16).map { "0123456789abcdef"[Random.nextInt(16)] }.joinToString("")

    fun devicePropsScript(): String = """
for K in ro.product.brand ro.product.manufacturer ro.product.model ro.product.device ro.build.fingerprint; do
    printf '%s=%s\n' "${'$'}K" "$(getprop "${'$'}K")"
done
"""

    fun parseProps(output: String): Map<String, String> =
        output.lineSequence().mapNotNull { line ->
            val at = line.indexOf('=')
            if (at <= 0) null else line.substring(0, at).trim() to line.substring(at + 1).trim()
        }.toMap()

    /**
     * 写入一个可跨重启的模块（system.prop + post-fs-data.sh + service.d），并立即 resetprop。
     * 返回 null 表示输入非法（空值、多行或含 heredoc 结束标记），页面据此提示而不执行。
     */
    fun deviceSpoofScript(
        brand: String,
        manufacturer: String,
        model: String,
        device: String,
        fingerprint: String,
    ): String? {
        val cleanBrand = brand.trim()
        val cleanManufacturer = manufacturer.trim()
        val cleanModel = model.trim()
        val cleanDevice = device.trim()
        val cleanFingerprint = fingerprint.trim()
        if (listOf(cleanBrand, cleanManufacturer, cleanModel, cleanDevice).any { it.isEmpty() }) return null
        val allValues = listOf(cleanBrand, cleanManufacturer, cleanModel, cleanDevice, cleanFingerprint)
        if (allValues.any { it.contains('\n') || it.contains('\r') || it.contains(HEREDOC) }) return null

        val props = mutableListOf(
            "ro.product.brand" to cleanBrand,
            "ro.product.manufacturer" to cleanManufacturer,
            "ro.product.model" to cleanModel,
            "ro.product.device" to cleanDevice,
            "ro.product.name" to cleanDevice,
            "ro.product.marketname" to cleanModel,
            "ro.product.system.brand" to cleanBrand,
            "ro.product.system.name" to cleanDevice,
            "ro.product.system.device" to cleanDevice,
            "ro.build.product" to cleanDevice,
        )
        if (cleanFingerprint.isNotEmpty()) props += "ro.build.fingerprint" to cleanFingerprint

        val systemProp = props.joinToString("\n") { (key, value) -> "$key=$value" }
        val resetLines = props.joinToString("\n") { (key, value) ->
            "resetprop ${shellQuote(key)} ${shellQuote(value)}"
        }
        val resetApplyLines = props.joinToString("\n") { (key, value) ->
            "resetprop ${shellQuote(key)} ${shellQuote(value)} || { echo 'resetprop 写入失败：$key'; exit 1; }"
        }

        return buildString {
            append("set -u\n")
            append("if [ \"${'$'}(id -u)\" != 0 ]; then echo '需要 root 权限'; exit 1; fi\n")
            append("MOD=/data/adb/modules/$SPOOF_MODULE_ID\n")
            append("SVC=/data/adb/service.d/99-unicanta-device-spoof.sh\n")
            append("mkdir -p \"${'$'}MOD\" /data/adb/service.d || { echo '无法创建模块目录'; exit 1; }\n")
            append("cat > \"${'$'}MOD/module.prop\" <<'$HEREDOC'\n")
            append("id=$SPOOF_MODULE_ID\nname=UniCanta Device Spoof\nversion=1.0\nversionCode=1\nauthor=UniCanta\ndescription=Global device property spoof managed by UniCanta\n")
            append("$HEREDOC\n")
            append("[ -s \"${'$'}MOD/module.prop\" ] || { echo '写入 module.prop 失败'; exit 1; }\n")
            append("cat > \"${'$'}MOD/system.prop\" <<'$HEREDOC'\n")
            append(systemProp).append("\n")
            append("$HEREDOC\n")
            append("[ -s \"${'$'}MOD/system.prop\" ] || { echo '写入 system.prop 失败'; exit 1; }\n")
            append("cat > \"${'$'}MOD/post-fs-data.sh\" <<'$HEREDOC'\n#!/system/bin/sh\n")
            append(resetLines).append("\n")
            append("$HEREDOC\n")
            append("[ -s \"${'$'}MOD/post-fs-data.sh\" ] || { echo '写入 post-fs-data.sh 失败'; exit 1; }\n")
            append("chmod 0755 \"${'$'}MOD/post-fs-data.sh\" || exit 1\n")
            append("cat > \"${'$'}SVC\" <<'$HEREDOC'\n#!/system/bin/sh\n")
            append(resetLines).append("\n")
            append("$HEREDOC\n")
            append("[ -s \"${'$'}SVC\" ] || { echo '写入 service.d 脚本失败'; exit 1; }\n")
            append("chmod 0755 \"${'$'}SVC\" || exit 1\n")
            append("if command -v resetprop >/dev/null 2>&1; then\n")
            append(resetApplyLines).append("\n")
            append("echo '已应用，重启后由模块保持'\n")
            append("else\n")
            append("echo '找不到 resetprop；已写入开机模块，重启后由模块生效'\n")
            append("fi\n")
        }
    }

    /** 移除本应用写入的设备伪装模块与 service.d 开机脚本；重启后恢复原机属性。 */
    fun removeDeviceSpoofScript(): String = """
if [ "${'$'}(id -u)" != 0 ]; then echo '需要 root 权限'; exit 1; fi
rm -rf /data/adb/modules/$SPOOF_MODULE_ID
rm -f /data/adb/service.d/99-unicanta-device-spoof.sh
echo '已移除伪装模块与开机脚本，重启后恢复原机属性'
"""

    fun sensorGuardScript(pkg: String, userId: Int, enable: Boolean): String? {
        if (!pkg.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*")) || userId < 0) return null
        return if (enable) {
            "cmd sensorservice set-uid-state ${shellQuote(pkg)} idle --user $userId"
        } else {
            "cmd sensorservice reset-uid-state ${shellQuote(pkg)} --user $userId"
        }
    }

    fun partitionsListScript(): String = """
if [ "${'$'}(id -u)" != 0 ]; then echo '需要 root 权限'; exit 1; fi
DIR=''
for D in /dev/block/bootdevice/by-name /dev/block/by-name; do
    if [ -d "${'$'}D" ]; then DIR="${'$'}D"; break; fi
done
if [ -z "${'$'}DIR" ]; then echo '找不到分区目录'; exit 1; fi
for N in $(ls -1 "${'$'}DIR" | sort); do
    P="${'$'}DIR/${'$'}N"
    RP=$(readlink -f "${'$'}P" 2>/dev/null)
    [ -n "${'$'}RP" ] || RP="${'$'}P"
    SZ=$(blockdev --getsize64 "${'$'}P" 2>/dev/null)
    printf '%s\t%s\t%s\n' "${'$'}N" "${'$'}RP" "${'$'}{SZ:-0}"
done
"""

    fun parsePartitions(output: String): List<PartitionEntry> =
        output.lineSequence().mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size < 3) return@mapNotNull null
            val name = parts[0].trim()
            val path = parts[1].trim()
            if (name.isEmpty() || path.isEmpty()) return@mapNotNull null
            PartitionEntry(name, path, parts[2].trim().toLongOrNull() ?: 0L)
        }.toList()

    fun partitionDumpScript(entry: PartitionEntry): String {
        val safeName = entry.name.filter { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' }
            .ifEmpty { "partition" }
        return """
if [ "${'$'}(id -u)" != 0 ]; then echo '需要 root 权限'; exit 1; fi
OUTDIR=/sdcard/Download/UniCanta
mkdir -p "${'$'}OUTDIR" 2>/dev/null || OUTDIR=/sdcard
STAMP=$(date +%Y%m%d-%H%M%S)
OUT="${'$'}OUTDIR/${safeName}_${'$'}{STAMP}.img"
dd if=${shellQuote(entry.path)} of="${'$'}OUT" bs=4M conv=fsync || exit 1
echo "输出：${'$'}OUT"
"""
    }

    fun partitionWipeScript(entry: PartitionEntry): String = """
if [ "${'$'}(id -u)" != 0 ]; then echo '需要 root 权限'; exit 1; fi
dd if=/dev/zero of=${shellQuote(entry.path)} bs=4M count=16 conv=fsync
"""

    fun partitionWriteScript(entry: PartitionEntry, inputPath: String): String = """
if [ "${'$'}(id -u)" != 0 ]; then echo '需要 root 权限'; exit 1; fi
dd if=${shellQuote(inputPath)} of=${shellQuote(entry.path)} bs=4M conv=fsync
"""

    fun moduleInstallScript(engine: ModuleEngine, zipPath: String): String {
        val path = shellQuote(zipPath)
        val install = when (engine) {
            ModuleEngine.MAGISK -> """
if command -v magisk >/dev/null 2>&1; then magisk --install-module $path
elif [ -x /data/adb/magisk/magisk ]; then /data/adb/magisk/magisk --install-module $path
else echo '找不到 Magisk'; exit 1; fi
"""
            ModuleEngine.KERNELSU -> """
if command -v ksud >/dev/null 2>&1; then ksud module install $path
elif [ -x /data/adb/ksud ]; then /data/adb/ksud module install $path
elif [ -x /data/adb/ksu/bin/ksud ]; then /data/adb/ksu/bin/ksud module install $path
else echo '找不到 KernelSU 的 ksud'; exit 1; fi
"""
            ModuleEngine.APATCH -> """
if command -v apd >/dev/null 2>&1; then apd module install $path
elif [ -x /data/adb/ap/bin/apd ]; then /data/adb/ap/bin/apd module install $path
elif [ -x /data/adb/apd ]; then /data/adb/apd module install $path
else echo '找不到 APatch 的 apd'; exit 1; fi
"""
        }
        return "if [ \"${'$'}(id -u)\" != 0 ]; then echo '需要 root 权限'; exit 1; fi\n$install"
    }

    fun rebootScript(): String = """
if [ "$(id -u)" != 0 ]; then
    if command -v svc >/dev/null 2>&1; then svc power reboot; else reboot; fi
else
    reboot
fi
"""
}

package io.github.samolego.canta.data.backup

/**
 * 整机分区（玩机语境里俗称「字库」）备份脚本。
 *
 * 按 by-name 分区目录备份除 userdata/cache 外的全部节点；每份镜像立即校验 MD5，并生成
 * 电脑端 fastboot 恢复脚本。应用本身只读不写这些分区，恢复只在用户拿到备份与脚本后另行执行。
 */
object PartitionBackup {
    const val TIMEOUT_MS = 60L * 60L * 1_000L

    /**
     * 运行备份。分区目录优先用 bootdevice/by-name（高通），找不到再用 by-name（联发科等）；
     * 不覆盖已有备份，旧目录先按时间戳改名。tar 失败时保留未压缩镜像，方便重新取走。
     */
    val BACKUP_SCRIPT = """
set -u
BASE=/sdcard/000_Backup
ROOT=''
for D in /dev/block/bootdevice/by-name /dev/block/by-name; do
    if [ -d "${'$'}D" ]; then ROOT="${'$'}D"; break; fi
done
if [ -z "${'$'}ROOT" ]; then echo '找不到分区 by-name 目录'; exit 1; fi
if [ "${'$'}(id -u)" != 0 ]; then echo '备份分区必须使用 root 权限'; exit 1; fi
LIST=$(ls -1 "${'$'}ROOT" | grep -vxE 'userdata|cache' | grep -vE '^[[:space:]]*$') || true
if [ -z "${'$'}LIST" ]; then echo '没有可备份的分区'; exit 1; fi
KERNEL=$(getprop ro.product.device | tr -cd 'A-Za-z0-9._-' | head -c 48)
[ -n "${'$'}KERNEL" ] || KERNEL=unknown
TOTAL=0
OK=0
FAILED=0
for NAME in ${'$'}LIST; do
    SRC="${'$'}ROOT/${'$'}NAME"
    [ -e "${'$'}SRC" ] || { echo "找不到分区：${'$'}NAME"; exit 1; }
    SZ=$(blockdev --getsize64 "${'$'}SRC" 2>/dev/null) || { echo "无法读取分区大小：${'$'}NAME"; exit 1; }
    TOTAL=$((TOTAL + SZ))
done
AVAIL=$(df -Pk /sdcard | tail -n 1 | awk '{ print ${'$'}4 }')
if [ -z "${'$'}AVAIL" ] || [ "${'$'}AVAIL" -lt $((TOTAL / 1024)) ]; then
    echo "可用空间不足：分区共约 $((TOTAL / 1024 / 1024)) MB"; exit 1
fi
if [ -d "${'$'}BASE" ]; then
    OLD="${'$'}BASE.previous.$(date +%Y%m%d-%H%M%S)"
    if ! mv "${'$'}BASE" "${'$'}OLD"; then echo '已有备份目录无法移走'; exit 1; fi
    echo "已有备份已移到 ${'$'}OLD"
fi
if ! mkdir -p "${'$'}BASE"; then echo '无法创建备份目录'; exit 1; fi
SUM="${'$'}BASE/003_MD5Hash.txt"
echo "开始备份 ${'$'}LIST"
: > "${'$'}BASE/001_Backup.log"
for NAME in ${'$'}LIST; do
    SRC="${'$'}ROOT/${'$'}NAME"
    OUT="${'$'}BASE/${'$'}NAME.img"
    if dd if="${'$'}SRC" of="${'$'}OUT" bs=4M; then
        echo "备份成功：${'$'}NAME"
        OK=$((OK + 1))
        echo "${'$'}NAME.img" >> "${'$'}BASE/001_Backup.log"
    else
        echo "备份失败：${'$'}NAME"
        FAILED=$((FAILED + 1))
        rm -f "${'$'}OUT"
        continue
    fi
done
if [ "${'$'}OK" = 0 ]; then echo '没有任何分区备份成功'; exit 1; fi
if command -v md5sum >/dev/null 2>&1; then
    (cd "${'$'}BASE" && while IFS= read -r NAME; do md5sum "${'$'}NAME"; done < 001_Backup.log) > "${'$'}SUM"
elif command -v md5 >/dev/null 2>&1; then
    (cd "${'$'}BASE" && while IFS= read -r NAME; do md5 -r "${'$'}NAME"; done < 001_Backup.log) > "${'$'}SUM"
else
    echo '找不到 md5sum/md5，无法生成校验文件'; exit 1
fi
{
    echo '@echo off'
    echo 'setlocal enabledelayedexpansion'
    echo 'cd /d "%~dp0"'
} > "${'$'}BASE/002_Restore.bat"
while IFS= read -r NAME; do
    P="${'$'}{NAME%.img}"
    case "${'$'}P" in
        super|system|system_a|system_b|vendor|vendor_a|vendor_b|mmcblk0|sda|sdb|sdc|sdd|sde|sdf|sdg) continue ;;
    esac
    echo "fastboot flash ${'$'}P ${'$'}NAME" >> "${'$'}BASE/002_Restore.bat"
done < "${'$'}BASE/001_Backup.log"
echo 'echo Restore commands finished. Reboot according to your device guide.' >> "${'$'}BASE/002_Restore.bat"
echo 'REM super/system/vendor/mmcblk0/SD* are intentionally omitted; restore them with the full firmware if needed.' >> "${'$'}BASE/002_Restore.bat"
printf '备份完成：%s 个分区，失败 %s 个。\n目录：%s\n校验：%s\n' "${'$'}OK" "${'$'}FAILED" "${'$'}BASE" "${'$'}SUM"
cd /sdcard || exit 1
STAMP=$(date +%Y%m%d-%H%M%S)
ARCHIVE="/sdcard/PartitionBackup_${'$'}{KERNEL}_${'$'}{STAMP}.tgz"
if tar -czf "${'$'}ARCHIVE" -C /sdcard 000_Backup; then
    echo "压缩包：${'$'}ARCHIVE"
else
    echo '压缩失败；原始镜像仍保留在备份目录，不影响已完成的备份'
fi
[ "${'$'}FAILED" = 0 ]
"""
}

# 恢复低功耗外放音量衰减：移除 Canta 生成的模块（bind mount），或把直写改回出厂。
LP=
for f in /odm/etc/audio/audio_lowpower_app_list.xml /vendor/etc/audio/audio_lowpower_app_list.xml; do
[ -f "$f" ] && { LP="$f"; break; }
done
MOD=/data/adb/modules/canta_audio_unlock
BAK=/data/local/tmp/canta_lowpower_app_list.bak

# root 判断（同 disable 脚本，Magisk/KernelSU 的 su 经常看不见）
R=
if [ "$(id -u)" = "0" ]; then R=""
elif command -v su >/dev/null 2>&1 || [ -x /system/bin/su ] || [ -x /debug_ramdisk/su ] || [ -x /data/adb/magisk/su ]; then R="su -c"
elif pm list packages 2>/dev/null | grep -qiE 'magisk|kernelsu|apatch|supersu'; then R="su -c"
else
echo "这台机器没有 root：移除模块 / 还原 /odm 都做不到。"
exit 1
fi
if [ -n "$R" ]; then
U=$(timeout 20 su -c 'id -u' </dev/null 2>/dev/null | tr -d '\r')
if [ "$U" != "0" ]; then
echo "su 拿不到 root（没授权 / 授权被拒）：还原不了。"
echo "先在 Magisk / KernelSU 里给 Canta 授权 root，再点一次。"
exit 1
fi
fi

# 1. 有模块 → 卸载 bind mount + 删模块目录。重启后 /odm 原厂文件自然回来。
if [ -d "$MOD" ]; then
if [ -n "$R" ]; then
su -c "umount /odm/etc/audio/audio_lowpower_app_list.xml 2>/dev/null; rm -rf '$MOD'" </dev/null >/dev/null 2>&1
else
umount /odm/etc/audio/audio_lowpower_app_list.xml 2>/dev/null; rm -rf "$MOD" 2>/dev/null
fi
if [ ! -d "$MOD" ]; then
echo "已移除模块 $MOD（并卸载挂载）。"
echo "重启后恢复原厂音量衰减；不重启就 pkill audioserver 试一下也行。"
if [ -n "$R" ]; then su -c "pkill -f audioserver" </dev/null >/dev/null 2>&1; else pkill -f audioserver >/dev/null 2>&1; fi
echo "建议重启一次再听。"
exit 0
fi
echo "ODM_RESTORE_BLOCKED：模块目录删不掉（$MOD 还在）"
exit 1
fi

# 2. 没有模块 → 之前可能是直写改的（少见），从备份还原
if [ -z "$LP" ]; then echo "没找到低功耗清单，没有要还原的东西"; exit 0; fi
if [ ! -f "$BAK" ]; then
echo "没有模块、也没有备份：没有要恢复的东西（出厂那份只能从 ROM 包里重新解出来）。"
exit 1
fi
if [ -n "$R" ]; then su -c "mount -o rw,remount /odm" </dev/null >/dev/null 2>&1; fi
if [ -n "$R" ]; then cp "$BAK" /data/local/tmp/lp_restore.tmp 2>/dev/null; su -c "cp /data/local/tmp/lp_restore.tmp '$LP'" </dev/null >/dev/null 2>&1
else cp "$BAK" /data/local/tmp/lp_restore.tmp 2>/dev/null; cp /data/local/tmp/lp_restore.tmp "$LP" 2>/dev/null; fi
BACK=$(grep -aoE '"[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+"' "$LP" 2>/dev/null | wc -l)
if [ "${BACK:-0}" -gt 0 ]; then
echo "已还原：清单里又有 $BACK 个应用，出厂行为回来了"
if [ -n "$R" ]; then su -c "pkill -f audioserver" </dev/null >/dev/null 2>&1; else pkill -f audioserver >/dev/null 2>&1; fi
echo "已让 audioserver 重启。把播放器划掉再打开。"
exit 0
fi
echo "还原没成 ODM_RESTORE_BLOCKED：清单里还是 ${BACK:-0} 个应用，/odm 写不进去"
echo "备份文件还在：$BAK。用模块 overlay 时把它当成原始文件覆盖回去。"
exit 1

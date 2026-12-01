# 解除低功耗外放音量衰减（K90 Pro Max / myron 这一类）。
#
# /odm 受 AVB/dm-verity 保护，remount+直写几乎必被拒。可靠做法是生成一个 KernelSU / Magisk 模块：
# 开机时 bind mount 一份「volume 与 power_save 全改 1.0」的清单覆盖 /odm 原文件——不改 ODM、重启生效、删模块即恢复。
# 先试一次 remount 直写（少数可写 /odm 的机器能当场生效、免重启），不成再落模块。
LP=
for f in /odm/etc/audio/audio_lowpower_app_list.xml /vendor/etc/audio/audio_lowpower_app_list.xml; do
[ -f "$f" ] && { LP="$f"; break; }
done
if [ -z "$LP" ]; then
echo "没找到低功耗清单（audio_lowpower_app_list.xml），这台机器没有这套机制，不需要改"
exit 1
fi
echo "清单文件：$LP"

# 1. 备份原始清单（保留第一次的，不覆盖）
BAK=/data/local/tmp/canta_lowpower_app_list.bak
if [ -f "$BAK" ]; then
echo "原始备份已存在：$BAK（保留第一次的备份，不覆盖）"
else
if cp "$LP" "$BAK" 2>/dev/null; then echo "已备份原始清单到 $BAK"
else echo "备份失败 BACKUP_FAIL：$BAK 写不进去，为了还能恢复，这次不动清单"; exit 1; fi
fi

# 2. root 判断（沿用 state.sh 三段判断：Magisk/KernelSU 的 su 在文件系统上经常看不见）
R=
if [ "$(id -u)" = "0" ]; then R=""
elif command -v su >/dev/null 2>&1 || [ -x /system/bin/su ] || [ -x /debug_ramdisk/su ] || [ -x /data/adb/magisk/su ]; then R="su -c"
elif pm list packages 2>/dev/null | grep -qiE 'magisk|kernelsu|apatch|supersu'; then R="su -c"
else
echo "这台机器没有 root：生成模块要写 /data/adb/modules，没有 root 做不到。"
echo "免 root 无法解除——只能 root 后走模块 overlay。"
exit 1
fi
if [ -n "$R" ]; then
U=$(timeout 20 su -c 'id -u' </dev/null 2>/dev/null | tr -d '\r')
if [ "$U" != "0" ]; then
echo "su 拿不到 root（没授权 / 授权被拒 / 管理器拦了）：这台机器改不了。"
echo "先在 Magisk / KernelSU 里给 Canta 授权 root，再点一次。"
exit 1
fi
echo "su 可用（uid=$U）"
fi

# 3. 生成解锁清单：每个 template 有两个衰减系数，都要改成 1.0。
#    volume 是音量、power_save 是省电功率——只改 volume 不改 power_save，引擎仍按 power_save
#    压功率，外放还是小（K90 Pro Max 之前「点了没效果」就是漏了这一个）。保留包名、分组。
GEN=/data/local/tmp/canta_lowpower_unlock.xml
sed -E 's#volume="[0-9.]+"#volume="1.0"#g; s#power_save="[0-9.]+"#power_save="1.0"#g' "$LP" > "$GEN" 2>/dev/null
if ! grep -q 'volume="1.0"' "$GEN" 2>/dev/null; then
# 结构不认（二进制 / 属性带空格 / 换行奇怪）：退回「清空 <package> 节点」兜底
sed -E 's#(<package[^>]*>)[^<]*(</package>)#\1\2#g' "$LP" > "$GEN" 2>/dev/null
echo "警告：没认出 volume 属性，改用清空 <package> 节点的老办法"
fi

# 4. 先试 remount 直写（少数可写 /odm 的机器当场生效，免重启）
if [ -n "$R" ]; then su -c "mount -o rw,remount /odm" </dev/null >/dev/null 2>&1; fi
if [ -n "$R" ]; then su -c "cp '$GEN' '$LP'" </dev/null >/dev/null 2>&1; else cp "$GEN" "$LP" 2>/dev/null; fi
if grep -q 'volume="1.0"' "$LP" 2>/dev/null && grep -q 'power_save="1.0"' "$LP" 2>/dev/null; then
echo "已直接写入 /odm，当场生效（免重启）。"
if [ -n "$R" ]; then su -c "pkill -f audioserver" </dev/null >/dev/null 2>&1; else pkill -f audioserver >/dev/null 2>&1; fi
echo "已让 audioserver 重启。还原点「恢复原厂」。系统升级会覆盖这次修改。"
exit 0
fi

# 5. 直写被 AVB 挡 → 生成 KernelSU / Magisk 模块（bind mount 覆盖，不碰 ODM）
if [ ! -d /data/adb/modules ]; then
echo "ODM_WRITE_BLOCKED：/odm 写不进去，又没找到 /data/adb/modules（没装 Magisk / KernelSU / APatch）。"
echo "只能装一个 root 管理器后重试。"
exit 1
fi
TMP=/data/local/tmp/canta_audio_unlock
MOD=/data/adb/modules/canta_audio_unlock
rm -rf "$TMP" 2>/dev/null
mkdir -p "$TMP/runtime" 2>/dev/null || { echo "建临时目录失败 MODULE_WRITE_FAIL：$TMP"; exit 1; }
cp "$GEN" "$TMP/runtime/audio_lowpower_app_list.xml" 2>/dev/null
cat > "$TMP/module.prop" <<'EOF'
id=canta_audio_unlock
name=Canta 音频解锁
version=1.0
versionCode=1
author=Canta
description=解除 K90 Pro Max 低功耗外放音量衰减（volume 与 power_save 全改 1.0，bind mount 覆盖 /odm，重启生效）
EOF
cat > "$TMP/post-fs-data.sh" <<'EOF'
#!/system/bin/sh
MODDIR=${0%/*}
SRC=/odm/etc/audio/audio_lowpower_app_list.xml
XML="$MODDIR/runtime/audio_lowpower_app_list.xml"
[ -f "$XML" ] || exit 1
chown 0:0 "$XML" 2>/dev/null
chmod 0644 "$XML" 2>/dev/null
# 沿用原文件 SELinux 上下文，保证 audioserver 读得动；读不到就退回 vendor_configs_file
CTX=$(ls -Z "$SRC" 2>/dev/null | awk '{print $1}')
[ -z "$CTX" ] && CTX=u:object_r:vendor_configs_file:s0
chcon "$CTX" "$XML" 2>/dev/null
mount --bind "$XML" "$SRC" || exit 1
EOF
cat > "$TMP/uninstall.sh" <<'EOF'
#!/system/bin/sh
umount /odm/etc/audio/audio_lowpower_app_list.xml 2>/dev/null
EOF
# 复制进模块目录并给权限
if [ -n "$R" ]; then
su -c "rm -rf '$MOD' && cp -r '$TMP' '$MOD' && chmod 0755 '$MOD/post-fs-data.sh' '$MOD/uninstall.sh' && chmod 0644 '$MOD/module.prop' '$MOD/runtime/audio_lowpower_app_list.xml'" </dev/null >/dev/null 2>&1
else
rm -rf "$MOD" 2>/dev/null; cp -r "$TMP" "$MOD" 2>/dev/null
fi
if [ -f "$MOD/runtime/audio_lowpower_app_list.xml" ] && [ -f "$MOD/post-fs-data.sh" ]; then
echo "模块已生成：$MOD"
echo "重启后生效：开机时 bind mount 覆盖 /odm 的清单，B站/抖音外放不再被压低。"
echo "恢复：点「恢复原厂」移除模块，或到 KernelSU/Magisk 里禁用/删除本模块后重启。"
echo "说明：这是 overlay，不改 /odm 原文件；系统升级后可能需要重新生成一次。"
exit 0
fi
echo "MODULE_WRITE_FAIL：模块没写进去（$MOD 不完整）"
exit 1

# 解除音效压制（K90 标准版这一类）：清空 audio_effects_config.json 的 app_profiles，统一回默认音效。
#
# 这类机器没有 audio_lowpower_app_list.xml，压外放的是这份 JSON 的 app_profiles（按应用把抖音/B站
# 塞进降音效的 profile）。先输出完整内容供诊断，再尝试清空 app_profiles；/odm 只读就生成模块 bind mount。
EP=
for f in /odm/etc/audio/audio_effects_config.json /vendor/etc/audio/audio_effects_config.json; do
[ -f "$f" ] && { EP="$f"; break; }
done
if [ -z "$EP" ]; then
echo "没找到音效配置（audio_effects_config.json），这台机器没有这套机制"
exit 1
fi
echo "音效配置：$EP"
# 完整内容进日志，服务端能看到 app_profiles 的确切结构（下一轮据此精调）。
echo "=====EFFECTS_JSON====="
cat "$EP" 2>/dev/null
echo "=====END====="

# root 判断（同 lowpower 脚本：Magisk/KernelSU 的 su 在文件系统上经常看不见）
R=
if [ "$(id -u)" = "0" ]; then R=""
elif command -v su >/dev/null 2>&1 || [ -x /system/bin/su ] || [ -x /debug_ramdisk/su ] || [ -x /data/adb/magisk/su ]; then R="su -c"
elif pm list packages 2>/dev/null | grep -qiE 'magisk|kernelsu|apatch|supersu'; then R="su -c"
else
echo "这台机器没有 root：改 /odm 需要 root。"
exit 1
fi
if [ -n "$R" ]; then
U=$(timeout 20 su -c 'id -u' </dev/null 2>/dev/null | tr -d '\r')
if [ "$U" != "0" ]; then
echo "su 拿不到 root（没授权 / 授权被拒 / 管理器拦了）：这台机器改不了。"
echo "先在 Magisk / KernelSU 里给 Canta 授权 root，再点一次。"
exit 1
fi
fi

# 备份原始配置（保留第一次的，不覆盖）
BAK=/data/local/tmp/canta_effects_config.bak
if [ -f "$BAK" ]; then
echo "原始备份已存在：$BAK（保留第一次的备份）"
else
if [ -n "$R" ]; then su -c "cp '$EP' '$BAK'" </dev/null >/dev/null 2>&1; else cp "$EP" "$BAK" 2>/dev/null; fi
[ -f "$BAK" ] && echo "已备份原始配置到 $BAK" || { echo "备份失败 BACKUP_FAIL"; exit 1; }
fi

# 生成「app_profiles 清空」的配置：优先 python3（JSON 精确处理），否则 awk 按缩进清空（app_profiles 是最后一个 key）。
GEN=/data/local/tmp/canta_effects_unlock.json
if command -v python3 >/dev/null 2>&1; then
python3 -c "import json;d=json.load(open('$EP'));d['app_profiles']={};json.dump(d,open('$GEN','w'),indent=2)" 2>/dev/null
else
awk '/^[[:space:]]*"app_profiles"/{print "    \"app_profiles\": {}";in_app=1;next} in_app&&/^}/{print "}";in_app=0;next} in_app{next} {print}' "$EP" > "$GEN" 2>/dev/null
fi
# 验证：app_profiles 必须是空对象、且三个分组都被清掉，否则只做读取和备份，不写损坏的 JSON。
if grep -q '"app_profiles"[[:space:]]*:[[:space:]]*{}' "$GEN" 2>/dev/null && ! grep -q '"long_video"\|"short_video"\|"navigation"' "$GEN" 2>/dev/null; then
: # 清空成功
else
echo "JSON 结构没认出来（可能嵌套多层、或格式特殊）：这一版只做了读取和备份，清空留给下一版。"
echo "完整内容已经输出在上面，发给开发者就能精调。"
exit 0
fi

# 先试 remount 直写（少数可写 /odm 的机器当场生效）
if [ -n "$R" ]; then su -c "mount -o rw,remount /odm" </dev/null >/dev/null 2>&1; fi
if [ -n "$R" ]; then su -c "cp '$GEN' '$EP'" </dev/null >/dev/null 2>&1; else cp "$GEN" "$EP" 2>/dev/null; fi
if grep -q '"app_profiles"[[:space:]]*:[[:space:]]*{}' "$EP" 2>/dev/null; then
echo "已直接写入 /odm，当场生效（免重启）。"
if [ -n "$R" ]; then su -c "pkill -f audioserver" </dev/null >/dev/null 2>&1; else pkill -f audioserver >/dev/null 2>&1; fi
echo "已让 audioserver 重启。还原点「恢复原厂」。系统升级会覆盖这次修改。"
exit 0
fi

# 直写被 AVB 挡 → 生成 KernelSU / Magisk 模块（bind mount 覆盖，不碰 ODM）
if [ ! -d /data/adb/modules ]; then
echo "ODM_WRITE_BLOCKED：/odm 写不进去，又没找到 /data/adb/modules（没装 Magisk / KernelSU / APatch）。"
echo "只能装一个 root 管理器后重试。"
exit 1
fi
TMP=/data/local/tmp/canta_effects_unlock_mod
MOD=/data/adb/modules/canta_effects_unlock
rm -rf "$TMP" 2>/dev/null
mkdir -p "$TMP/runtime" 2>/dev/null || { echo "建临时目录失败 MODULE_WRITE_FAIL：$TMP"; exit 1; }
cp "$GEN" "$TMP/runtime/audio_effects_config.json" 2>/dev/null
cat > "$TMP/module.prop" <<'EOF'
id=canta_effects_unlock
name=Canta 音效解锁
version=1.0
versionCode=1
author=Canta
description=清空 K90 音效配置 app_profiles（统一默认音效，bind mount 覆盖 /odm，重启生效）
EOF
cat > "$TMP/post-fs-data.sh" <<'EOF'
#!/system/bin/sh
MODDIR=${0%/*}
SRC=/odm/etc/audio/audio_effects_config.json
JSON="$MODDIR/runtime/audio_effects_config.json"
[ -f "$JSON" ] || exit 1
chown 0:0 "$JSON" 2>/dev/null
chmod 0644 "$JSON" 2>/dev/null
CTX=$(ls -Z "$SRC" 2>/dev/null | awk '{print $1}')
[ -z "$CTX" ] && CTX=u:object_r:vendor_configs_file:s0
chcon "$CTX" "$JSON" 2>/dev/null
mount --bind "$JSON" "$SRC" || exit 1
EOF
cat > "$TMP/uninstall.sh" <<'EOF'
#!/system/bin/sh
umount /odm/etc/audio/audio_effects_config.json 2>/dev/null
EOF
if [ -n "$R" ]; then
su -c "rm -rf '$MOD' && cp -r '$TMP' '$MOD' && chmod 0755 '$MOD/post-fs-data.sh' '$MOD/uninstall.sh' && chmod 0644 '$MOD/module.prop' '$MOD/runtime/audio_effects_config.json'" </dev/null >/dev/null 2>&1
else
rm -rf "$MOD" 2>/dev/null; cp -r "$TMP" "$MOD" 2>/dev/null
fi
if [ -f "$MOD/runtime/audio_effects_config.json" ] && [ -f "$MOD/post-fs-data.sh" ]; then
echo "模块已生成：$MOD"
echo "重启后生效：开机时 bind mount 覆盖 /odm 的音效配置，抖音/B站外放不再被降音效。"
echo "恢复：点「恢复原厂」移除模块，或到 KernelSU/Magisk 里禁用/删除本模块后重启。"
exit 0
fi
echo "MODULE_WRITE_FAIL：模块没写进去（$MOD 不完整）"
exit 1

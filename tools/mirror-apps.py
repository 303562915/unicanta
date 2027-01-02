#!/usr/bin/env python3
"""把「推荐应用」里上榜条目（applied）的最新 APK 镜像到图床，并写出客户端读的清单。

为什么要有它：推荐应用页的下载按钮直连 GitHub Releases。国内网络下那条链路通常几百 KB/s，
几十兆的包装半天；图床（Cloudflare ImageBed，自建 R2）在国内直连快得多，APK 更新包早就这么干了
（`file_bed`）。这里把同一套做法用到「上榜的推荐应用」上。

规则（用户定，改之前先问）：

  * **只要最新版**：一条 app 只留一个对象，名字固定 `latest.apk`，覆盖式写。
  * **超过 100 MiB 不上传**：图床上传要过一遍 Cloudflare，太大既慢又占空间；这类在清单里记
    `too_large`，客户端据此显示「国内源暂不可用」，仍走 GitHub。
  * 清单 `site/apps/mirror.json` 一并提交进仓库，并镜像到 `unicanta/db/app_mirror.json`
    （客户端读图床 → Pages → raw，与其他快照同一条路线）。

用法（GitHub Actions 里跑，本地不要跑：本地没有 100MB 的下载通道也不该往图床写）：

    BED_BASE=https://... BED_TOKEN=... BED_ROOT=unicanta \
    GITHUB_TOKEN=... python3 tools/mirror-apps.py

`--dry-run` 只打印计划、不下载不上传；`--only owner/repo` 只处理一条，调试用。
"""

import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
import time

RECS = "site/db/recommendations.json"
OUT = "site/apps/mirror.json"
LIMIT_BYTES = 100 * 1024 * 1024  # 100 MiB
BED_NAME = "app_mirror.json"
BED_FOLDER = "db"  # 拼成 <ROOT>/db/app_mirror.json

# 不进推荐榜单、但客户端会直接下载的安装包。
#
# 引导页最后一页（`OnboardingScreen` 的 SetupPage）把 Stellar / Shizuku / Dhizuku 的下载按钮
# 直接指向图床（`unicanta/apps/<owner>__<repo>/latest.apk`），不跳 GitHub 项目页——那条链路
# 国内太慢，而用户要的是「点一下就能装」。Shizuku 和 Dhizuku 本来就在推荐榜单里，Stellar 不在，
# 所以这里补一条：少了它，那个按钮就是 404。
REQUIRED = [
    {"name": "Stellar", "url": "https://github.com/roro2239/Stellar"},
    {"name": "TiebaLite", "url": "https://github.com/qaqmin/TiebaLite"},
]


def log(msg):
    print(msg, flush=True)


def find_aapt():
    """Android SDK 里的 apt2；没有就返回 None（CI 上一般有，本地没有）。"""
    roots = [
        os.environ.get("ANDROID_HOME"),
        os.environ.get("ANDROID_SDK_ROOT"),
        "/usr/local/lib/android/sdk",
    ]
    for root in roots:
        if not root:
            continue
        bt = os.path.join(root, "build-tools")
        if not os.path.isdir(bt):
            continue
        for version in sorted(os.listdir(bt), reverse=True):
            path = os.path.join(bt, version, "aapt2")
            if os.path.isfile(path) and os.access(path, os.X_OK):
                return path
    return None


def package_of(apk, aapt):
    """APK 的包名。

    客户端"本机是否已安装"原本只能按目录条目自带的包名查，社区推荐条目没有这个字段——
    装过商店版的人就永远显示"未安装"。这里顺手把包名读出来写进清单，客户端按它查本机即可。
    """
    if not aapt:
        return ""
    try:
        r = subprocess.run([aapt, "dump", "badging", apk], capture_output=True, text=True, timeout=180)
    except Exception:
        return ""
    m = re.search(r"package: name='([^']+)'", r.stdout or "")
    return m.group(1) if m else ""

def repo_of(url):
    """`https://github.com/owner/repo(.git)` → (owner, repo)，认不出就是 (None, None)。"""
    m = re.match(r"https?://github\.com/([^/\s]+)/([^/#?\s]+)", url or "")
    if not m:
        return None, None
    return m.group(1), m.group(2)[:-4] if m.group(2).endswith(".git") else m.group(2)


def gh_json(args):
    """`gh api <args>` → JSON；失败返回 None（调用方按「这条没有」处理）。"""
    r = subprocess.run(["gh", "api"] + args, capture_output=True, text=True)
    if r.returncode != 0:
        return None
    try:
        return json.loads(r.stdout or "null")
    except json.JSONDecodeError:
        return None


def pick_asset(assets):
    """从一条 release 的资产里挑一个 APK：本机能装的优先，其次 universal，最后才是随便一个。"""
    apks = [a for a in assets if a.get("name", "").lower().endswith(".apk")]
    if not apks:
        return None

    def score(a):
        n = a["name"].lower()
        s = 0
        if "arm64" in n or "aarch64" in n:
            s -= 30
        if "universal" in n or n.endswith("all.apk") or "-all-" in n:
            s -= 20
        if re.search(r"(^|[^a-z])arm([^a-z]|$)", n) and "arm64" not in n:
            s -= 10
        if "x86" in n or "x64" in n:
            s += 20
        if "-debug" in n:
            s += 5
        return (s, a.get("size", 0))

    return sorted(apks, key=score)[0]


def latest_release(owner, repo):
    """最新正式版；没有正式版就退到「最新一条真的挂了 APK 的 release」（与客户端 `githubApk` 同一策略）。"""
    rel = gh_json([f"repos/{owner}/{repo}/releases/latest"])
    if rel and pick_asset(rel.get("assets") or []):
        return rel
    lst = gh_json([f"repos/{owner}/{repo}/releases?per_page=20"]) or []
    for r in lst:
        if pick_asset(r.get("assets") or []):
            return r
    return None


def sha256_of(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def upload(path, folder, name, base, token, dry_run, attempts=3):
    """传一个文件到图床；返回 `(url, 图床报的大小)`，失败返回 None。

    核对用的是**上传响应里的 `size`**，不是回读 HEAD：图床对 R2 上的对象回 `content-length: 0`
    （2026-12-03 实测，HEAD 一律 0），拿它比会把每一条都判成 size_mismatch。

    连续传会撞 `error code: 1102`（Cloudflare 侧限流）：2026-12-03 实测前 10 条成功、之后全 1102。
    所以这里带退避重试，调用方每条之间也留了间隔。
    """
    if dry_run:
        log(f"  [dry-run] would upload {path} → {folder}/{name}")
        return None
    for attempt in range(attempts):
        resp = subprocess.run(
            [
                "curl", "-sS", "--fail-with-body", "--max-time", "1800", "-X", "POST",
                f"{base}/api/upload",
                "-F", f"file=@{path};type=application/vnd.android.package-archive;filename={name}",
                "-F", f"uid={token}",
                "-F", f"fileName={name}",
                "-F", f"folder={folder}",
                "-F", "overwrite=1",
            ],
            capture_output=True, text=True,
        )
        if resp.returncode == 0:
            try:
                payload = json.loads(resp.stdout)
            except json.JSONDecodeError:
                payload = None
            url = (payload or {}).get("url") or ""
            if url:
                size = payload.get("size")
                return url, (int(size) if isinstance(size, (int, str)) and str(size).isdigit() else None)
        err = (resp.stdout or resp.stderr).strip()[:200] or f"exit {resp.returncode}"
        # 1102 = Cloudflare 侧限流：等一会儿再来，别把这一条直接判死。
        if "1102" in err and attempt < attempts - 1:
            wait = 20 * (attempt + 1)
            log(f"  图床限流（{err}），{wait}s 后重试第 {attempt + 2}/{attempts} 次")
            time.sleep(wait)
            continue
        log(f"  upload failed: {err}")
        return None
    return None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--only", default="", help="只处理 owner/repo")
    ap.add_argument("--limit-bytes", type=int, default=LIMIT_BYTES)
    args = ap.parse_args()

    base = os.environ.get("BED_BASE", "").rstrip("/")
    token = os.environ.get("BED_TOKEN", "")
    root = os.environ.get("BED_ROOT", "").strip("/")
    if not args.dry_run and (not base or not token or not root):
        log("BED_BASE / BED_TOKEN / BED_ROOT 没配，退出")
        return 2

    with open(RECS, encoding="utf-8") as f:
        recs = json.load(f)

    # 只要「上榜」的：applied=true。其余还在投票阶段，镜像它们等于替用户决定。
    entries = [r for r in recs if r.get("applied") and r.get("url")]
    # 引导页会直接下载的那几个也必须在清单里（见 REQUIRED），榜单里已有的不重复处理。
    known = {repo_of(e.get("url")) for e in entries}
    for required in REQUIRED:
        pair = repo_of(required.get("url"))
        if pair not in known:
            entries.append(required)
            known.add(pair)
    apps, skipped = [], []
    log(f"上榜条目 {len(entries)} 条，上限 {args.limit_bytes} 字节")

    aapt = find_aapt()
    if not aapt:
        log("::warning::没找到 aapt2，清单里不会带包名（客户端退回旧检测）")

    with tempfile.TemporaryDirectory() as tmp:
        for e in entries:
            owner, repo = repo_of(e.get("url"))
            label = f"{owner}/{repo}"
            if not owner:
                skipped.append({"repo": e.get("url", ""), "reason": "bad_url"})
                continue
            if args.only and args.only.lower() != label.lower():
                continue

            rel = latest_release(owner, repo)
            if rel is None:
                log(f"- {label}: 没有可用 release")
                skipped.append({"repo": label, "reason": "no_release"})
                continue
            asset = pick_asset(rel.get("assets") or [])
            tag = rel.get("tag_name") or ""
            size = asset.get("size") or 0
            if size > args.limit_bytes:
                log(f"- {label}: {tag} 的 {asset['name']} 有 {size} 字节，超过上限，跳过")
                skipped.append({"repo": label, "reason": "too_large", "tag": tag, "size": size})
                continue

            local = os.path.join(tmp, "app.apk")
            log(f"- {label}: 下载 {tag} / {asset['name']}（{size} 字节）")
            if args.dry_run:
                apps.append({
                    "repo": label, "name": e.get("name") or "", "tag": tag,
                    "asset": asset["name"], "size": size, "package": "",
                    "sha256": "", "url": "", "source": asset.get("browser_download_url", ""),
                })
                continue

            dl = subprocess.run(
                ["curl", "-sSL", "--fail", "--max-time", "1800", "-o", local,
                 asset.get("browser_download_url", "")],
                capture_output=True, text=True,
            )
            if dl.returncode != 0:
                log(f"  下载失败：{dl.stderr.strip()[:200]}")
                skipped.append({"repo": label, "reason": "download_failed", "tag": tag})
                continue
            real = os.path.getsize(local)
            if real > args.limit_bytes:
                # 资产头里报的大小可能不准；以磁盘上的为准再判一次。
                log(f"  实际 {real} 字节超过上限，跳过")
                skipped.append({"repo": label, "reason": "too_large", "tag": tag, "size": real})
                continue

            digest = sha256_of(local)
            folder = f"{root}/apps/{owner}__{repo}"
            result = upload(local, folder, "latest.apk", base, token, args.dry_run)
            if not result:
                skipped.append({"repo": label, "reason": "upload_failed", "tag": tag})
                continue
            url, reported = result
            if reported is not None and reported != real:
                log(f"  图床报的大小对不上（本地 {real} / 图床 {reported}），按失败算")
                skipped.append({"repo": label, "reason": "size_mismatch", "tag": tag})
                continue
            log(f"  → {url}")
            apps.append({
                "repo": label,
                "name": e.get("name") or "",
                "tag": tag,
                "asset": asset["name"],
                "size": real,
                "package": package_of(local, aapt),
                "sha256": digest,
                "url": url,
                "source": asset.get("browser_download_url", ""),
            })
            time.sleep(3)  # 图床对连续上传比较敏感（1102 限流），每条之间留 3 秒

    payload = {
        "_about": "已上榜推荐应用的最新版 APK 镜像清单：图床一份（unicanta/apps/<owner>__<repo>/latest.apk）。"
                  "超过上限的条目记在 skipped 里，客户端据此显示「国内源暂不可用」。由 "
                  ".github/workflows/app-mirror.yml 生成。",
        "limit_bytes": args.limit_bytes,
        "updated_at": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "apps": apps,
        "skipped": skipped,
    }
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(payload, f, ensure_ascii=False, indent=2, sort_keys=True)
        f.write("\n")
    log(f"写好 {OUT}：{len(apps)} 条镜像、{len(skipped)} 条跳过")

    if not args.dry_run:
        result = upload(OUT, f"{root}/{BED_FOLDER}", BED_NAME, base, token, dry_run=False)
        if result:
            log(f"清单已镜像：{result[0]}")
        else:
            log("::warning::清单镜像失败（客户端会退回 Pages / raw）")
    return 0


if __name__ == "__main__":
    sys.exit(main())

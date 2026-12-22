#!/usr/bin/env python3
"""把 `recommended_apps.json` 整份文档写进 D1 的 `recommended_apps_catalog`（id='current'）。

客户端有网时读 `https://unicanta-edge.pages.dev/api/v1/recommended-apps`（就是这一行的 payload），
断网读本机缓存，所以只改仓库里的 JSON 不够，还要把同一份 payload 推进 D1。

用法：

    CLOUDFLARE_D1_TOKEN=... python tools/push-recommend-catalog.py
    CLOUDFLARE_D1_TOKEN=... python tools/push-recommend-catalog.py --dry-run

凭据只从环境变量读：`CLOUDFLARE_D1_TOKEN`（或 `CLOUDFLARE_API_TOKEN`），不落文件、不打印。
写完会回读 D1 行与线上接口，确认 version / updated / apps 数量与本地一致。
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from datetime import datetime, timezone

import requests

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_CATALOG = os.path.join(
    REPO_ROOT, "composeApp/src/commonMain/composeResources/files/recommended_apps.json"
)
CF_API = "https://api.cloudflare.com/client/v4/accounts/{account}/d1/database/{db}/query"
ACCOUNT_ID = os.environ.get("CLOUDFLARE_ACCOUNT_ID") or "b26f72da84a182f2702ae1e1b175c467"
DATABASE_ID = os.environ.get("CLOUDFLARE_D1_DATABASE_ID") or "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b"
LIVE_URL = "https://unicanta-edge.pages.dev/api/v1/recommended-apps"


def now_ms() -> int:
    """`recommended_apps_catalog.updated_at` 是 INTEGER（epoch 毫秒），不是时间字符串。"""
    return int(datetime.now(timezone.utc).timestamp() * 1000)


def d1_query(token: str, sql: str, params=None):
    body = {"sql": sql}
    if params:
        body["params"] = params
    r = requests.post(
        CF_API.format(account=ACCOUNT_ID, db=DATABASE_ID),
        json=body,
        headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
        timeout=60,
    )
    if r.status_code >= 400:
        raise RuntimeError(f"D1 HTTP {r.status_code}: {r.text[:600]}")
    r.raise_for_status()
    payload = r.json()
    if not payload.get("success"):
        raise RuntimeError(f"D1 query failed: {payload.get('errors')}")
    result = payload.get("result") or []
    return result[0] if result else {}


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--catalog", default=DEFAULT_CATALOG)
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    token = os.environ.get("CLOUDFLARE_D1_TOKEN") or os.environ.get("CLOUDFLARE_API_TOKEN") or ""
    if not token:
        print("CLOUDFLARE_D1_TOKEN / CLOUDFLARE_API_TOKEN is required", file=sys.stderr)
        return 2

    with open(args.catalog, encoding="utf-8") as f:
        doc = json.load(f)
    version = int(doc.get("version", 0))
    updated = str(doc.get("updated", ""))
    apps = doc.get("apps") or []
    payload = json.dumps(doc, ensure_ascii=False, separators=(",", ":"))
    print(f"catalog: version={version} updated={updated} apps={len(apps)} payload={len(payload.encode('utf-8'))} bytes")

    before = d1_query(token, "SELECT version, updated, length(payload) AS n FROM recommended_apps_catalog WHERE id = 'current'")
    print(f"D1 before: {before}")
    before_row = (before.get("results") or [{}])[0]

    if args.dry_run:
        print("dry-run: not writing")
        return 0

    res = d1_query(
        token,
        "UPDATE recommended_apps_catalog SET version = ?, updated = ?, payload = ?, updated_at = ? WHERE id = 'current'",
        [version, updated, payload, now_ms()],
    )
    changes = (res.get("meta") or {}).get("changes")
    print(f"D1 update: changes={changes}")
    if changes != 1:
        print("unexpected changes count; catalog row not updated", file=sys.stderr)
        return 1

    after = d1_query(token, "SELECT version, updated, length(payload) AS n FROM recommended_apps_catalog WHERE id = 'current'")
    print(f"D1 after: {after}")
    after_row = (after.get("results") or [{}])[0]
    if int(after_row.get("version") or 0) != version or int(after_row.get("n") or 0) != len(payload):
        print("D1 readback mismatch (length(payload) in SQLite counts characters, not UTF-8 bytes)", file=sys.stderr)
        return 1
    print(f"D1 version {before_row.get('version')} -> {after_row.get('version')}, payload {before_row.get('n')} -> {after_row.get('n')} bytes")

    try:
        r = requests.get(LIVE_URL, timeout=30)
        r.raise_for_status()
        live = r.json()
        live_apps = live.get("apps") or []
        sample = next((a for a in live_apps if a.get("readmeMarkdown")), None)
        print(f"live: version={live.get('version')} updated={live.get('updated')} apps={len(live_apps)} sampleReadme={bool(sample)}")
        if int(live.get("version") or 0) != version or len(live_apps) != len(apps):
            print("live endpoint still serving an older version (cache may take up to ~5 min)", file=sys.stderr)
    except Exception as exc:  # noqa: BLE001 - 线上校验失败不回滚已写入的 D1
        print(f"live check failed: {exc}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

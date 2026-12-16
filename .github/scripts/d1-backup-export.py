#!/usr/bin/env python3
"""把 Cloudflare D1 的公开快照 / 本机权威投影导出成 db-backup 的 delta。

只读：所有 SQL 都是 SELECT。输出与 .github/workflows/db-backup.yml 里
「Dump the community tables」原先由 Supabase 产生的 /tmp/delta.json 同形状，
后续 Merge / Write meta / client snapshot 步骤直接消费。

隐私白名单（与 workflow 头部一致）：
  * 只读 *_visible 视图（公开列 + 本机 D1 直写行），不碰 identity/device/token、
    deletion_records、积分商城、遥测、聊天表；
  * airport_entries_visible 的 has_subscription / subscribe_url 不进输出；
  * plans_visible 的 owner_name 不进输出；
  * package_scores_snapshot 只读公开聚合列 pkg / uninstalls / small_batch / verdict /
    updated_at / main_rom；source_id_order / snapshot_generation 只在内部排序、不进输出；
  * D1 不保存 Supabase 时代的逐人 plan_votes：归档沿用上一版归档里的历史行
    （created_at 不是 D1 本机 UTC 格式 Z 的行）作为基线，再叠加本机 plan_votes 表
    的真实增量；不伪造逐人票。

package_scores 的形状约定（旧客户端 / site/db/package_scores.json）：
  [{"rom": "...", "rom_version": -1, "scores": [
      {"pkg": "...", "uninstalls": 3, "small_batch": true, "verdict": "SAFE",
       "updated_at": "..."}
  ]}]
D1 的 package_scores_snapshot 是全局聚合（每包一行，带 main_rom），没有按 ROM / 版本
拆分过的计数。这里用 main_rom 作为分组 rom、rom_version 固定为 -1（整个家族约定），
并把 main_rom 从行里去掉，只保留旧快照的 5 个行字段；main_rom 为空时归到 "unknown"
（与 telemetry record() 对空 rom 的兜底一致）。它不能还原旧 Supabase 按 (rom,
rom_version) 算出的逐版本分组与精确计数，这是 D1 投影本身的口径限制。
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

ACCOUNT_ID = os.environ.get("CLOUDFLARE_ACCOUNT_ID") or "b26f72da84a182f2702ae1e1b175c467"
DATABASE_ID = os.environ.get("CLOUDFLARE_D1_DATABASE_ID") or "3fd49186-eaa0-4316-8cc8-a2dbfc2cf71b"
MAX_SAFE_INT = 2**53 - 1
# D1 本机表写入的 created_at 一律是 27 位 UTC（vote-write.js / 0010 的 CHECK）；
# Supabase 时代的旧归档行是 `+00:00` 这种带偏移量的格式。用它区分「历史基线」和
# 「D1 本机增量」，这样本机取消的票下一轮会从归档里消失，历史行则原样保留。
D1_LOCAL_UTC = re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{6}Z$")

_TOKEN = ""


def d1_token() -> str:
    global _TOKEN
    if not _TOKEN:
        _TOKEN = (
            os.environ.get("CLOUDFLARE_D1_TOKEN")
            or os.environ.get("CLOUDFLARE_API_TOKEN")
            or ""
        ).strip()
    if not _TOKEN:
        raise SystemExit("缺少 CLOUDFLARE_D1_TOKEN / CLOUDFLARE_API_TOKEN")
    return _TOKEN


def d1_query(sql: str, params: list) -> list:
    """执行一条只读 SQL，返回 results 行。失败重试 5 次后抛错（让 workflow 失败）。"""
    if not sql.lstrip().upper().startswith("SELECT"):
        raise SystemExit(f"拒绝非只读 SQL：{sql[:80]}")
    url = (
        f"https://api.cloudflare.com/client/v4/accounts/{ACCOUNT_ID}"
        f"/d1/database/{DATABASE_ID}/query"
    )
    data = json.dumps({"sql": sql, "params": params}, ensure_ascii=False).encode("utf-8")
    headers = {
        "Authorization": f"Bearer {d1_token()}",
        "Content-Type": "application/json",
    }
    last = ""
    for attempt in range(1, 6):
        try:
            req = urllib.request.Request(url, data=data, headers=headers, method="POST")
            with urllib.request.urlopen(req, timeout=90) as resp:
                payload = json.loads(resp.read().decode("utf-8"))
        except Exception as exc:  # 网络 / HTTP 非 2xx / JSON 解析失败
            last = f"{type(exc).__name__}: {exc}"
        else:
            if payload.get("success") and payload.get("result"):
                block = payload["result"][0]
                if block.get("success", True):
                    rows = block.get("results")
                    if isinstance(rows, list):
                        return rows
                    last = "D1 响应缺少 results 数组"
                else:
                    last = json.dumps(block, ensure_ascii=False)[:300]
            else:
                errs = payload.get("errors")
                last = json.dumps(errs if errs else payload, ensure_ascii=False)[:300]
        if attempt < 5:
            wait = attempt * 10
            print(
                f"D1 查询第 {attempt} 次失败（{last[:160]}），{wait}s 后重试",
                file=sys.stderr,
            )
            time.sleep(wait)
    raise SystemExit(f"D1 查询失败：{last}")


def fetch(select_list: str, from_sql: str, order_expr: str, page_size: int) -> list:
    """按 order_expr 做 keyset 分页，避免一次响应过大 / OFFSET 扫描。"""
    rows = []
    last = None
    while True:
        if last is None:
            sql = (
                f"SELECT {select_list}, {order_expr} AS __order FROM {from_sql} "
                f"ORDER BY {order_expr} LIMIT ?"
            )
            params = [page_size]
        else:
            sql = (
                f"SELECT {select_list}, {order_expr} AS __order FROM {from_sql} "
                f"WHERE {order_expr} > ? ORDER BY {order_expr} LIMIT ?"
            )
            params = [last, page_size]
        batch = d1_query(sql, params)
        if not batch:
            break
        rows.extend(batch)
        if len(batch) < page_size:
            break
        last = batch[-1]["__order"]
    return rows


def text(value) -> str:
    return "" if value is None else str(value)


def id_value(value):
    """旧归档的 id 是 JSON 数字；本地 16 位 id 仍在 JS 安全整数内，超界才退回字符串。"""
    if value is None:
        return None
    raw = str(value)
    if raw.isdigit() and len(raw) <= 16:
        number = int(raw)
        if number <= MAX_SAFE_INT:
            return number
    return raw


def json_value(value, expected):
    if value is None or value == "":
        return {} if expected is dict else []
    parsed = json.loads(value)
    if not isinstance(parsed, expected):
        raise SystemExit(f"D1 JSON 列类型不对：期望 {expected.__name__}，实际 {type(parsed).__name__}")
    return parsed


def project_package_scores(rows: list) -> list:
    """D1 全局平铺行 → 旧 package_scores.json 的分组形状。

    * 只保留旧行字段 pkg / uninstalls / small_batch / verdict / updated_at；
    * main_rom（小写）作为分组 rom，rom_version 固定 -1（家族口径）；
    * 每行 pkg 唯一（表主键），组内按 pkg 升序；组按 (rom, rom_version) 升序；
    * 空 / 缺失 main_rom 归到 "unknown"。
    """
    grouped = {}
    for row in rows:
        pkg = text(row.get("pkg"))
        if not pkg:
            continue
        rom = text(row.get("main_rom")).strip().lower() or "unknown"
        score = {
            "pkg": pkg,
            "uninstalls": int(row.get("uninstalls") or 0),
            "small_batch": bool(int(row.get("small_batch") or 0)),
            "verdict": text(row.get("verdict")),
            "updated_at": text(row.get("updated_at")),
        }
        grouped.setdefault((rom, -1), []).append(score)
    groups = []
    for (rom, version), scores in grouped.items():
        scores.sort(key=lambda item: item["pkg"])
        groups.append({"rom": rom, "rom_version": version, "scores": scores})
    groups.sort(key=lambda group: (group["rom"], group["rom_version"]))
    return groups


def load_old(archive_dir: Path, table: str) -> list:
    path = archive_dir / f"{table}.json"
    if not path.exists():
        return []
    rows = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(rows, list):
        raise SystemExit(f"旧归档不是数组：{path}")
    return rows


def exported_at() -> str:
    now = datetime.now(timezone.utc)
    return now.strftime("%Y-%m-%dT%H:%M:%S.") + f"{now.microsecond:06d}Z"


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--archive-dir", default=os.environ.get("OUT_DIR", "ops/db-backup"))
    parser.add_argument("--delta-out", default="/tmp/delta.json")
    parser.add_argument("--counts-out", default="/tmp/plan_vote_counts.json")
    args = parser.parse_args()

    archive_dir = Path(args.archive_dir)

    # ---- plans：公开投影（已过滤 content_deletions / 本机修改） + D1 本机方案 ----
    plan_rows = fetch(
        "id, title, note, brand, model, codename, rom, rom_version, rom_build, sdk, "
        "market_name, packages_json, owner, created_at, rebooted_at, is_test, votes, "
        "comments, snapshot_generation",
        "plans_visible",
        "source_id_order",
        200,
    )
    plans = []
    for row in plan_rows:
        plans.append(
            {
                "id": id_value(row.get("id")),
                "title": text(row.get("title")),
                "note": text(row.get("note")),
                "brand": text(row.get("brand")),
                "model": text(row.get("model")),
                "codename": text(row.get("codename")),
                "rom": text(row.get("rom")),
                "rom_version": int(row.get("rom_version") or 0),
                "rom_build": text(row.get("rom_build")),
                "sdk": int(row.get("sdk") or 0),
                "market_name": text(row.get("market_name")),
                "packages": json_value(row.get("packages_json"), list),
                "owner": text(row.get("owner")),
                # plans_snapshot 来自 public.plans_all()（只含 reboot_verified 的行）；
                # 本机 plans 表 CHECK 也恒为 1。旧归档列必须保留，否则客户端快照会滤空。
                "reboot_verified": True,
                "created_at": text(row.get("created_at")),
                "rebooted_at": text(row.get("rebooted_at")),
                "is_test": bool(row.get("is_test")),
            }
        )

    # ---- plan_votes：D1 只有本机增量；历史逐人票沿用上一版归档 ----
    local_vote_rows = fetch("plan_id, voter, created_at", "plan_votes", "rowid", 500)
    local_votes = []
    local_counts = {}
    for row in local_vote_rows:
        plan_id = id_value(row.get("plan_id"))
        local_counts[str(row.get("plan_id"))] = local_counts.get(str(row.get("plan_id")), 0) + 1
        local_votes.append(
            {
                "plan_id": plan_id,
                "voter": text(row.get("voter")),
                "created_at": text(row.get("created_at")),
            }
        )

    current_plan_ids = {str(row.get("id")) for row in plan_rows}
    old_votes = load_old(archive_dir, "plan_votes")
    historical_votes = []
    for row in old_votes:
        created = row.get("created_at")
        if isinstance(created, str) and D1_LOCAL_UTC.match(created):
            continue  # 上一轮 D1 本机票：本轮以 D1 表为准，取消的票会消失
        if str(row.get("plan_id")) not in current_plan_ids:
            continue  # 方案已被删除 / 不可见，历史票一并退出归档
        historical_votes.append(row)
    plan_votes = historical_votes + local_votes
    plan_votes.sort(
        key=lambda row: (
            str(row.get("plan_id") or ""),
            row.get("created_at") or "",
            str(row.get("voter") or ""),
        )
    )

    # 客户端快照用的票数聚合：快照基线 + 本机增量（本机方案在视图里已经只算本机票）。
    plan_vote_counts = {}
    for row in plan_rows:
        pid = str(row.get("id"))
        base = int(row.get("votes") or 0)
        total = base if row.get("snapshot_generation") == "local" else base + local_counts.get(pid, 0)
        plan_vote_counts[pid] = total

    # ---- comments：comments_visible 是公开读口；author_id 从底层两张表回填（旧归档有） ----
    comment_rows = fetch(
        "v.source_id, v.parent_source_id, v.kind, v.target, v.author, "
        "COALESCE(c.author_id, cs.author_id, '') AS author_id, "
        "v.device_model, v.system_name, v.body, v.created_at",
        "comments_visible v "
        "LEFT JOIN comments c ON v.source_system = 'edge' AND c.id = v.source_id "
        "LEFT JOIN community_comments_shadow cs "
        "ON v.source_system = 'supabase' AND cs.source_id = v.source_id",
        "v.source_id_order",
        500,
    )
    comments = []
    for row in comment_rows:
        parent = row.get("parent_source_id")
        comments.append(
            {
                "id": id_value(row.get("source_id")),
                "kind": text(row.get("kind")),
                "target": text(row.get("target")),
                "parent_id": id_value(parent) if parent not in (None, "") else None,
                "author": text(row.get("author")),
                "author_id": text(row.get("author_id")),
                "body": text(row.get("body")),
                "created_at": text(row.get("created_at")),
                "device_model": text(row.get("device_model")),
                "system_name": text(row.get("system_name")),
            }
        )

    # ---- recommendations ----
    rec_rows = fetch(
        "id, name, url, category, summary, license, author, author_id, icon, applied, "
        "created_at, agrees, disagrees",
        "recommendations_visible",
        "source_id_order",
        500,
    )
    recommendations = []
    for row in rec_rows:
        recommendations.append(
            {
                "id": id_value(row.get("id")),
                "name": text(row.get("name")),
                "url": text(row.get("url")),
                "category": text(row.get("category")),
                "summary": text(row.get("summary")),
                "license": text(row.get("license")),
                "author": text(row.get("author")),
                "author_id": text(row.get("author_id")),
                "icon": text(row.get("icon")),
                "applied": bool(row.get("applied")),
                "agree": int(row.get("agrees") or 0),
                "disagree": int(row.get("disagrees") or 0),
                "created_at": text(row.get("created_at")),
            }
        )

    # ---- description_fixes ----
    fix_rows = fetch(
        "id, pkg, body, note, author, author_id, applied, agrees, disagrees, created_at",
        "description_fixes_visible",
        "source_id_order",
        500,
    )
    description_fixes = []
    for row in fix_rows:
        description_fixes.append(
            {
                "id": id_value(row.get("id")),
                "pkg": text(row.get("pkg")),
                "body": text(row.get("body")),
                "note": text(row.get("note")),
                "author": text(row.get("author")),
                "author_id": text(row.get("author_id")),
                "applied": bool(row.get("applied")),
                "agrees": int(row.get("agrees") or 0),
                "disagrees": int(row.get("disagrees") or 0),
                "created_at": text(row.get("created_at")),
            }
        )

    # ---- level_fixes：旧归档没有 impact / system_app / updated_at，不新增列 ----
    level_rows = fetch(
        "id, pkg, removal, notes_json, author, author_id, applied, applied_at, "
        "superseded_at, created_at, agrees, disagrees",
        "level_fixes_visible",
        "source_id_order",
        500,
    )
    level_fixes = []
    for row in level_rows:
        level_fixes.append(
            {
                "id": id_value(row.get("id")),
                "pkg": text(row.get("pkg")),
                "removal": text(row.get("removal")),
                "notes": json_value(row.get("notes_json"), dict),
                "author": text(row.get("author")),
                "author_id": text(row.get("author_id")),
                "applied": bool(row.get("applied")),
                "applied_at": row.get("applied_at"),
                "superseded_at": row.get("superseded_at"),
                "created_at": text(row.get("created_at")),
                "agrees": int(row.get("agrees") or 0),
                "disagrees": int(row.get("disagrees") or 0),
            }
        )

    # ---- airport_entries：排除 has_subscription（旧归档没有；subscribe_url 永不导出） ----
    airport_rows = fetch(
        "id, name, kind, url, summary, author, author_id, created_at, approved, agrees, "
        "disagrees, stars, rating_count, detail_json",
        "airport_entries_visible",
        "source_id_order",
        500,
    )
    airport_entries = []
    for row in airport_rows:
        rating_count = int(row.get("rating_count") or 0)
        airport_entries.append(
            {
                "id": id_value(row.get("id")),
                "name": text(row.get("name")),
                "kind": text(row.get("kind")),
                "url": text(row.get("url")),
                "summary": text(row.get("summary")),
                "author": text(row.get("author")),
                "author_id": text(row.get("author_id")),
                "created_at": text(row.get("created_at")),
                "approved": bool(row.get("approved")),
                "agrees": int(row.get("agrees") or 0),
                "disagrees": int(row.get("disagrees") or 0),
                # 旧归档里没有评分时 stars 是 null；D1 投影把它统一成 0，这里按评分数还原旧形状。
                "stars": row.get("stars") if rating_count else None,
                "rating_count": rating_count,
                "detail": json_value(row.get("detail_json"), dict),
            }
        )

    # ---- crowd_airports：旧归档没有 updated_at，不新增列 ----
    crowd_rows = fetch(
        "id, name, url, share, summary, author, author_id, target, joined, status, "
        "period, total_price, details, group_id, created_at",
        "crowd_airports_visible",
        "source_id_order",
        500,
    )
    crowd_airports = []
    for row in crowd_rows:
        group_id = row.get("group_id")
        crowd_airports.append(
            {
                "id": id_value(row.get("id")),
                "name": text(row.get("name")),
                "url": text(row.get("url")),
                "share": text(row.get("share")),
                "summary": text(row.get("summary")),
                "author": text(row.get("author")),
                "author_id": text(row.get("author_id")),
                "target": int(row.get("target") or 0),
                "joined": int(row.get("joined") or 0),
                "status": text(row.get("status")),
                "period": text(row.get("period")),
                "total_price": row.get("total_price"),
                "details": text(row.get("details")),
                "group_id": id_value(group_id) if group_id not in (None, "") else None,
                "created_at": text(row.get("created_at")),
            }
        )

    # ---- package_scores_snapshot：全局聚合投影 → 旧 site/db/package_scores.json 分组形状 ----
    # 只取公开聚合列；main_rom 用于分组，source_id_order 只参与内部 keyset 分页。
    score_rows = fetch(
        "pkg, uninstalls, small_batch, verdict, updated_at, main_rom",
        "package_scores_snapshot",
        "source_id_order",
        500,
    )
    package_scores = project_package_scores(score_rows)

    tables = {
        "plans": plans,
        "plan_votes": plan_votes,
        "comments": comments,
        "recommendations": recommendations,
        "description_fixes": description_fixes,
        "level_fixes": level_fixes,
        "airport_entries": airport_entries,
        "crowd_airports": crowd_airports,
        "package_scores": package_scores,
    }

    # 与既有 Merge 脚本兼容：changes 给出「这一轮完整替换的分区/主键」。
    # D1 是一次性读取可见状态，所以把旧归档里的键也并进来 —— 这样被删除 / 隐藏的行
    # 会在 Merge 时从归档里消失，而不会永远留在文件里。
    changes = {
        "plans": sorted(
            {str(row.get("id")) for row in load_old(archive_dir, "plans")}
            | {str(row.get("id")) for row in plans}
        ),
        "plan_vote_plan_ids": sorted(
            {str(row.get("plan_id")) for row in old_votes}
            | {str(row.get("plan_id")) for row in plan_votes}
        ),
        "comments": sorted(
            {str(row.get("id")) for row in load_old(archive_dir, "comments")}
            | {str(row.get("id")) for row in comments}
        ),
        "recommendations": sorted(
            {str(row.get("id")) for row in load_old(archive_dir, "recommendations")}
            | {str(row.get("id")) for row in recommendations}
        ),
        "description_fixes": sorted(
            {str(row.get("id")) for row in load_old(archive_dir, "description_fixes")}
            | {str(row.get("id")) for row in description_fixes}
        ),
        "level_fixes": sorted(
            {str(row.get("id")) for row in load_old(archive_dir, "level_fixes")}
            | {str(row.get("id")) for row in level_fixes}
        ),
        "airport_entries": sorted(
            {str(row.get("id")) for row in load_old(archive_dir, "airport_entries")}
            | {str(row.get("id")) for row in airport_entries}
        ),
        "crowd_airports": sorted(
            {str(row.get("id")) for row in load_old(archive_dir, "crowd_airports")}
            | {str(row.get("id")) for row in crowd_airports}
        ),
        # D1 每轮都是完整可见状态：package_scores 整份替换（旧形状的 ROM 分组），
        # 不沿用上一版 Supabase 文件；package_score_keys 保留空数组只是兼容旧 Merge 的读取。
        "package_score_keys": [],
        "package_scores_full": True,
    }

    delta = {
        "snapshot_at": exported_at(),
        "source": "cloudflare-d1",
        "changes": changes,
        "dump": tables,
    }
    Path(args.delta_out).write_text(
        json.dumps(delta, ensure_ascii=False, separators=(",", ":")) + "\n",
        encoding="utf-8",
    )
    Path(args.counts_out).write_text(
        json.dumps(plan_vote_counts, ensure_ascii=False, sort_keys=True) + "\n",
        encoding="utf-8",
    )

    print(
        "D1 可见数据导出完成："
        + " ".join(f"{name}={len(rows)}" for name, rows in tables.items())
        + f"；package_scores 行={len(score_rows)}（按 main_rom 分组，rom_version=-1）"
        + f"；plan_votes 历史基线={len(historical_votes)} 本机增量={len(local_votes)}"
    )


if __name__ == "__main__":
    main()

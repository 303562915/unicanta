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
  * 新公开内容（审计 P1-7）：shared_plans / shared_plan_comments / shared_plan_votes 只导出
    shared_plan_settings.visibility 为 public（缺省 public）的方案及其评论/票，private 行与
    cover_image 永不导出；shared_plan_comments.hidden=1 不导出。
  * community_posts / post_comments / post_boosts / sponsor_entries / package_additions /
    package_votes / level_fix_ballots 只读对应的 *_visible 公开并集视图（已处理删除墓碑、
    编辑覆盖、hidden overlay、本地隐藏行）；输出仍是固定显式列清单。
  * post_comment_boosts 没有单独的并集视图，显式读取权威表，并且只保留同时挂在 posts_visible
    与 post_comments_visible 上的行。
  * post_likes / comment_likes / package_addition_votes / level_fix_votes 没有聚合视图，使用显式
    列并只保留仍挂在公开对象上的行（post_likes.active=1、评论仍在 comments_visible、票的目标仍在
    对应 visible 视图）；只带身份编号 voter/actor，不导出 voter_name、note、baseline_*、origin 等内部列。
  * 任何新表都不 SELECT *；token / device_key / android_id / 邮箱 / 手机号 / token 类字段永不进入
    输出；新表在 delta.changes 里带 `<表名>_full: true`，由 workflow 整份替换并做空表保护。
  * 运行时探测可选表/列：shared_plan_settings 不存在时按旧库默认 public 处理；post_likes.active
    不存在时按可用列导出（旧表取消赞是删行）；其它源表/视图缺失时跳过对应新表；探测失败只跳过新表，
    旧 9 表照常导出，不让内部迁移尚未到位导致整轮备份失败。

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


def project_package_scores_rom(rows: list) -> list:
    """D1 按 (rom, rom_version) 的平铺行 → 旧 package_scores.json 的分组形状。

    行来自 package_scores_rom_snapshot（精确版本组 + rom_version=-1 家族组），字段与旧
    快照一致；只输出旧行字段，组内按 pkg 升序，组按 (rom, rom_version) 升序。
    """
    grouped = {}
    for row in rows:
        pkg = text(row.get("pkg"))
        if not pkg:
            continue
        rom = text(row.get("rom")).strip().lower() or "unknown"
        raw_version = row.get("rom_version")
        version = -1 if raw_version in (None, "") else int(raw_version)
        score = {
            "pkg": pkg,
            "uninstalls": int(row.get("uninstalls") or 0),
            "small_batch": bool(int(row.get("small_batch") or 0)),
            "verdict": text(row.get("verdict")),
            "updated_at": text(row.get("updated_at")),
        }
        grouped.setdefault((rom, version), {})[pkg] = score
    groups = []
    for (rom, version), by_pkg in grouped.items():
        scores = sorted(by_pkg.values(), key=lambda item: item["pkg"])
        groups.append({"rom": rom, "rom_version": version, "scores": scores})
    groups.sort(key=lambda group: (group["rom"], group["rom_version"]))
    return groups


# ---- 新公开内容表（审计 P1-7）的隐私白名单 --------------------------------
# 只允许下面这些显式列进入公开归档。旧 9 表仍走 main() 里各自的投影；新表统一用
# *_visible 视图 / 显式列清单，绝不 SELECT *，也不把身份/设备/凭据/内部覆盖列带出来。
FORBIDDEN_NEW_TABLE_FIELDS = frozenset(
    {
        "token",
        "device_key",
        "device",
        "android_id",
        "email",
        "phone",
        "password",
        "secret",
        "ip",
        "user_agent",
        "voter_name",
        "note",
        "hidden",
        "visibility",
        "cover_image",
        "source",
        "device_model",
        "subscribe_url",
        "has_subscription",
        "baseline_present",
        "baseline_can_remove",
        "baseline_agree",
        "baseline_choice",
        "active",
        "origin",
        "snapshot_generation",
        "source_id_order",
    }
)


def _new_table_spec(name: str, fields: tuple, source_sql: str, order_sql: str, alias: str) -> dict:
    """构造一张新公开表的只读投影 SQL 规格。

    SELECT 列表必须是显式字段；`from_sql` 包成派生表，外层 fetch() 只用
    `__backup_order` 做 keyset 分页，排序列本身不会进入输出行。
    """
    inner = ", ".join(f"{alias}.{field} AS {field}" for field in fields)
    select = ", ".join(fields)
    return {
        "name": name,
        "fields": tuple(fields),
        "select": select,
        "from_sql": (
            f"(SELECT {inner}, {order_sql} AS __backup_order "
            f"FROM {source_sql}) AS __src"
        ),
        "order": "__backup_order",
    }


# 新公开表会引用到的全部对象（表 / 视图）。探测只是为了兼容「内部迁移还没跑完」：
# 缺对象 / 缺可选列时跳过或降级，绝不让旧 9 表的备份整体失败。
_ALL_SOURCE_OBJECTS = (
    "shared_plans",
    "shared_plan_settings",
    "shared_plan_comments",
    "shared_plan_votes",
    "posts_visible",
    "post_comments_visible",
    "post_boosts_visible",
    "post_comment_boosts",
    "post_likes",
    "sponsor_entries_visible",
    "package_additions_visible",
    "package_addition_votes",
    "level_fixes_visible",
    "level_fix_votes",
    "level_fix_ballots_visible",
    "package_votes_visible",
    "comments_visible",
    "comment_likes",
)

# 全量 schema（静态白名单 / 单测默认值）；线上实际能力由 _probe_schema() 现查。
_FULL_SCHEMA_CAPS = {
    "objects": frozenset(_ALL_SOURCE_OBJECTS),
    "columns": {
        "shared_plan_settings": frozenset({"plan_id", "visibility"}),
        "shared_plan_comments": frozenset({"hidden"}),
        "post_likes": frozenset({"active"}),
    },
}


def _build_new_table_specs(caps: dict) -> tuple:
    """按当前 D1 可用对象 / 列构造新公开表的投影规格。"""
    objects = caps["objects"]
    columns = caps["columns"]
    specs = []

    def has(name: str) -> bool:
        return name in objects

    # shared_plan_settings 是 0040 才加的可选表：
    #   * 存在且 plan_id/visibility 齐全 → 按 visibility 过滤 private 行；
    #   * 不存在 → 旧库没有私有可见性概念，按默认 public 处理，只按 shared_plans 本身过滤；
    #   * 存在但缺列 → 无法判断私有行，跳过全部 shared_plan_*（fail-closed，不泄露也不报错）。
    settings_mode = "absent"
    if has("shared_plan_settings"):
        settings_cols = set(columns.get("shared_plan_settings", ()))
        settings_mode = "filter" if {"plan_id", "visibility"} <= settings_cols else "broken"

    if settings_mode in ("filter", "absent") and has("shared_plans"):
        join = (
            " LEFT JOIN shared_plan_settings s ON s.plan_id = p.id"
            if settings_mode == "filter"
            else ""
        )
        where = (
            " WHERE COALESCE(s.visibility, 'public') = 'public'"
            if settings_mode == "filter"
            else ""
        )
        specs.append(
            _new_table_spec(
                "shared_plans",
                (
                    "id", "title", "summary", "apps_json", "author", "author_id", "model",
                    "rom", "created_at", "updated_at",
                ),
                f"shared_plans p{join}{where}",
                "p.id",
                "p",
            )
        )

    if settings_mode in ("filter", "absent") and has("shared_plan_comments") and has("shared_plans"):
        hidden_ok = "hidden" in set(columns.get("shared_plan_comments", ()))
        where_parts = []
        if hidden_ok:
            where_parts.append("c.hidden = 0")
        if settings_mode == "filter":
            where_parts.append("COALESCE(s.visibility, 'public') = 'public'")
        join_settings = (
            " LEFT JOIN shared_plan_settings s ON s.plan_id = c.plan_id"
            if settings_mode == "filter"
            else ""
        )
        join_plans = " JOIN shared_plans p ON p.id = c.plan_id"
        where = (" WHERE " + " AND ".join(where_parts)) if where_parts else ""
        specs.append(
            _new_table_spec(
                "shared_plan_comments",
                ("id", "plan_id", "author_id", "author", "body", "model", "created_at"),
                f"shared_plan_comments c{join_plans}{join_settings}{where}",
                "c.id",
                "c",
            )
        )

    if settings_mode in ("filter", "absent") and has("shared_plan_votes") and has("shared_plans"):
        join_settings = (
            " LEFT JOIN shared_plan_settings s ON s.plan_id = v.plan_id"
            if settings_mode == "filter"
            else ""
        )
        join_plans = " JOIN shared_plans p ON p.id = v.plan_id"
        where = (
            " WHERE COALESCE(s.visibility, 'public') = 'public'"
            if settings_mode == "filter"
            else ""
        )
        specs.append(
            _new_table_spec(
                "shared_plan_votes",
                ("plan_id", "voter", "created_at"),
                f"shared_plan_votes v{join_plans}{join_settings}{where}",
                "v.rowid",
                "v",
            )
        )

    # 帖子 / 回帖 / 顶帖 / 赞助墙 / 包新增：全部走公开并集视图，已处理 content_deletions、
    # content_edits、hidden overlay 与本机隐藏状态；只取公开 API 本来就会返回的列。
    # 视图或源表缺失时直接跳过该表，保留仓库里的旧归档。
    if has("posts_visible"):
        specs.append(
            _new_table_spec(
                "community_posts",
                (
                    "id", "title", "body", "author", "author_id", "pinned", "locked",
                    "category", "tags_json", "created_at", "updated_at", "comments", "likes",
                ),
                "posts_visible p",
                "p.id",
                "p",
            )
        )
    if has("post_comments_visible"):
        specs.append(
            _new_table_spec(
                "post_comments",
                ("id", "post_id", "body", "author", "author_id", "reply_to_id", "reply_to_author", "created_at"),
                "post_comments_visible c",
                "c.id",
                "c",
            )
        )
    if has("post_boosts_visible"):
        specs.append(
            _new_table_spec(
                "post_boosts",
                ("id", "post_id", "body", "author", "author_id", "created_at"),
                "post_boosts_visible b",
                "b.id",
                "b",
            )
        )
    # 楼层 Boost 是独立权威表，没有 post_*_visible 并集视图。帖子和目标楼层任一被墓碑隐藏
    # 或覆盖隐藏时都不进公开归档，口径与 /api/v1/post-comment-boosts 的读取一致。
    if (
        has("post_comment_boosts")
        and has("posts_visible")
        and has("post_comments_visible")
    ):
        specs.append(
            _new_table_spec(
                "post_comment_boosts",
                (
                    "id", "post_id", "comment_id", "body", "author", "author_id",
                    "created_at",
                ),
                "post_comment_boosts b WHERE EXISTS ("
                "SELECT 1 FROM posts_visible p WHERE p.id = b.post_id"
                ") AND EXISTS ("
                "SELECT 1 FROM post_comments_visible c "
                "WHERE c.id = b.comment_id AND c.post_id = b.post_id"
                ")",
                "b.id",
                "b",
            )
        )
    # 帖子赞：active 列是 0049 才加的。有它时只导 active=1；没有它时旧表本来就没有
    # 「取消后保留行」的语义（取消是删行），按可用列导出全部现存行。actor 与旧 plan_votes.voter
    # 同口径，是身份编号而非 token/设备标识；baseline_present / origin 等内部列不导出。
    if has("post_likes") and has("posts_visible"):
        active_ok = "active" in set(columns.get("post_likes", ()))
        active_where = " WHERE l.active = 1" if active_ok else ""
        specs.append(
            _new_table_spec(
                "post_likes",
                ("post_id", "actor", "created_at"),
                f"post_likes l JOIN posts_visible p ON p.id = l.post_id{active_where}",
                "l.rowid",
                "l",
            )
        )
    if has("sponsor_entries_visible"):
        specs.append(
            _new_table_spec(
                "sponsor_entries",
                ("id", "owner", "name", "amount_yuan", "amount_exact", "token_count", "kind", "anonymous", "created_at"),
                "sponsor_entries_visible s",
                "s.id",
                "s",
            )
        )
    if has("package_additions_visible"):
        specs.append(
            _new_table_spec(
                "package_additions",
                (
                    "id", "pkg", "name", "removal", "notes", "author", "author_id", "applied",
                    "published", "applied_at", "published_at", "agrees", "disagrees", "created_at", "updated_at",
                ),
                "package_additions_visible a",
                "a.id",
                "a",
            )
        )
    # 票表只导出当前公开对象上的行（目标已被删除 / 被覆盖隐藏时票不跟着归档）；
    # 逐人列只有身份编号 voter，不含 voter_name / note / baseline_* 等内部列。
    if has("package_addition_votes") and has("package_additions_visible"):
        specs.append(
            _new_table_spec(
                "package_addition_votes",
                ("addition_id", "voter", "agree", "created_at"),
                "package_addition_votes v WHERE EXISTS ("
                "SELECT 1 FROM package_additions_visible a WHERE a.id = v.addition_id)",
                "v.rowid",
                "v",
            )
        )
    if has("level_fix_votes") and has("level_fixes_visible"):
        specs.append(
            _new_table_spec(
                "level_fix_votes",
                ("fix_id", "voter", "agree", "created_at"),
                "level_fix_votes v WHERE EXISTS ("
                "SELECT 1 FROM level_fixes_visible f WHERE f.id = v.fix_id)",
                "v.rowid",
                "v",
            )
        )
    # 聚合视图：只导出票数，不包含 voter / voter_name / note。
    if has("level_fix_ballots_visible"):
        specs.append(
            _new_table_spec(
                "level_fix_ballots",
                ("pkg", "dimension", "choice", "votes"),
                "level_fix_ballots_visible b",
                "b.pkg || char(31) || b.dimension || char(31) || b.choice",
                "b",
            )
        )
    if has("package_votes_visible"):
        specs.append(
            _new_table_spec(
                "package_votes",
                ("pkg", "yes_votes", "no_votes", "unknown_votes", "total_votes"),
                "package_votes_visible v",
                "v.pkg",
                "v",
            )
        )
    # 评论赞：只保留仍出现在 comments_visible 里的评论上的行（已删 / 被 overlay 隐藏的评论不导出）。
    if has("comment_likes") and has("comments_visible"):
        specs.append(
            _new_table_spec(
                "comment_likes",
                ("comment_id", "voter", "created_at"),
                "comment_likes l WHERE EXISTS ("
                "SELECT 1 FROM comments_visible c WHERE c.source_id = l.comment_id)",
                "l.rowid",
                "l",
            )
        )

    return tuple(specs)


NEW_PUBLIC_TABLE_SPECS = _build_new_table_specs(_FULL_SCHEMA_CAPS)
NEW_PUBLIC_TABLE_NAMES = tuple(spec["name"] for spec in NEW_PUBLIC_TABLE_SPECS)


def _probe_schema():
    """查 D1 当前有哪些对象、以及三张关键表的实际列。

    只用只读 SELECT：sqlite_master + pragma_table_info。探测失败返回 None，调用方
    跳过全部新表（旧 9 表照常导出），不因内部迁移未到位让整轮备份失败。
    """
    names = sorted(set(_ALL_SOURCE_OBJECTS))
    placeholders = ",".join("?" for _ in names)
    try:
        rows = d1_query(
            "SELECT name FROM sqlite_master WHERE type IN ('table', 'view') "
            f"AND name IN ({placeholders})",
            names,
        )
    except (SystemExit, Exception):
        return None
    objects = {text(row.get("name")) for row in rows}
    columns = {}
    for table in ("shared_plan_settings", "shared_plan_comments", "post_likes"):
        if table not in objects:
            continue
        if not re.fullmatch(r"[a-z_]+", table):
            return None
        try:
            col_rows = d1_query(
                f"SELECT name FROM pragma_table_info('{table}')",
                [],
            )
        except (SystemExit, Exception):
            return None
        columns[table] = {text(row.get("name")) for row in col_rows}
    return {"objects": frozenset(objects), "columns": columns}


def project_new_table(name: str, rows: list) -> list:
    """把新公开表的 D1 行投影成固定字段白名单（多余敏感列一律丢弃）。"""
    out = []
    for row in rows:
        if name == "shared_plans":
            out.append(
                {
                    "id": id_value(row.get("id")),
                    "title": text(row.get("title")),
                    "summary": text(row.get("summary")),
                    "apps_json": text(row.get("apps_json")),
                    "author": text(row.get("author")),
                    "author_id": text(row.get("author_id")),
                    "model": text(row.get("model")),
                    "rom": text(row.get("rom")),
                    "created_at": text(row.get("created_at")),
                    "updated_at": text(row.get("updated_at")),
                }
            )
        elif name == "shared_plan_comments":
            out.append(
                {
                    "id": id_value(row.get("id")),
                    "plan_id": id_value(row.get("plan_id")),
                    "author_id": text(row.get("author_id")),
                    "author": text(row.get("author")),
                    "body": text(row.get("body")),
                    "model": text(row.get("model")),
                    "created_at": text(row.get("created_at")),
                }
            )
        elif name == "shared_plan_votes":
            out.append(
                {
                    "plan_id": id_value(row.get("plan_id")),
                    "voter": text(row.get("voter")),
                    "created_at": text(row.get("created_at")),
                }
            )
        elif name == "community_posts":
            out.append(
                {
                    "id": id_value(row.get("id")),
                    "title": text(row.get("title")),
                    "body": text(row.get("body")),
                    "author": text(row.get("author")),
                    "author_id": text(row.get("author_id")),
                    "pinned": bool(row.get("pinned")),
                    "locked": bool(row.get("locked")),
                    "category": text(row.get("category")),
                    "tags_json": text(row.get("tags_json")),
                    "created_at": text(row.get("created_at")),
                    "updated_at": text(row.get("updated_at")),
                    "comments": int(row.get("comments") or 0),
                    "likes": int(row.get("likes") or 0),
                }
            )
        elif name == "post_comments":
            parent = row.get("reply_to_id")
            out.append(
                {
                    "id": id_value(row.get("id")),
                    "post_id": id_value(row.get("post_id")),
                    "body": text(row.get("body")),
                    "author": text(row.get("author")),
                    "author_id": text(row.get("author_id")),
                    "reply_to_id": id_value(parent) if parent not in (None, "") else None,
                    "reply_to_author": text(row.get("reply_to_author")),
                    "created_at": text(row.get("created_at")),
                }
            )
        elif name == "post_boosts":
            out.append(
                {
                    "id": id_value(row.get("id")),
                    "post_id": id_value(row.get("post_id")),
                    "body": text(row.get("body")),
                    "author": text(row.get("author")),
                    "author_id": text(row.get("author_id")),
                    "created_at": text(row.get("created_at")),
                }
            )
        elif name == "post_comment_boosts":
            out.append(
                {
                    "id": id_value(row.get("id")),
                    "post_id": id_value(row.get("post_id")),
                    "comment_id": id_value(row.get("comment_id")),
                    "body": text(row.get("body")),
                    "author": text(row.get("author")),
                    "author_id": text(row.get("author_id")),
                    "created_at": text(row.get("created_at")),
                }
            )
        elif name == "post_likes":
            out.append(
                {
                    "post_id": id_value(row.get("post_id")),
                    "actor": text(row.get("actor")),
                    "created_at": text(row.get("created_at")),
                }
            )
        elif name == "sponsor_entries":
            out.append(
                {
                    "id": id_value(row.get("id")),
                    "owner": text(row.get("owner")),
                    "name": text(row.get("name")),
                    "amount_yuan": int(row.get("amount_yuan") or 0),
                    "amount_exact": float(row.get("amount_exact") or 0),
                    "token_count": int(row.get("token_count") or 0),
                    "kind": text(row.get("kind")),
                    "anonymous": bool(row.get("anonymous")),
                    "created_at": text(row.get("created_at")),
                }
            )
        elif name == "package_additions":
            out.append(
                {
                    "id": id_value(row.get("id")),
                    "pkg": text(row.get("pkg")),
                    "name": text(row.get("name")),
                    "removal": text(row.get("removal")),
                    "notes": text(row.get("notes")),
                    "author": text(row.get("author")),
                    "author_id": text(row.get("author_id")),
                    "applied": bool(row.get("applied")),
                    "published": bool(row.get("published")),
                    "applied_at": row.get("applied_at"),
                    "published_at": row.get("published_at"),
                    "agrees": int(row.get("agrees") or 0),
                    "disagrees": int(row.get("disagrees") or 0),
                    "created_at": text(row.get("created_at")),
                    "updated_at": text(row.get("updated_at")),
                }
            )
        elif name == "package_addition_votes":
            out.append(
                {
                    "addition_id": id_value(row.get("addition_id")),
                    "voter": text(row.get("voter")),
                    "agree": bool(row.get("agree")),
                    "created_at": text(row.get("created_at")),
                }
            )
        elif name == "level_fix_votes":
            out.append(
                {
                    "fix_id": id_value(row.get("fix_id")),
                    "voter": text(row.get("voter")),
                    "agree": bool(row.get("agree")),
                    "created_at": text(row.get("created_at")),
                }
            )
        elif name == "level_fix_ballots":
            out.append(
                {
                    "pkg": text(row.get("pkg")),
                    "dimension": text(row.get("dimension")),
                    "choice": text(row.get("choice")),
                    "votes": int(row.get("votes") or 0),
                }
            )
        elif name == "package_votes":
            out.append(
                {
                    "pkg": text(row.get("pkg")),
                    "yes_votes": int(row.get("yes_votes") or 0),
                    "no_votes": int(row.get("no_votes") or 0),
                    "unknown_votes": int(row.get("unknown_votes") or 0),
                    "total_votes": int(row.get("total_votes") or 0),
                }
            )
        elif name == "comment_likes":
            out.append(
                {
                    "comment_id": id_value(row.get("comment_id")),
                    "voter": text(row.get("voter")),
                    "created_at": text(row.get("created_at")),
                }
            )
        else:
            raise SystemExit(f"未知的新公开表：{name}")
    return out


def export_new_public_tables() -> dict:
    """只读导出当前 schema 可用的新公开表；缺可选表/列时降级或跳过，不拖垮旧 9 表。"""
    caps = _probe_schema()
    if caps is None:
        print("D1 schema 探测失败，本轮跳过新公开表；旧 9 表照常导出", file=sys.stderr)
        return {}
    tables = {}
    for spec in _build_new_table_specs(caps):
        rows = fetch(spec["select"], spec["from_sql"], spec["order"], 500)
        tables[spec["name"]] = project_new_table(spec["name"], rows)
    return tables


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

    # ---- package_scores：优先按 (rom, rom_version) 的精确投影 → 旧分组形状 ----
    # 0067 的 package_scores_rom_snapshot 已经包含精确版本组和家族 -1 组，直接组装即可；
    # 未迁移/尚未刷新时退回旧的全局 package_scores_snapshot（按 main_rom 归入 -1 组），
    # 保证备份不会因为新表暂时为空而丢掉分数快照。
    def _table_exists(name: str) -> bool:
        try:
            probe = d1_query(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
                [name],
            )
        except (SystemExit, Exception):
            return False
        return any(text(row.get("name")) == name for row in probe)

    rom_score_rows = []
    if _table_exists("package_scores_rom_snapshot"):
        rom_score_rows = fetch(
            "rom, rom_version, pkg, uninstalls, small_batch, verdict, updated_at",
            "package_scores_rom_snapshot",
            "source_id_order",
            500,
        )
    score_rows = []
    if rom_score_rows:
        package_scores = project_package_scores_rom(rom_score_rows)
    else:
        # fallback：旧全局投影（main_rom 分组、rom_version=-1）
        score_rows = fetch(
            "pkg, uninstalls, small_batch, verdict, updated_at, main_rom",
            "package_scores_snapshot",
            "source_id_order",
            500,
        )
        package_scores = project_package_scores(score_rows)

    # ---- 新的 D1 权威公开内容（审计 P1-7）：显式白名单投影 ----
    new_public_tables = export_new_public_tables()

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
    tables.update(new_public_tables)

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
    # 新公开内容表同样是「一轮完整可见状态」，每张表整份替换；workflow 合并时做空表保护。
    # 只给本轮实际导出的表打标记：schema 缺对象时被跳过的表保持仓库旧归档不动。
    # 旧 9 表与 Supabase 对照路径的 changes 键保持不变，互不影响。
    for _name in new_public_tables:
        changes[f"{_name}_full"] = True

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
        + f"；package_scores 行={len(rom_score_rows) or len(score_rows)}"
        + ("（按 (rom, rom_version) 分组）" if rom_score_rows else "（按 main_rom 分组，rom_version=-1）")
        + f"；plan_votes 历史基线={len(historical_votes)} 本机增量={len(local_votes)}"
    )


if __name__ == "__main__":
    main()

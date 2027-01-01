#!/usr/bin/env python3
"""db-backup.yml 合并新公开内容表：整份替换 + 空表保护。

只对 delta.changes 里带 `<表名>_full: true` 的表生效。D1 默认路径每轮都是完整可见状态，
所以新表整份替换旧文件；Supabase 旧对照路径没有这些标记，原有归档文件保持不动。
传入空数组而磁盘上已有非空归档时拒绝覆盖（与 package_scores_full 的保护一致）。
"""

from __future__ import annotations

import json
from pathlib import Path

NEW_PUBLIC_TABLES = (
    "shared_plans",
    "shared_plan_comments",
    "shared_plan_votes",
    "community_posts",
    "post_comments",
    "post_boosts",
    "post_comment_boosts",
    "post_likes",
    "sponsor_entries",
    "package_additions",
    "package_addition_votes",
    "level_fix_votes",
    "level_fix_ballots",
    "package_votes",
    "comment_likes",
)

# 固定排序，保证同一份内容写出的 JSON 字节稳定、diff 可读。
TABLE_SORT_KEYS = {
    "shared_plans": ("id",),
    "shared_plan_comments": ("id",),
    "shared_plan_votes": ("plan_id", "voter"),
    "community_posts": ("id",),
    "post_comments": ("id",),
    "post_boosts": ("id",),
    "post_comment_boosts": ("id",),
    "post_likes": ("post_id", "actor"),
    "sponsor_entries": ("id",),
    "package_additions": ("id",),
    "package_addition_votes": ("addition_id", "voter"),
    "level_fix_votes": ("fix_id", "voter"),
    "level_fix_ballots": ("pkg", "dimension", "choice"),
    "package_votes": ("pkg",),
    "comment_likes": ("comment_id", "voter"),
}


def _load_rows(path: Path) -> list:
    if not path.exists():
        return []
    rows = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(rows, list):
        raise ValueError(f"快照格式不是数组：{path}")
    return rows


def _write_rows(path: Path, rows: list) -> None:
    with path.open("w", encoding="utf-8") as f:
        json.dump(rows, f, ensure_ascii=False, indent=1, sort_keys=True)
        f.write("\n")


def _sort_key(table: str):
    keys = TABLE_SORT_KEYS[table]

    def key(row):
        if not isinstance(row, dict):
            raise ValueError(f"{table}: 快照行不是对象")
        return tuple("" if row.get(k) is None else str(row.get(k)) for k in keys)

    return key


def merge_new_public_tables(
    out_dir,
    incoming: dict,
    changes: dict,
    tables=NEW_PUBLIC_TABLES,
) -> dict:
    """把 incoming 中带 `<table>_full` 的新表整份写进 out_dir。

    返回本轮实际替换的表 -> 行数；未带标记的表（Supabase 旧路径 / 未导出的表）完全不动。
    """
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    incoming = incoming or {}
    changes = changes or {}
    merged = {}
    for table in tables:
        if not changes.get(f"{table}_full"):
            continue
        if table not in incoming or not isinstance(incoming[table], list):
            raise ValueError(f"{table}: 声明整表替换但 delta.dump 缺少数组")
        new_rows = incoming[table]
        path = out / f"{table}.json"
        old_rows = _load_rows(path)
        if not new_rows and old_rows:
            raise ValueError(f"{table}: 传入空表，拒绝清空已有的 {path}")
        rows = sorted(new_rows, key=_sort_key(table)) if new_rows else []
        _write_rows(path, rows)
        merged[table] = len(rows)
    return merged

#!/usr/bin/env python3
"""d1-backup-export.py 的本地纯函数校验（不需要 D1 token / 不访问网络）。

运行：python3 .github/scripts/test_d1_backup_export.py
"""

from __future__ import annotations

import importlib.util
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parents[2]
MODULE_PATH = Path(__file__).with_name("d1-backup-export.py")
_spec = importlib.util.spec_from_file_location("d1_backup_export", MODULE_PATH)
exporter = importlib.util.module_from_spec(_spec)
assert _spec and _spec.loader
_spec.loader.exec_module(exporter)

sys.path.insert(0, str(Path(__file__).resolve().parent))
import db_backup_merge  # noqa: E402


class PackageScoresProjectionTest(unittest.TestCase):
    def test_projects_to_legacy_grouped_shape(self) -> None:
        rows = [
            {
                "pkg": "zeta.app",
                "uninstalls": 3,
                "small_batch": 1,
                "verdict": "SAFE",
                "updated_at": "t1",
                "main_rom": "HyperOS",
                "source_id_order": "0001",
                "snapshot_generation": "g",
            },
            {
                "pkg": "alpha.app",
                "uninstalls": 0,
                "small_batch": 0,
                "verdict": "INSUFFICIENT",
                "updated_at": "t2",
                "main_rom": "hyperos",
            },
            {
                "pkg": "beta.app",
                "uninstalls": 7,
                "small_batch": 1,
                "verdict": "BOOTLOOP",
                "updated_at": "t3",
                "main_rom": "ColorOS",
            },
            {
                "pkg": "gamma.app",
                "uninstalls": 2,
                "small_batch": 0,
                "verdict": "BREAKS",
                "updated_at": "t4",
                "main_rom": None,
            },
            {
                "pkg": "norom.app",
                "uninstalls": 1,
                "small_batch": 0,
                "verdict": "UNKNOWN",
                "updated_at": "t5",
                "main_rom": "   ",
            },
        ]
        self.assertEqual(
            exporter.project_package_scores(rows),
            [
                {
                    "rom": "coloros",
                    "rom_version": -1,
                    "scores": [
                        {
                            "pkg": "beta.app",
                            "uninstalls": 7,
                            "small_batch": True,
                            "verdict": "BOOTLOOP",
                            "updated_at": "t3",
                        }
                    ],
                },
                {
                    "rom": "hyperos",
                    "rom_version": -1,
                    "scores": [
                        {
                            "pkg": "alpha.app",
                            "uninstalls": 0,
                            "small_batch": False,
                            "verdict": "INSUFFICIENT",
                            "updated_at": "t2",
                        },
                        {
                            "pkg": "zeta.app",
                            "uninstalls": 3,
                            "small_batch": True,
                            "verdict": "SAFE",
                            "updated_at": "t1",
                        },
                    ],
                },
                {
                    "rom": "unknown",
                    "rom_version": -1,
                    "scores": [
                        {
                            "pkg": "gamma.app",
                            "uninstalls": 2,
                            "small_batch": False,
                            "verdict": "BREAKS",
                            "updated_at": "t4",
                        },
                        {
                            "pkg": "norom.app",
                            "uninstalls": 1,
                            "small_batch": False,
                            "verdict": "UNKNOWN",
                            "updated_at": "t5",
                        },
                    ],
                },
            ],
        )
        out = exporter.project_package_scores(rows)
        for group in out:
            self.assertEqual(set(group), {"rom", "rom_version", "scores"})
            self.assertEqual(group["rom_version"], -1)
            for score in group["scores"]:
                self.assertEqual(
                    set(score),
                    {"pkg", "uninstalls", "small_batch", "verdict", "updated_at"},
                )
                self.assertIsInstance(score["small_batch"], bool)
        text = json.dumps(out, ensure_ascii=False)
        for forbidden in ("main_rom", "source_id_order", "snapshot_generation"):
            self.assertNotIn(forbidden, text)

    def test_main_exports_scores_with_full_replace_marker(self) -> None:
        score_rows = [
            {
                "pkg": "a.b",
                "uninstalls": 1,
                "small_batch": 1,
                "verdict": "SAFE",
                "updated_at": "2026-01-01T00:00:00.000000Z",
                "main_rom": "coloros",
                "source_id_order": "0001",
                "snapshot_generation": "g",
            }
        ]

        def fake_query(sql: str, params: list) -> list:
            if "sqlite_master" in sql:
                return [{"name": name} for name in exporter._ALL_SOURCE_OBJECTS]
            if "pragma_table_info('shared_plan_settings')" in sql:
                return [{"name": "plan_id"}, {"name": "visibility"}]
            if "pragma_table_info('shared_plan_comments')" in sql:
                return [{"name": "hidden"}]
            if "pragma_table_info('post_likes')" in sql:
                return [{"name": "active"}]
            return score_rows if "FROM package_scores_snapshot" in sql else []

        with tempfile.TemporaryDirectory() as td:
            td_path = Path(td)
            delta_out = td_path / "delta.json"
            with mock.patch.object(exporter, "d1_query", side_effect=fake_query), mock.patch.object(
                sys,
                "argv",
                [
                    "d1-backup-export.py",
                    "--archive-dir",
                    str(td_path / "archive"),
                    "--delta-out",
                    str(delta_out),
                    "--counts-out",
                    str(td_path / "counts.json"),
                ],
            ):
                exporter.main()
            delta = json.loads(delta_out.read_text(encoding="utf-8"))
        self.assertTrue(delta["changes"]["package_scores_full"])
        self.assertEqual(delta["changes"]["package_score_keys"], [])
        for table in exporter.NEW_PUBLIC_TABLE_NAMES:
            self.assertTrue(delta["changes"][f"{table}_full"])
            self.assertEqual(delta["dump"][table], [])
        self.assertEqual(
            delta["dump"]["package_scores"],
            [
                {
                    "rom": "coloros",
                    "rom_version": -1,
                    "scores": [
                        {
                            "pkg": "a.b",
                            "uninstalls": 1,
                            "small_batch": True,
                            "verdict": "SAFE",
                            "updated_at": "2026-01-01T00:00:00.000000Z",
                        }
                    ],
                }
            ],
        )

    def test_projects_rom_projection_to_legacy_grouped_shape(self) -> None:
        rows = [
            {"rom": "HyperOS", "rom_version": 4, "pkg": "b.app", "uninstalls": 6,
             "small_batch": 1, "verdict": "SAFE", "updated_at": "t2"},
            {"rom": "hyperos", "rom_version": -1, "pkg": "a.app", "uninstalls": 10,
             "small_batch": 0, "verdict": "UNCLEAR", "updated_at": "t1"},
            {"rom": "coloros", "rom_version": 17, "pkg": "c.app", "uninstalls": 5,
             "small_batch": 1, "verdict": "BOOTLOOP", "updated_at": "t3"},
        ]
        out = exporter.project_package_scores_rom(rows)
        self.assertEqual(
            out,
            [
                {"rom": "coloros", "rom_version": 17, "scores": [
                    {"pkg": "c.app", "uninstalls": 5, "small_batch": True,
                     "verdict": "BOOTLOOP", "updated_at": "t3"},
                ]},
                {"rom": "hyperos", "rom_version": -1, "scores": [
                    {"pkg": "a.app", "uninstalls": 10, "small_batch": False,
                     "verdict": "UNCLEAR", "updated_at": "t1"},
                ]},
                {"rom": "hyperos", "rom_version": 4, "scores": [
                    {"pkg": "b.app", "uninstalls": 6, "small_batch": True,
                     "verdict": "SAFE", "updated_at": "t2"},
                ]},
            ],
        )
        self.assertEqual(exporter.project_package_scores_rom([]), [])

    def test_main_prefers_rom_projection_when_available(self) -> None:
        rom_rows = [
            {"rom": "hyperos", "rom_version": 4, "pkg": "a.b", "uninstalls": 6,
             "small_batch": 1, "verdict": "SAFE", "updated_at": "2026-01-01T00:00:00.000000Z",
             "source_id_order": "0001"},
            {"rom": "hyperos", "rom_version": -1, "pkg": "a.b", "uninstalls": 10,
             "small_batch": 0, "verdict": "UNCLEAR", "updated_at": "2026-01-02T00:00:00.000000Z",
             "source_id_order": "0002"},
        ]

        def fake_query(sql: str, params: list) -> list:
            if "sqlite_master" in sql and params == ["package_scores_rom_snapshot"]:
                return [{"name": "package_scores_rom_snapshot"}]
            if "sqlite_master" in sql:
                return [{"name": name} for name in exporter._ALL_SOURCE_OBJECTS]
            if "pragma_table_info('shared_plan_settings')" in sql:
                return [{"name": "plan_id"}, {"name": "visibility"}]
            if "pragma_table_info('shared_plan_comments')" in sql:
                return [{"name": "hidden"}]
            if "pragma_table_info('post_likes')" in sql:
                return [{"name": "active"}]
            if "FROM package_scores_rom_snapshot" in sql:
                return rom_rows
            if "FROM package_scores_snapshot" in sql:
                raise AssertionError("should not read the global fallback when ROM rows exist")
            return []

        with tempfile.TemporaryDirectory() as td:
            td_path = Path(td)
            delta_out = td_path / "delta.json"
            with mock.patch.object(exporter, "d1_query", side_effect=fake_query), mock.patch.object(
                sys,
                "argv",
                [
                    "d1-backup-export.py",
                    "--archive-dir",
                    str(td_path / "archive"),
                    "--delta-out",
                    str(delta_out),
                    "--counts-out",
                    str(td_path / "counts.json"),
                ],
            ):
                exporter.main()
            delta = json.loads(delta_out.read_text(encoding="utf-8"))
        groups = delta["dump"]["package_scores"]
        self.assertEqual(
            [(group["rom"], group["rom_version"]) for group in groups],
            [("hyperos", -1), ("hyperos", 4)],
        )
        self.assertEqual(groups[0]["scores"][0]["uninstalls"], 10)
        self.assertEqual(groups[1]["scores"][0]["uninstalls"], 6)

    def test_empty_input(self) -> None:
        self.assertEqual(exporter.project_package_scores([]), [])

    def test_matches_legacy_site_file_shape(self) -> None:
        legacy = json.loads((ROOT / "site/db/package_scores.json").read_text(encoding="utf-8"))
        self.assertTrue(legacy)
        legacy_group_keys = {frozenset(group) for group in legacy}
        legacy_row_keys = {frozenset(row) for group in legacy for row in group["scores"]}
        out = exporter.project_package_scores(
            [
                {
                    "pkg": "a.b",
                    "uninstalls": 1,
                    "small_batch": 1,
                    "verdict": "SAFE",
                    "updated_at": "2026-01-01T00:00:00.000000Z",
                    "main_rom": "coloros",
                }
            ]
        )
        self.assertEqual({frozenset(group) for group in out}, legacy_group_keys)
        self.assertEqual(
            {frozenset(row) for group in out for row in group["scores"]},
            legacy_row_keys,
        )


class NewPublicTablesProjectionTest(unittest.TestCase):
    SENSITIVE = {
        "token": "SECRET_TOKEN",
        "device_key": "SECRET_DEVICE_KEY",
        "device": "SECRET_DEVICE",
        "android_id": "SECRET_ANDROID_ID",
        "email": "secret@example.com",
        "phone": "13800000000",
        "password": "SECRET_PASSWORD",
        "secret": "SECRET_VALUE",
        "voter_name": "SECRET_VOTER_NAME",
        "note": "SECRET_NOTE",
        "hidden": 1,
        "visibility": "private",
        "cover_image": "SECRET_COVER_IMAGE",
        "source": "SECRET_SOURCE",
        "device_model": "SECRET_DEVICE_MODEL",
        "subscribe_url": "SECRET_SUBSCRIBE_URL",
        "has_subscription": 1,
        "baseline_present": 1,
        "baseline_can_remove": 1,
        "baseline_agree": 1,
        "baseline_choice": "SECRET_BASELINE",
        "active": 0,
        "origin": "supabase",
        "snapshot_generation": "SECRET_GENERATION",
        "source_id_order": "SECRET_ORDER",
    }
    NUMERIC_FIELDS = {
        "comments", "likes", "amount_yuan", "token_count", "agrees", "disagrees",
        "votes", "yes_votes", "no_votes", "unknown_votes", "total_votes",
        "pinned", "locked", "anonymous", "applied", "published", "agree",
    }
    ID_FIELDS = {
        "id", "plan_id", "post_id", "reply_to_id", "addition_id", "fix_id", "comment_id",
    }

    def _row(self, fields) -> dict:
        row = {}
        for field in fields:
            if field in self.ID_FIELDS:
                row[field] = "1234567890123456"
            elif field == "amount_exact":
                row[field] = 1.5
            elif field in self.NUMERIC_FIELDS:
                row[field] = 3
            else:
                row[field] = f"{field}-value"
        row.update(self.SENSITIVE)
        return row

    def test_specs_are_explicit_whitelist_and_never_select_star(self) -> None:
        self.assertEqual(
            exporter.NEW_PUBLIC_TABLE_NAMES,
            (
                "shared_plans", "shared_plan_comments", "shared_plan_votes",
                "community_posts", "post_comments", "post_boosts", "post_comment_boosts",
                "post_likes",
                "sponsor_entries", "package_additions", "package_addition_votes",
                "level_fix_votes", "level_fix_ballots", "package_votes", "comment_likes",
            ),
        )
        for spec in exporter.NEW_PUBLIC_TABLE_SPECS:
            selected = tuple(col.strip() for col in spec["select"].split(","))
            self.assertEqual(selected, spec["fields"], spec["name"])
            self.assertTrue(
                set(selected).isdisjoint(exporter.FORBIDDEN_NEW_TABLE_FIELDS),
                (spec["name"], set(selected) & exporter.FORBIDDEN_NEW_TABLE_FIELDS),
            )
            self.assertNotIn("SELECT *", spec["from_sql"].upper())
            self.assertNotIn("*", spec["select"])

    def test_shared_plan_private_and_hidden_filters(self) -> None:
        specs = {spec["name"]: spec for spec in exporter.NEW_PUBLIC_TABLE_SPECS}
        for name in ("shared_plans", "shared_plan_comments", "shared_plan_votes"):
            sql = specs[name]["from_sql"]
            self.assertIn("LEFT JOIN shared_plan_settings s", sql)
            self.assertIn("COALESCE(s.visibility, 'public') = 'public'", sql)
        self.assertIn("c.hidden = 0", specs["shared_plan_comments"]["from_sql"])
        self.assertNotIn("cover_image", " ".join(specs["shared_plans"]["fields"]))

    def test_deleted_and_overridden_rows_come_from_visible_views(self) -> None:
        specs = {spec["name"]: spec for spec in exporter.NEW_PUBLIC_TABLE_SPECS}
        for name, view in (
            ("community_posts", "posts_visible"),
            ("post_comments", "post_comments_visible"),
            ("post_boosts", "post_boosts_visible"),
            ("sponsor_entries", "sponsor_entries_visible"),
            ("package_additions", "package_additions_visible"),
            ("package_votes", "package_votes_visible"),
            ("level_fix_ballots", "level_fix_ballots_visible"),
        ):
            self.assertIn(f"FROM {view} ", specs[name]["from_sql"] + " ")
        self.assertIn("WHERE l.active = 1", specs["post_likes"]["from_sql"])
        self.assertIn("JOIN posts_visible", specs["post_likes"]["from_sql"])
        self.assertIn("comments_visible", specs["comment_likes"]["from_sql"])
        self.assertIn("package_additions_visible", specs["package_addition_votes"]["from_sql"])
        self.assertIn("level_fixes_visible", specs["level_fix_votes"]["from_sql"])
        floor_boosts_sql = specs["post_comment_boosts"]["from_sql"]
        self.assertIn("FROM post_comment_boosts b", floor_boosts_sql)
        self.assertIn("posts_visible p WHERE p.id = b.post_id", floor_boosts_sql)
        self.assertIn(
            "post_comments_visible c WHERE c.id = b.comment_id AND c.post_id = b.post_id",
            floor_boosts_sql,
        )

    def test_projection_strips_every_sensitive_and_internal_column(self) -> None:
        for spec in exporter.NEW_PUBLIC_TABLE_SPECS:
            out = exporter.project_new_table(spec["name"], [self._row(spec["fields"])])
            self.assertEqual(len(out), 1)
            self.assertEqual(set(out[0]), set(spec["fields"]), spec["name"])
            self.assertTrue(set(out[0]).isdisjoint(self.SENSITIVE), spec["name"])
            encoded = json.dumps(out, ensure_ascii=False)
            self.assertNotIn("SECRET_", encoded, spec["name"])
            for forbidden in ("token", "device_key", "android_id", "email", "phone"):
                self.assertNotIn(f'"{forbidden}"', encoded, spec["name"])

    def test_generated_sql_never_mentions_sensitive_columns(self) -> None:
        captured = []

        def fake_query(sql: str, params: list) -> list:
            if "sqlite_master" in sql:
                return [{"name": name} for name in exporter._ALL_SOURCE_OBJECTS]
            if "pragma_table_info('shared_plan_settings')" in sql:
                return [{"name": "plan_id"}, {"name": "visibility"}]
            if "pragma_table_info('shared_plan_comments')" in sql:
                return [{"name": "hidden"}]
            if "pragma_table_info('post_likes')" in sql:
                return [{"name": "active"}]
            captured.append(sql)
            return []

        with mock.patch.object(exporter, "d1_query", side_effect=fake_query):
            result = exporter.export_new_public_tables()
        self.assertEqual(set(result), set(exporter.NEW_PUBLIC_TABLE_NAMES))
        self.assertEqual(len(captured), len(exporter.NEW_PUBLIC_TABLE_SPECS))
        for sql in captured:
            self.assertTrue(sql.lstrip().upper().startswith("SELECT"))
            self.assertNotIn("SELECT *", sql.upper())
            for column in (
                "token", "device_key", "android_id", "email", "phone", "password",
                "secret", "voter_name", "cover_image", "subscribe_url",
                "has_subscription", "device_model",
            ):
                self.assertNotRegex(sql, rf"\b{column}\b")

    def test_projection_types_and_relations(self) -> None:
        specs = {spec["name"]: spec for spec in exporter.NEW_PUBLIC_TABLE_SPECS}
        posts = exporter.project_new_table(
            "community_posts",
            [self._row(specs["community_posts"]["fields"])],
        )[0]
        self.assertIs(posts["pinned"], True)
        self.assertEqual(posts["comments"], 3)
        comments = exporter.project_new_table(
            "post_comments",
            [{**self._row(specs["post_comments"]["fields"]), "reply_to_id": None}],
        )[0]
        self.assertIsNone(comments["reply_to_id"])
        sponsor = exporter.project_new_table(
            "sponsor_entries",
            [self._row(specs["sponsor_entries"]["fields"])],
        )[0]
        self.assertEqual(sponsor["amount_exact"], 1.5)
        self.assertIs(sponsor["anonymous"], True)
        floor_boost = exporter.project_new_table(
            "post_comment_boosts",
            [{**self._row(specs["post_comment_boosts"]["fields"]),
              "comment_id": "12345678901234567890"}],
        )[0]
        self.assertEqual(floor_boost["post_id"], 1234567890123456)
        self.assertEqual(floor_boost["comment_id"], "12345678901234567890")
        self.assertNotIn("origin", floor_boost)


    def _caps(self, *, missing=(), columns=None) -> dict:
        objects = set(exporter._ALL_SOURCE_OBJECTS) - set(missing)
        cols = {
            "shared_plan_settings": {"plan_id", "visibility"},
            "shared_plan_comments": {"hidden"},
            "post_likes": {"active"},
        }
        if columns:
            cols.update(columns)
        cols = {name: set(value) for name, value in cols.items() if name in objects}
        return {"objects": frozenset(objects), "columns": cols}

    def test_degrades_when_shared_plan_settings_missing(self) -> None:
        specs = {
            spec["name"]: spec
            for spec in exporter._build_new_table_specs(
                self._caps(missing=("shared_plan_settings",))
            )
        }
        self.assertIn("shared_plans", specs)
        plans_sql = specs["shared_plans"]["from_sql"]
        self.assertNotIn("shared_plan_settings", plans_sql)
        self.assertNotIn("visibility", plans_sql)
        self.assertIn("FROM shared_plans p", plans_sql)
        comments_sql = specs["shared_plan_comments"]["from_sql"]
        self.assertNotIn("shared_plan_settings", comments_sql)
        self.assertIn("JOIN shared_plans p", comments_sql)
        self.assertIn("c.hidden = 0", comments_sql)
        votes_sql = specs["shared_plan_votes"]["from_sql"]
        self.assertNotIn("shared_plan_settings", votes_sql)
        self.assertIn("JOIN shared_plans p", votes_sql)

    def test_skips_shared_tables_when_settings_table_malformed(self) -> None:
        caps = self._caps(columns={"shared_plan_settings": {"plan_id"}})
        specs = {spec["name"]: spec for spec in exporter._build_new_table_specs(caps)}
        for name in ("shared_plans", "shared_plan_comments", "shared_plan_votes"):
            self.assertNotIn(name, specs)
        self.assertIn("community_posts", specs)

    def test_degrades_post_likes_when_active_column_missing(self) -> None:
        caps = self._caps(
            columns={"post_likes": {"post_id", "actor", "origin", "created_at"}}
        )
        specs = {spec["name"]: spec for spec in exporter._build_new_table_specs(caps)}
        likes_sql = specs["post_likes"]["from_sql"]
        self.assertNotIn("active", likes_sql)
        self.assertIn("JOIN posts_visible", likes_sql)
        full = {spec["name"]: spec for spec in exporter.NEW_PUBLIC_TABLE_SPECS}
        self.assertIn("l.active = 1", full["post_likes"]["from_sql"])

    def test_omits_tables_whose_visible_view_is_missing(self) -> None:
        caps = self._caps(
            missing=("post_comments_visible", "comment_likes", "shared_plan_comments")
        )
        specs = {spec["name"]: spec for spec in exporter._build_new_table_specs(caps)}
        self.assertNotIn("post_comments", specs)
        self.assertNotIn("post_comment_boosts", specs)
        self.assertNotIn("comment_likes", specs)
        self.assertNotIn("shared_plan_comments", specs)
        self.assertIn("community_posts", specs)
        self.assertIn("shared_plans", specs)

    def test_omits_comment_boosts_when_other_required_objects_are_missing(self) -> None:
        for missing in ("posts_visible", "post_comment_boosts"):
            caps = self._caps(missing=(missing,))
            specs = {spec["name"]: spec for spec in exporter._build_new_table_specs(caps)}
            self.assertNotIn("post_comment_boosts", specs, missing)

    def test_export_probe_failure_skips_only_new_tables(self) -> None:
        with mock.patch.object(exporter, "d1_query", side_effect=SystemExit("offline")):
            self.assertEqual(exporter.export_new_public_tables(), {})

    def test_export_degrades_with_old_schema(self) -> None:
        main_sql = []

        def fake_query(sql: str, params: list) -> list:
            if "sqlite_master" in sql:
                return [
                    {"name": name}
                    for name in exporter._ALL_SOURCE_OBJECTS
                    if name != "shared_plan_settings"
                ]
            if "pragma_table_info('shared_plan_comments')" in sql:
                return [{"name": "hidden"}]
            if "pragma_table_info('post_likes')" in sql:
                return [
                    {"name": "post_id"},
                    {"name": "actor"},
                    {"name": "origin"},
                    {"name": "created_at"},
                ]
            main_sql.append(sql)
            return []

        with mock.patch.object(exporter, "d1_query", side_effect=fake_query):
            result = exporter.export_new_public_tables()
        self.assertEqual(set(result), set(exporter.NEW_PUBLIC_TABLE_NAMES))
        shared = [
            sql for sql in main_sql
            if "FROM (SELECT p.id AS id" in sql and "shared_plans p" in sql
        ]
        self.assertEqual(len(shared), 1)
        self.assertNotIn("shared_plan_settings", shared[0])
        likes = [
            sql for sql in main_sql
            if "FROM post_likes l JOIN posts_visible p" in sql
        ]
        self.assertEqual(len(likes), 1)
        self.assertNotIn("active", likes[0])


class MergeNewPublicTablesTest(unittest.TestCase):
    def _write(self, path: Path, rows) -> None:
        path.write_text(json.dumps(rows, ensure_ascii=False), encoding="utf-8")

    def test_full_replace_sorts_and_replaces_whole_file(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            out = Path(td)
            self._write(out / "shared_plans.json", [{"id": 1, "title": "old"}])
            self._write(out / "plans.json", [{"id": 9, "title": "keep"}])
            result = db_backup_merge.merge_new_public_tables(
                out,
                {"shared_plans": [{"id": 20, "title": "b"}, {"id": 10, "title": "a"}]},
                {"shared_plans_full": True},
            )
            self.assertEqual(result, {"shared_plans": 2})
            self.assertEqual(
                json.loads((out / "shared_plans.json").read_text(encoding="utf-8")),
                [{"id": 10, "title": "a"}, {"id": 20, "title": "b"}],
            )
            self.assertEqual(
                json.loads((out / "plans.json").read_text(encoding="utf-8")),
                [{"id": 9, "title": "keep"}],
            )

    def test_legacy_supabase_delta_without_flags_keeps_files_untouched(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            out = Path(td)
            self._write(out / "post_likes.json", [{"post_id": 1, "actor": "a"}])
            before = (out / "post_likes.json").read_bytes()
            result = db_backup_merge.merge_new_public_tables(
                out,
                {"post_likes": []},
                {"plans": ["1"]},
            )
            self.assertEqual(result, {})
            self.assertEqual((out / "post_likes.json").read_bytes(), before)

    def test_empty_incoming_refuses_to_clear_existing_snapshot(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            out = Path(td)
            self._write(out / "package_votes.json", [{"pkg": "a.b", "yes_votes": 1}])
            before = (out / "package_votes.json").read_bytes()
            with self.assertRaises(ValueError):
                db_backup_merge.merge_new_public_tables(
                    out,
                    {"package_votes": []},
                    {"package_votes_full": True},
                )
            self.assertEqual((out / "package_votes.json").read_bytes(), before)

    def test_empty_incoming_writes_empty_file_when_old_missing_or_empty(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            out = Path(td)
            db_backup_merge.merge_new_public_tables(
                out,
                {"package_votes": [], "comment_likes": []},
                {"package_votes_full": True, "comment_likes_full": True},
            )
            self.assertEqual(
                json.loads((out / "package_votes.json").read_text(encoding="utf-8")), []
            )
            self.assertEqual(
                json.loads((out / "comment_likes.json").read_text(encoding="utf-8")), []
            )
            # 已有空文件再传空表不应触发保护。
            result = db_backup_merge.merge_new_public_tables(
                out,
                {"package_votes": []},
                {"package_votes_full": True},
            )
            self.assertEqual(result, {"package_votes": 0})

    def test_flag_with_missing_incoming_array_is_an_error(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            with self.assertRaises(ValueError):
                db_backup_merge.merge_new_public_tables(
                    td, {}, {"comment_likes_full": True}
                )

    def test_new_non_empty_table_is_created_without_existing_file(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            out = Path(td)
            db_backup_merge.merge_new_public_tables(
                out,
                {"comment_likes": [{"comment_id": 2, "voter": "b", "created_at": "t2"},
                                   {"comment_id": 1, "voter": "a", "created_at": "t1"}]},
                {"comment_likes_full": True},
            )
            self.assertEqual(
                json.loads((out / "comment_likes.json").read_text(encoding="utf-8")),
                [
                    {"comment_id": 1, "voter": "a", "created_at": "t1"},
                    {"comment_id": 2, "voter": "b", "created_at": "t2"},
                ],
            )


if __name__ == "__main__":
    unittest.main()

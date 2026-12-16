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


if __name__ == "__main__":
    unittest.main()

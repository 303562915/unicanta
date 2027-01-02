"""Cloud-only regression coverage for deciding whether to publish an Android APK.

Uses the standard library and temporary Git repositories. Historical checks read
the checkout without modifying it; Actions must check out the full Git history.
"""

from __future__ import annotations

import contextlib
import copy
import importlib.util
import io
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest import mock


ROOT = Path(__file__).resolve().parents[2]
MODULE_PATH = Path(__file__).with_name("android_release_gate.py")
SPEC = importlib.util.spec_from_file_location("android_release_gate", MODULE_PATH)
assert SPEC and SPEC.loader
gate = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = gate
SPEC.loader.exec_module(gate)

SOURCE = "composeApp/src/commonMain/kotlin/example/Feature.kt"
JAVA_SOURCE = "helper/src/main/java/example/Example.java"
RESOURCE = "composeApp/src/commonMain/composeResources/files/safety_rules.json"
SOURCE_NAMED_RESOURCES = (
    "composeApp/src/commonMain/composeResources/files/example.kt",
    "composeApp/src/commonMain/composeResources/files/build.gradle.kts",
    "androidApp/src/main/assets/example.java",
    "androidApp/src/main/res/raw/example.kt",
    "composeApp/src/jvmCommonMain/resources/example.kts",
    "packages/src/commonMain/resources/example.java",
    "helper/src/main/resources/example.kt",
)
PREVIOUS_APP = "0d07409fb4f889924c93a896daba0f534d408f0c"
REAL_APP_UPDATE = "86bdc6646a1f3df63a28044d3299224162d539e4"
CLEANUP = "3df0f685615be5fae2b4c2121ad4643b05af8173"
GIT_ENV = {
    "GIT_CONFIG_NOSYSTEM": "1",
    "GIT_CONFIG_GLOBAL": os.devnull,
    "GIT_TERMINAL_PROMPT": "0",
    "GIT_ALLOW_PROTOCOL": "file",
    "GIT_AUTHOR_NAME": "Android release gate tests",
    "GIT_AUTHOR_EMAIL": "android-release-gate@example.invalid",
    "GIT_COMMITTER_NAME": "Android release gate tests",
    "GIT_COMMITTER_EMAIL": "android-release-gate@example.invalid",
}


def release_fixture() -> dict:
    return {
        "tag_name": "dev",
        "draft": False,
        "prerelease": True,
        # The rolling tag target can be older than the actual published APK.
        "target_commitish": PREVIOUS_APP,
        "body": (
            "Development build\n\nversion: 4.3.79\n"
            f"development-build: 2685\n\nCommit: {CLEANUP}\n\n"
            "Signed with the same release key as stable APKs.\n"
        ),
        "assets": [
            {"name": "androidApp-release-2685.apk", "state": "uploaded", "size": 4096},
            {"name": "SHA256SUMS-2685.txt", "state": "uploaded", "size": 98},
        ],
    }


class InputRoutingTests(unittest.TestCase):
    def test_android_runtime_and_build_inputs(self):
        paths = (
            "build.gradle.kts", "settings.gradle.kts", "gradle.properties", ".gitattributes",
            "gradlew", "gradlew.bat", "gradle/libs.versions.toml",
            "gradle/gradle-daemon-jvm.properties",
            "gradle/wrapper/gradle-wrapper.jar",
            "gradle/wrapper/gradle-wrapper.properties",
            "buildSrc/src/main/kotlin/AndroidPlugin.kt",
            "build-logic/convention/build.gradle.kts",
            "androidApp/build.gradle.kts", "androidApp/proguard-rules.pro",
            "androidApp/src/main/AndroidManifest.xml",
            "androidApp/src/dev/kotlin/example/Development.kt",
            "androidApp/src/release/res/xml/config.xml",
            SOURCE,
            "composeApp/src/androidMain/kotlin/example/Platform.kt",
            "composeApp/src/jvmCommonMain/kotlin/example/Client.kt",
            "composeApp/src/adbMain/kotlin/example/Adb.kt",
            "composeApp/src/commonMain/composeResources/values/strings.xml",
            "composeApp/src/commonMain/composeResources/values-fr/strings.xml",
            RESOURCE,
            "composeApp/src/commonMain/composeResources/files/bloat_list.json",
            "composeApp/src/commonMain/composeResources/files/audio_effects_unlock.sh",
            "composeApp/src/commonMain/composeResources/files/help.md",
            "composeApp/src/commonMain/composeResources/drawable/icon.png",
            "packages/build.gradle.kts",
            "packages/src/commonMain/kotlin/example/Package.kt",
            "packages/src/androidMain/kotlin/example/Package.kt",
            "helper/build.gradle.kts", "helper/proguard-rules.pro",
            "helper/src/main/AndroidManifest.xml",
            "helper/src/main/java/example/Helper.java",
            "hiddenApiStubs/src/main/java/android/content/Hidden.java",
            "telemetryCleaner/src/main/kotlin/example/Cleaner.kt",
            "third_party/runtime/codec.jar",
            "new-android-module/src/main/kotlin/example/NewFeature.kt",
        )
        for path in paths:
            with self.subTest(path=path):
                self.assertTrue(gate.is_android_input(path))

    def test_repository_operations_and_other_platforms_are_not_apk_inputs(self):
        paths = (
            ".gitignore", ".editorconfig", "LICENSE", "README.md",
            ".github/workflows/development-release.yml",
            ".github/scripts/android_release_gate.py",
            "docs/install.md", "site/db/device_images.json",
            "ops/db-backup/LATEST.md", "session-tasks/task.md",
            "backups/archive.zip", "tools/device_images/crawl.py",
            "edge/src/content-write.js", "edge/src/content-write.test.js",
            "edge-pages/functions/api.js", "server/supabase/migrations/change.sql",
            "metadata/fdroid/app.yml", "kotlin-js-store/yarn.lock",
            ".dsh/config.json", "reference/flclash/lib/main.dart",
            "third_party/FlClash-LICENSE.txt", "third_party/PrismUI-LICENSE.txt",
            "third_party/README.md", "webApp/build.gradle.kts",
            "webApp/src/wasmJsMain/kotlin/Main.kt", "desktopApp/build.gradle.kts",
            "composeApp/src/desktopMain/kotlin/example/Main.kt",
            "composeApp/src/wasmJsMain/kotlin/example/Main.kt",
            "composeApp/src/nonAndroidMain/kotlin/example/Platform.kt",
            "composeApp/src/commonTest/kotlin/example/FeatureTest.kt",
            "composeApp/src/adbTest/kotlin/example/AdbTest.kt",
            "composeApp/src/desktopTest/kotlin/example/FeatureTest.kt",
            "packages/src/commonTest/kotlin/example/PackageTest.kt",
            "androidApp/src/test/java/example/Test.java",
            "androidApp/src/androidTest/java/example/Test.java",
            "androidApp/src/androidUnitTest/kotlin/example/Test.kt",
            "helper/src/test/java/example/HelperTest.java",
            "composeApp/README.md",
            "composeApp/src/commonMain/kotlin/io/github/samolego/canta/data/learning/README.md",
        )
        for path in paths:
            with self.subTest(path=path):
                self.assertFalse(gate.is_android_input(path))


class SourceNormalizationTests(unittest.TestCase):
    def normalized(self, text: str | bytes, path: str = SOURCE):
        data = text.encode("utf-8") if isinstance(text, str) else text
        return gate.normalized_source(path, data)

    def test_comment_body_changes_do_not_change_source(self):
        cases = (
            ("val x = 1 // old explanation\n", "val x = 1 // new explanation\n"),
            ("/** Old KDoc. */\nfun f() = 1\n", "/** New documentation. */\nfun f() = 1\n"),
            ("val x = /* old */ 1\n", "val x = /* changed wording */ 1\n"),
            ("/* outer /* nested old */ end */\nval x = 1\n",
             "/* changed /* nested new */ end */\nval x = 1\n"),
            ("/**\n * Old.\n */\nval x = 1\n",
             "/**\n * New.\n * More documentation.\n */\nval x = 1\n"),
        )
        for before, after in cases:
            with self.subTest(before=before):
                self.assertEqual(self.normalized(before), self.normalized(after))

    def test_inserting_full_comment_lines_does_not_change_code(self):
        before = "val first = 1\nval second = 2\n"
        after = "// Header.\nval first = 1\n    /* Explanation. */\nval second = 2\n// End.\n"
        self.assertEqual(self.normalized(before), self.normalized(after))

    def test_build_scripts_and_java_comments_are_normalized(self):
        for path in ("build.gradle.kts", "helper/src/main/java/example/Helper.java"):
            with self.subTest(path=path):
                self.assertEqual(
                    self.normalized("// old\ncall();\n", path),
                    self.normalized("/* new */\ncall();\n", path),
                )

    def test_inline_comment_insertions_preserve_the_same_lexemes(self):
        cases = (
            ("foo()\n", "foo(/* explanation */)\n"),
            ("val x = 1\n", "val x = /* explanation */1\n"),
            ("val x = 1\n", "val x=1\n"),
            ("fun f() = foo(1, 2)\n", "fun f() = foo(1, /* second */ 2)\n"),
        )
        for before, after in cases:
            with self.subTest(before=before, after=after):
                self.assertEqual(self.normalized(before), self.normalized(after))

    def test_comment_removal_does_not_merge_identifiers_operators_or_numbers(self):
        cases = (
            ("a/**/b\n", "ab\n"),
            ("x+/**/+\n", "x++\n"),
            ("val x = 1.0\n", "val x = 1 .0\n"),
            ("val x = 10L\n", "val x = 10 L\n"),
        )
        for before, after in cases:
            with self.subTest(before=before, after=after):
                self.assertNotEqual(self.normalized(before), self.normalized(after))

    def test_kotlin_compound_keywords_keep_their_adjacency(self):
        cases = (
            ("return@outer 1\n", "return @outer 1\n"),
            ("return@outer 1\n", "return/* split */@outer 1\n"),
            ("this@Outer\n", "this @Outer\n"),
            ("super@Outer\n", "super @Outer\n"),
            ("break@outer\n", "break @outer\n"),
            ("continue@outer\n", "continue @outer\n"),
            ("value as? String\n", "value as ? String\n"),
            ("value !in list\n", "value ! in list\n"),
            ("value !is String\n", "value ! is String\n"),
        )
        for before, after in cases:
            with self.subTest(before=before, after=after):
                self.assertNotEqual(self.normalized(before), self.normalized(after))

    def test_java_hexadecimal_floating_point_changes_remain_visible(self):
        self.assertNotEqual(
            self.normalized("double value = 0x1.0p+0;\n", JAVA_SOURCE),
            self.normalized("double value = 0x1.0p+1;\n", JAVA_SOURCE),
        )

    def test_java_trailing_dot_numbers_are_not_joined_across_whitespace(self):
        for before, after in (
            ("double value = 1.e2;\n", "double value = 1 . e2;\n"),
            ("float value = 1.f;\n", "float value = 1 . f;\n"),
        ):
            with self.subTest(before=before, after=after):
                self.assertNotEqual(
                    self.normalized(before, JAVA_SOURCE),
                    self.normalized(after, JAVA_SOURCE),
                )

    def test_java_non_sealed_falls_back_to_exact_source_comparison(self):
        before = "public non-sealed class Child extends Parent {}\n"
        for after in (
            "public non - sealed class Child extends Parent {}\n",
            "public non-sealed class Child extends Parent {} // documentation\n",
        ):
            with self.subTest(after=after):
                self.assertNotEqual(
                    self.normalized(before, JAVA_SOURCE),
                    self.normalized(after, JAVA_SOURCE),
                )

    def test_unknown_source_characters_keep_the_whole_file_significant(self):
        for path, declaration in (
            (SOURCE, "val #unknown = 1"),
            (JAVA_SOURCE, "class Example { int £amount = 1; }"),
        ):
            with self.subTest(path=path, declaration=declaration):
                self.assertNotEqual(
                    self.normalized(declaration + " // old\n", path),
                    self.normalized(declaration + " // new\n", path),
                )

    def test_unicode_identifier_boundaries_remain_visible(self):
        for before, after, path in (
            ("val 甲乙 = 1\n", "val 甲 乙 = 1\n", SOURCE),
            ("class Example { int £amount = 1; }\n",
             "class Example { int £ amount = 1; }\n", JAVA_SOURCE),
        ):
            with self.subTest(before=before, after=after):
                self.assertNotEqual(self.normalized(before, path), self.normalized(after, path))

    def test_code_and_literal_changes_remain_visible(self):
        cases = (
            ("val x = 1\n", "val x = 2\n"),
            ("fun f() { return\nvalue }\n", "fun f() { return value }\n"),
            ('val url = "https://example.invalid/old//path"\n',
             'val url = "https://example.invalid/new//path"\n'),
            ('val text = "/* old is text */"\n', 'val text = "/* new is text */"\n'),
            (r'val text = "quote: \" // old text"' + "\n",
             r'val text = "quote: \" // new text"' + "\n"),
            ('val raw = """line\n// old is text\n/* literal */"""\n',
             'val raw = """line\n// new is text\n/* literal */"""\n'),
            ("val slash = '/'\n", "val slash = '*'\n"),
            ("val `old//name` = 1\n", "val `new//name` = 1\n"),
            ('val value = "${map["//old"]}"\n',
             'val value = "${map["//new"]}"\n'),
            ('val value = "${compute(/* old */ 1)}"\n',
             'val value = "${compute(/* new */ 1)}"\n'),
            ('val value = """${listOf("/* old */").joinToString()}"""\n',
             'val value = """${listOf("/* new */").joinToString()}"""\n'),
            ("val joined = 1\n", "val join/* separator */ed = 1\n"),
        )
        for before, after in cases:
            with self.subTest(before=before):
                self.assertNotEqual(self.normalized(before), self.normalized(after))

    def test_comments_after_nested_template_literals_can_change_safely(self):
        before = 'val value = "${map["//literal"]}" // old\n'
        after = 'val value = "${map["//literal"]}" // new\n'
        self.assertEqual(self.normalized(before), self.normalized(after))

    def test_unrecognized_or_incomplete_source_falls_back_conservatively(self):
        cases = (
            (b"/* unclosed old", b"/* unclosed new", SOURCE),
            (b'val value = "unclosed // old', b'val value = "unclosed // new', SOURCE),
            (b"\xff// old\n", b"\xff// new\n", SOURCE),
            (r"// old \u000a call();", r"// new \u000a call();", JAVA_SOURCE),
            ('val value = $$"""// old"""\n', 'val value = $$"""// new"""\n', SOURCE),
        )
        for before, after, path in cases:
            with self.subTest(path=path, before=before):
                self.assertNotEqual(self.normalized(before, path), self.normalized(after, path))

    def test_resources_scripts_and_other_formats_are_compared_exactly(self):
        for path in (RESOURCE, "androidApp/src/main/res/values/strings.xml",
                     "composeApp/src/commonMain/composeResources/files/unlock.sh",
                     "gradle.properties", "gradle/libs.versions.toml", "icon.png"):
            with self.subTest(path=path):
                self.assertNotEqual(
                    self.normalized(b"// old\n", path),
                    self.normalized(b"// new\n", path),
                )

    def test_source_named_resources_and_unclassified_files_are_compared_exactly(self):
        for path in (*SOURCE_NAMED_RESOURCES, "unknown/example.kt", "Example.java"):
            with self.subTest(path=path):
                self.assertNotEqual(
                    self.normalized(b"// old\ncall();\n", path),
                    self.normalized(b"// new\ncall();\n", path),
                )


class PublishedBaselineTests(unittest.TestCase):
    def test_uses_release_body_instead_of_stale_tag_target(self):
        self.assertEqual(gate.published_baseline(release_fixture()), CLEANUP)

    def test_missing_duplicate_or_malformed_commit_is_rejected(self):
        body = release_fixture()["body"]
        bad_bodies = (
            body.replace(f"Commit: {CLEANUP}\n", ""),
            body + f"Commit: {CLEANUP}\n",
            body + f"Commit: {PREVIOUS_APP}\n",
            *(body.replace(CLEANUP, value) for value in
              (CLEANUP[:7], CLEANUP[:-1], CLEANUP + "0", "g" * 40, CLEANUP + " trailing")),
        )
        for bad_body in bad_bodies:
            with self.subTest(body=bad_body):
                release = release_fixture()
                release["body"] = bad_body
                with self.assertRaises(gate.GateError):
                    gate.published_baseline(release)

    def test_build_number_must_be_unique_and_positive(self):
        for replacement in ("0", "-1", "1.5", "abc", "2685 trailing", ""):
            with self.subTest(replacement=replacement):
                release = release_fixture()
                release["body"] = release["body"].replace("development-build: 2685", f"development-build: {replacement}")
                with self.assertRaises(gate.GateError):
                    gate.published_baseline(release)
        for suffix in ("development-build: 2685\n", "development-build: 2686\n"):
            with self.subTest(suffix=suffix):
                release = release_fixture()
                release["body"] += suffix
                with self.assertRaises(gate.GateError):
                    gate.published_baseline(release)
        release = release_fixture()
        release["body"] = release["body"].replace("development-build: 2685\n", "")
        with self.assertRaises(gate.GateError):
            gate.published_baseline(release)

    def test_release_must_be_the_published_dev_prerelease(self):
        for field, value in (("tag_name", "v4.3.79"), ("draft", True),
                             ("prerelease", False), ("body", None), ("assets", None)):
            with self.subTest(field=field, value=value):
                release = release_fixture()
                release[field] = value
                with self.assertRaises(gate.GateError):
                    gate.published_baseline(release)

    def test_malformed_asset_entries_fail_as_gate_errors(self):
        for asset in (None, "androidApp-release-2685.apk", 2685):
            with self.subTest(asset=asset):
                release = release_fixture()
                release["assets"].append(asset)
                with self.assertRaises(gate.GateError):
                    gate.published_baseline(release)

    def test_both_matching_assets_must_be_uploaded_and_nonempty(self):
        for index in (0, 1):
            for field, value in (("state", "starter"), ("size", 0), ("size", -1), ("size", None), ("size", True)):
                with self.subTest(index=index, field=field, value=value):
                    release = release_fixture()
                    release["assets"][index][field] = value
                    with self.assertRaises(gate.GateError):
                        gate.published_baseline(release)
            for change in ("missing", "wrong-build", "duplicate"):
                with self.subTest(index=index, change=change):
                    release = release_fixture()
                    if change == "missing":
                        del release["assets"][index]
                    elif change == "wrong-build":
                        release["assets"][index]["name"] = release["assets"][index]["name"].replace("2685", "2684")
                    else:
                        release["assets"].append(copy.deepcopy(release["assets"][index]))
                    with self.assertRaises(gate.GateError):
                        gate.published_baseline(release)

    def test_old_retained_assets_do_not_replace_the_body_build(self):
        release = release_fixture()
        release["assets"] += [
            {"name": "androidApp-release-2684.apk", "state": "uploaded", "size": 4096},
            {"name": "SHA256SUMS-2684.txt", "state": "uploaded", "size": 98},
            {"name": "androidApp-release-2686.apk", "state": "starter", "size": 0},
        ]
        self.assertEqual(gate.published_baseline(release), CLEANUP)


class GitFixtureTests(unittest.TestCase):
    def setUp(self):
        self.environment = mock.patch.dict(os.environ, GIT_ENV)
        self.environment.start()
        self.addCleanup(self.environment.stop)
        for variable in ("GIT_DIR", "GIT_WORK_TREE", "GIT_INDEX_FILE", "GIT_COMMON_DIR"):
            os.environ.pop(variable, None)
        directory = tempfile.TemporaryDirectory(prefix="android-release-gate-")
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.git("-c", "init.templateDir=", "init", "-q", "--initial-branch=master")
        self.git("config", "user.name", GIT_ENV["GIT_AUTHOR_NAME"])
        self.git("config", "user.email", GIT_ENV["GIT_AUTHOR_EMAIL"])
        self.git("config", "commit.gpgsign", "false")
        self.git("config", "core.autocrlf", "false")
        self.git("config", "credential.helper", "")
        self.repository = gate.Git(self.root)

    def git(self, *arguments):
        result = subprocess.run(
            ["git", *arguments], cwd=self.root, check=True,
            capture_output=True, text=True,
        )
        return result.stdout.strip()

    def commit(self, files, message="fixture commit"):
        for relative, content in files.items():
            path = self.root / relative
            if content is None:
                path.unlink()
            else:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(content.encode("utf-8") if isinstance(content, str) else content)
        self.git("add", "--all")
        self.git("commit", "--allow-empty", "-qm", message)
        return self.git("rev-parse", "HEAD")


class MeaningfulChangesTests(GitFixtureTests):
    def test_cleanup_and_source_comments_do_not_require_an_apk(self):
        before = self.commit({SOURCE: "// old\nval value = 1\n", "README.md": "old"})
        after = self.commit({SOURCE: "// new\nval value = 1\n", "README.md": "new",
                             ".gitignore": "backups/\n", "tools/tool.py": "print('new')\n",
                             "edge/src/index.js": "export default {};\n",
                             ".github/workflows/build.yml": "name: CI\n",
                             "composeApp/src/commonTest/kotlin/Test.kt": "class Test\n"})
        self.assertEqual(gate.meaningful_changes(self.repository, before, after), [])

    def test_real_code_and_resources_remain_visible(self):
        before = self.commit({SOURCE: "val value = 1\n", RESOURCE: b'{"safe":false}\n'})
        after = self.commit({SOURCE: "val value = 2\n", RESOURCE: b'{"safe":true}\n'})
        self.assertEqual(set(gate.meaningful_changes(self.repository, before, after)), {SOURCE, RESOURCE})

    def test_source_named_packaged_resource_comments_remain_visible(self):
        before = self.commit({path: "// old\ncall();\n" for path in SOURCE_NAMED_RESOURCES})
        after = self.commit({path: "// new\ncall();\n" for path in SOURCE_NAMED_RESOURCES})
        self.assertEqual(
            set(gate.meaningful_changes(self.repository, before, after)),
            set(SOURCE_NAMED_RESOURCES),
        )

    def test_added_and_deleted_production_files_are_changes(self):
        added = "helper/src/main/java/example/Helper.java"
        before = self.commit({SOURCE: "val value = 1\n"})
        after = self.commit({SOURCE: None, added: "class Helper {}\n"})
        self.assertEqual(set(gate.meaningful_changes(self.repository, before, after)), {SOURCE, added})

    def test_moving_source_out_of_or_into_android_is_not_hidden_as_a_rename(self):
        ignored = "tools/Feature.kt"
        before = self.commit({SOURCE: "val value = 1\n"})
        outside = self.commit({SOURCE: None, ignored: "val value = 1\n"})
        inside = self.commit({ignored: None, SOURCE: "val value = 1\n"})
        self.assertIn(SOURCE, gate.meaningful_changes(self.repository, before, outside))
        self.assertIn(SOURCE, gate.meaningful_changes(self.repository, outside, inside))

    def test_git_paths_with_spaces_tabs_newlines_and_unicode_are_not_split(self):
        paths = [f"composeApp/src/commonMain/composeResources/files/{name}.json"
                 for name in ("with space", "with\ttab", "with\nnewline", "机型")]
        before = self.commit({path: b"old\n" for path in paths})
        after = self.commit({path: b"new\n" for path in paths})
        self.assertEqual(set(gate.meaningful_changes(self.repository, before, after)), set(paths))

    def test_binary_resource_changes_are_not_decoded_as_source(self):
        path = "composeApp/src/commonMain/composeResources/drawable/icon.png"
        before = self.commit({path: b"\x89PNG\x00\xffold"})
        after = self.commit({path: b"\x89PNG\x00\xffnew"})
        self.assertEqual(gate.meaningful_changes(self.repository, before, after), [path])

    def test_mode_only_change_is_not_hidden_by_identical_blob(self):
        path = "composeApp/src/commonMain/composeResources/files/unlock.sh"
        before = self.commit({path: "#!/bin/sh\necho ready\n"})
        self.git("update-index", "--chmod=+x", path)
        self.git("commit", "-qm", "fixture mode change")
        after = self.git("rev-parse", "HEAD")
        self.assertEqual(gate.meaningful_changes(self.repository, before, after), [path])

    def test_missing_git_objects_fail_instead_of_assuming_no_change(self):
        head = self.commit({SOURCE: "val value = 1\n"})
        with self.assertRaises(gate.GateError):
            gate.meaningful_changes(self.repository, "f" * 40, head)


class DecisionTests(GitFixtureTests):
    def test_same_source_and_repeat_of_published_candidate_are_skipped(self):
        baseline = self.commit({SOURCE: "val value = 1\n"})
        for candidate in (baseline, self.commit({"README.md": "documentation\n"})):
            with self.subTest(candidate=candidate):
                decision = gate.decide(self.repository, baseline, candidate, candidate)
                self.assertFalse(decision.should_publish)
                self.assertTrue(decision.reason)
                self.assertEqual(list(decision.paths), [])

    def test_pending_app_change_is_found_after_a_later_documentation_commit(self):
        baseline = self.commit({SOURCE: "val value = 1\n"})
        self.commit({SOURCE: "val value = 2\n"}, "pending Android change")
        candidate = self.commit({"README.md": "latest docs\n"})
        decision = gate.decide(self.repository, baseline, candidate, candidate)
        self.assertTrue(decision.should_publish)
        self.assertIn(SOURCE, decision.paths)

    def test_newer_docs_and_comments_do_not_block_pending_android_publication(self):
        baseline = self.commit({SOURCE: "val value = 1\n"})
        candidate = self.commit({SOURCE: "val value = 2\n"})
        master = self.commit({SOURCE: "// new docs\nval value = 2\n", "README.md": "new\n"})
        decision = gate.decide(self.repository, baseline, candidate, master)
        self.assertTrue(decision.should_publish)
        self.assertIn(SOURCE, decision.paths)

    def test_newer_runtime_or_packaged_resource_changes_block_stale_candidate(self):
        baseline = self.commit({SOURCE: "val value = 1\n", RESOURCE: "{}\n"})
        candidate = self.commit({SOURCE: "val value = 2\n"})
        for changes in ({SOURCE: "val value = 3\n"}, {RESOURCE: '{"safe":true}\n'}):
            with self.subTest(changes=changes):
                self.git("checkout", "-q", "--detach", candidate)
                master = self.commit(changes)
                decision = gate.decide(self.repository, baseline, candidate, master)
                self.assertFalse(decision.should_publish)
                self.assertTrue(decision.reason)

    def test_publication_is_deduplicated_against_the_newest_release_baseline(self):
        old_release = self.commit({SOURCE: "val value = 1\n"})
        candidate = self.commit({SOURCE: "val value = 2\n"})
        self.assertTrue(gate.decide(self.repository, old_release, candidate, candidate).should_publish)
        self.assertFalse(gate.decide(self.repository, candidate, candidate, candidate).should_publish)

    def test_old_candidate_cannot_replace_a_more_recent_published_apk(self):
        candidate = self.commit({SOURCE: "val value = 1\n"})
        published = self.commit({SOURCE: "val value = 2\n"})
        decision = gate.decide(self.repository, published, candidate, published)
        self.assertFalse(decision.should_publish)

    def test_unmerged_candidate_with_identical_master_inputs_is_rejected(self):
        baseline = self.commit({SOURCE: "val value = 1\n"})
        self.git("checkout", "-qb", "topic")
        candidate = self.commit({SOURCE: "val value = 2\n"}, "topic implementation")
        self.git("checkout", "-q", "master")
        master = self.commit({SOURCE: "val value = 2\n"}, "master implementation")
        decision = gate.decide(self.repository, baseline, candidate, master)
        self.assertFalse(decision.should_publish)

    def test_unknown_candidate_fails_closed(self):
        baseline = self.commit({SOURCE: "val value = 1\n"})
        with self.assertRaises(gate.GateError):
            gate.decide(self.repository, baseline, "f" * 40, baseline)


class ReleaseApiTests(unittest.TestCase):
    def test_successful_api_response_uses_verified_metadata(self):
        result = subprocess.CompletedProcess([], 0, json.dumps(release_fixture()), "")
        with mock.patch.object(gate.subprocess, "run", return_value=result) as run:
            self.assertEqual(gate.load_published_baseline("303562915/unicanta"), CLEANUP)
        self.assertEqual(run.call_args.args[0], ["gh", "api", "repos/303562915/unicanta/releases/tags/dev"])

    def test_api_errors_including_404_never_bootstrap_a_release(self):
        for message in ("HTTP 404: Not Found", "HTTP 403: Forbidden", "connection timed out"):
            with self.subTest(message=message):
                result = subprocess.CompletedProcess([], 1, "", message)
                with mock.patch.object(gate.subprocess, "run", return_value=result):
                    with self.assertRaises(gate.GateError):
                        gate.load_published_baseline("303562915/unicanta")

    def test_invalid_json_or_release_metadata_is_an_error(self):
        malformed = release_fixture()
        malformed["assets"] = [None]
        for stdout in ("not JSON", "[]", "null", "{}", json.dumps(malformed)):
            with self.subTest(stdout=stdout):
                result = subprocess.CompletedProcess([], 0, stdout, "")
                with mock.patch.object(gate.subprocess, "run", return_value=result):
                    with self.assertRaises(gate.GateError):
                        gate.load_published_baseline("303562915/unicanta")


class MainTests(unittest.TestCase):
    def invoke(self, decision=None, error=None, arguments=None):
        with tempfile.TemporaryDirectory(prefix="android-gate-output-") as directory:
            output = Path(directory) / "output"
            summary = Path(directory) / "summary"
            stdout, stderr = io.StringIO(), io.StringIO()
            with mock.patch.dict(os.environ, {
                "GITHUB_OUTPUT": str(output), "GITHUB_STEP_SUMMARY": str(summary),
            }), mock.patch.object(gate, "Git") as git_class, mock.patch.object(
                gate, "load_published_baseline", return_value=REAL_APP_UPDATE, side_effect=error,
            ) as load, mock.patch.object(
                gate, "decide", return_value=decision,
            ) as decide, contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
                status = gate.main(arguments if arguments is not None else [
                    "--repository", "303562915/unicanta", "--candidate", CLEANUP,
                ])
            return {
                "status": status,
                "output": output.read_text(encoding="utf-8") if output.exists() else "",
                "summary": summary.read_text(encoding="utf-8") if summary.exists() else "",
                "stdout": stdout.getvalue(), "stderr": stderr.getvalue(),
                "git_class": git_class, "load": load, "decide": decide,
            }

    def test_no_change_sets_false_without_claiming_publication(self):
        result = self.invoke(gate.Decision(False, "same Android inputs"))
        self.assertEqual(result["status"], 0)
        self.assertEqual(result["output"], "should_publish=false\n")
        self.assertIn("skipped", result["summary"])
        result["git_class"].return_value.run.assert_called_once_with(
            "fetch", "--no-tags", "origin", "refs/heads/master:refs/remotes/origin/master",
        )
        result["decide"].assert_called_once_with(
            result["git_class"].return_value, REAL_APP_UPDATE, CLEANUP, "origin/master",
        )

    def test_changed_inputs_set_true_and_record_comparison_evidence(self):
        result = self.invoke(gate.Decision(True, "Android inputs changed", (SOURCE,)))
        self.assertEqual(result["status"], 0)
        self.assertEqual(result["output"], "should_publish=true\n")
        self.assertIn(SOURCE, result["stdout"])
        self.assertIn(REAL_APP_UPDATE, result["summary"])
        self.assertIn(CLEANUP, result["summary"])

    def test_api_or_executable_failure_blocks_publication(self):
        for error in (gate.GateError("API unavailable"), OSError("gh unavailable")):
            with self.subTest(error=error):
                result = self.invoke(error=error)
                self.assertEqual(result["status"], 1)
                self.assertNotIn("should_publish=true", result["output"])
                self.assertIn("blocked", result["stderr"])
                result["decide"].assert_not_called()

    def test_invalid_explicit_arguments_fail_before_git_or_api(self):
        for repository, candidate in (("owner/repo;echo", CLEANUP), ("owner/repo", "master"),
                                      ("", CLEANUP), ("owner/repo", "")):
            with self.subTest(repository=repository, candidate=candidate):
                result = self.invoke(arguments=["--repository", repository, "--candidate", candidate])
                self.assertEqual(result["status"], 1)
                result["git_class"].assert_not_called()
                result["load"].assert_not_called()
                self.assertNotIn("should_publish=true", result["output"])


class DispatchAndRerunTests(GitFixtureTests):
    def test_push_dispatch_and_retry_all_compare_to_published_source(self):
        baseline = self.commit({SOURCE: "val value = 1\n"})
        candidate = self.commit({SOURCE: "// docs only\nval value = 1\n"})
        self.git("update-ref", "refs/remotes/origin/master", candidate)
        original_run = self.repository.run

        def local_git(*arguments):
            if arguments[0] == "fetch":
                return b""  # The fixture already has the exact remote ref.
            return original_run(*arguments)

        for event, attempt in (("push", "1"), ("workflow_dispatch", "1"), ("push", "2")):
            with self.subTest(event=event, attempt=attempt):
                output = self.root / f"output-{event}-{attempt}"
                with mock.patch.dict(os.environ, {
                    "GITHUB_EVENT_NAME": event, "GITHUB_RUN_ATTEMPT": attempt,
                    "GITHUB_OUTPUT": str(output), "GITHUB_STEP_SUMMARY": "",
                }), mock.patch.object(gate, "Git", return_value=self.repository), mock.patch.object(
                    self.repository, "run", side_effect=local_git,
                ), mock.patch.object(
                    gate, "load_published_baseline", return_value=baseline,
                ), contextlib.redirect_stdout(io.StringIO()):
                    status = gate.main(["--repository", "owner/repo", "--candidate", candidate])
                self.assertEqual(status, 0)
                self.assertEqual(output.read_text(encoding="utf-8"), "should_publish=false\n")


class HistoricalRegressionTests(unittest.TestCase):
    def test_cleanup_that_produced_build_2685_has_no_android_input_change(self):
        repository = gate.Git(ROOT)
        self.assertEqual(gate.meaningful_changes(repository, REAL_APP_UPDATE, CLEANUP), [])
        decision = gate.decide(repository, REAL_APP_UPDATE, CLEANUP, CLEANUP)
        self.assertFalse(decision.should_publish)

    def test_real_apk_download_fix_before_cleanup_still_requires_publication(self):
        repository = gate.Git(ROOT)
        decision = gate.decide(repository, PREVIOUS_APP, REAL_APP_UPDATE, REAL_APP_UPDATE)
        self.assertTrue(decision.should_publish)
        self.assertIn(
            "composeApp/src/commonMain/kotlin/io/github/samolego/canta/core/ApkDownloadFiles.kt",
            decision.paths,
        )


if __name__ == "__main__":
    unittest.main()

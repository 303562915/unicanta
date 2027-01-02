"""Decide whether Android inputs differ from the APK actually published as dev.

This is a source comparison, not a build: APKs embed the Actions run number, so
rebuilding unchanged inputs would itself produce another apparent update.
"""

import argparse
from dataclasses import dataclass
import json
import os
from pathlib import Path, PurePosixPath
import re
import subprocess
import sys
import unicodedata


class GateError(RuntimeError):
    pass


ANDROID_MODULES = {
    "androidApp", "composeApp", "packages", "helper",
    "hiddenApiStubs", "telemetryCleaner",
}
NON_ANDROID_SOURCE_SETS = {
    "desktopMain", "nonAndroidMain", "wasmJsMain", "jsMain",
    "iosMain", "iosArm64Main", "iosSimulatorArm64Main", "iosX64Main",
    "macosMain", "linuxMain", "mingwMain",
}
NON_ANDROID_ROOTS = {
    ".github", ".dsh", "backups", "docs", "edge", "edge-pages",
    "site", "ops", "ops-notes", "session-tasks", "tools", "metadata",
    "reference", "webApp", "desktopApp", "kotlin-js-store", "server",
    "static", "closescreem", "weekly-poster",
}
NON_ANDROID_ROOT_FILES = {
    ".gitignore", ".editorconfig", "crowdin.yml", "LICENSE",
    "coolapk_post.txt", "post_coolapk.py",
}


def is_android_input(path):
    """Keep production/build inputs; unknown locations count conservatively.

    When adding external build inputs, update this routing with the build graph.
    In particular adbMain, jvmCommonMain and the helper APK also feed Android.
    Resources inside src are inputs regardless of their extension.
    """
    parts = PurePosixPath(path).parts
    if not parts:
        raise GateError("Empty Git path")
    root = parts[0]
    if root in NON_ANDROID_ROOTS:
        return False
    if len(parts) == 1:
        return root not in NON_ANDROID_ROOT_FILES and not root.lower().endswith(".md")
    if root in ANDROID_MODULES:
        if parts[1] == "src" and len(parts) > 2:
            source_set = parts[2]
            if source_set in {"test", "androidTest", "testFixtures"} or (
                source_set.endswith(("Test", "TestFixtures"))
                or source_set in NON_ANDROID_SOURCE_SETS
            ):
                return False
            if len(parts) > 3 and parts[3] in {"kotlin", "java"} and (
                path.lower().endswith(".md")
            ):
                return False
            return True
        if parts[1] == "docs" or (len(parts) == 2 and (
            parts[1].lower().endswith(".md") or parts[1].startswith("LICENSE")
        )):
            return False
    if root == "third_party" and len(parts) == 2 and (
        parts[1].lower().endswith(".md") or parts[1].endswith("-LICENSE.txt")
    ):
        return False
    return True


def normalized_source(path, data):
    """Ignore proven source comments, preserving literals and code newlines.

    This deliberately is not a Kotlin/Java optimizer. Token boundaries and
    code newlines stay significant. An incomplete construct falls back to byte
    comparison. Whole string literals (including template expressions) are
    opaque: a change inside one always remains an input change.
    """
    source_path = PurePosixPath(path)
    parts = source_path.parts
    suffix = source_path.suffix
    compiled_source = (
        len(parts) >= 5 and parts[0] in ANDROID_MODULES | {"buildSrc", "build-logic"}
        and parts[1] == "src" and parts[3] in {"kotlin", "java"}
    )
    gradle_script = source_path.name.endswith(".gradle.kts") and (
        len(parts) == 1
        or (len(parts) == 2 and parts[0] in ANDROID_MODULES)
        or (parts[0] in {"gradle", "buildSrc", "build-logic"}
            and ("src" not in parts or compiled_source))
    )
    # A resource named example.kt is still opaque packaged data. Only known
    # compiler source roots and Gradle Kotlin scripts can ignore comments.
    if (suffix not in {".kt", ".kts", ".java"}
        or not (compiled_source or gradle_script)
        or {"composeResources", "assets", "res", "resources"}.intersection(parts)):
        return ("bytes", data)
    try:
        text = data.decode("utf-8")
    except UnicodeDecodeError:
        return ("bytes", data)
    kotlin = suffix != ".java"
    # Java processes Unicode escapes before recognizing comments and literals.
    # Kotlin multi-dollar interpolation has different template delimiters.
    if (not kotlin and re.search(r"\\u+[0-9a-fA-F]{4}|\bnon\s*-\s*sealed\b", text)) or (
        kotlin and re.search(r'\${2,}"', text)
    ):
        return ("bytes", data)
    length = len(text)
    number = re.compile(
        r"(?:0[xX][0-9a-fA-F_]+(?:\.[0-9a-fA-F_]*)?[pP][+-]?[0-9_]+[fFdD]?"
        r"|0[xX][0-9a-fA-F_]+[uU]?[lL]?|0[bB][01_]+[uU]?[lL]?"
        r"|(?:[0-9][0-9_]*(?:\.[0-9][0-9_]*)?|\.[0-9][0-9_]*)"
        r"(?:[eE][+-]?[0-9][0-9_]*)?[fFdD]?[uU]?[lL]?)"
    )
    operators = set("+-*/%=!<>&|^~?:.@")

    def word_char(char):
        return char.isalnum() or char in "_$" or unicodedata.category(char).startswith("M")

    def comment_end(start):
        if text.startswith("//", start):
            end = start + 2
            while end < length and text[end] not in "\r\n":
                end += 1
            return end
        depth, end = 1, start + 2
        while end < length:
            if kotlin and text.startswith("/*", end):
                depth += 1
                end += 2
            elif text.startswith("*/", end):
                depth -= 1
                end += 2
                if depth == 0:
                    return end
            else:
                end += 1
        raise ValueError("Unclosed comment")

    def template_end(start):
        depth, pos = 1, start
        while pos < length:
            if text.startswith(("//", "/*"), pos):
                pos = comment_end(pos)
            elif text[pos] in "\"'`":
                pos = literal_end(pos)
            elif text[pos] == "{":
                depth += 1
                pos += 1
            elif text[pos] == "}":
                depth -= 1
                pos += 1
                if depth == 0:
                    return pos
            else:
                pos += 1
        raise ValueError("Unclosed template")

    def literal_end(start):
        quote = text[start]
        triple = quote == '"' and text.startswith('"""', start)
        delimiter = '"""' if triple else quote
        pos = start + len(delimiter)
        while pos < length:
            if text.startswith(delimiter, pos):
                return pos + len(delimiter)
            if quote != "`" and not (kotlin and triple) and text[pos] == "\\":
                pos += 2
            elif kotlin and quote == '"' and text.startswith("${", pos):
                pos = template_end(pos + 2)
            elif not triple and text[pos] in "\r\n":
                raise ValueError("Newline in single-line literal")
            else:
                pos += 1
        raise ValueError("Unclosed literal")

    # Literal tuples keep embedded whitespace/newlines out of line cleanup.
    lines, line = [], []

    def emit(item):
        if item in ("\n", "\r"):
            finish_line()
        else:
            line.append(item)

    def finish_line():
        while line and line[-1] in (" ", "\t", "\r"):
            line.pop()
        if line:
            lines.append(tuple(line))
        line.clear()

    try:
        pos = 0
        while pos < length:
            if text.startswith(("//", "/*"), pos):
                end = comment_end(pos)
                # Each lexeme is emitted separately; removing a comment never
                # joins identifiers or operators across this boundary.
                for _ in re.finditer(r"\r\n?|\n", text[pos:end]):
                    emit("\n")
                pos = end
            elif text[pos] in "\"'`":
                end = literal_end(pos)
                emit(("literal", text[pos:end]))
                pos = end
            elif text[pos] in " \t\f":
                pos += 1
            elif text[pos] in "\r\n":
                emit(text[pos])
                pos += 1
            elif match := number.match(text, pos):
                if match.end() < length and word_char(text[match.end()]):
                    raise ValueError("Unrecognized numeric literal")
                if not kotlin and text[match.end():match.end() + 1] == ".":
                    # Java permits 1.e2 and 1.f, unlike Kotlin. Do not split
                    # unsupported trailing-dot literals into separate tokens.
                    raise ValueError("Unsupported Java trailing-dot number")
                emit(("code", match.group()))
                pos = match.end()
            elif word_char(text[pos]):
                end = pos + 1
                while end < length and word_char(text[end]):
                    end += 1
                word = text[pos:end]
                if kotlin and end < length and (
                    (word == "as" and text[end] == "?") or (
                        word in {"return", "break", "continue", "this", "super"}
                        and text[end] == "@"
                    )
                ):
                    end += 1
                emit(("code", text[pos:end]))
                pos = end
            elif kotlin and text.startswith(("!in", "!is"), pos) and (
                pos + 3 == length or not word_char(text[pos + 3])
            ):
                emit(("code", text[pos:pos + 3]))
                pos += 3
            elif text[pos] in operators:
                end = pos + 1
                while end < length and text[end] in operators and not (
                    text.startswith(("//", "/*"), end)
                ):
                    end += 1
                # Grouping adjacent operators conservatively also distinguishes
                # uncommon sequences; x++ and x+/**/+ must never compare equal.
                emit(("code", text[pos:end]))
                pos = end
            elif text[pos] in "{}[]();,":
                emit(("code", text[pos]))
                pos += 1
            else:
                raise ValueError("Unrecognized source character")
        finish_line()
    except (ValueError, RecursionError):
        return ("bytes", data)
    return ("source", tuple(lines))


class Git:
    def __init__(self, root):
        self.root = Path(root)

    def run(self, *args):
        result = subprocess.run(
            ["git", *args], cwd=self.root, capture_output=True, check=False,
        )
        if result.returncode:
            raise GateError(f"git {args[0]} failed: {result.stderr.decode('utf-8', errors='replace')}")
        return result.stdout

    def commit(self, ref):
        return self.run("rev-parse", "--verify", f"{ref}^{{commit}}").decode().strip()

    def is_ancestor(self, before, after):
        result = subprocess.run(
            ["git", "merge-base", "--is-ancestor", before, after],
            cwd=self.root, capture_output=True, check=False,
        )
        if result.returncode not in (0, 1):
            raise GateError("Could not establish Git ancestry")
        return result.returncode == 0

    def tree(self, ref):
        entries = {}
        for entry in self.run("ls-tree", "-r", "-z", ref).split(b"\0"):
            if entry:
                header, path = entry.split(b"\t", 1)
                name = path.decode("utf-8")
                if is_android_input(name):
                    entries[name] = tuple(header.decode("ascii").split())
        return entries


def meaningful_changes(git, before, after):
    old, new = git.tree(before), git.tree(after)
    changed = []
    for path in sorted(old.keys() | new.keys()):
        a, b = old.get(path), new.get(path)
        if a == b:
            continue
        if a and b and a[:2] == b[:2] and a[0] in {"100644", "100755"}:
            if normalized_source(path, git.run("cat-file", "blob", a[2])) == normalized_source(
                path, git.run("cat-file", "blob", b[2]),
            ):
                continue
        changed.append(path)
    return changed


def published_baseline(release):
    """The rolling tag target is stale; only completed release notes identify it."""
    if release.get("tag_name") != "dev" or release.get("draft") is not False or (
        release.get("prerelease") is not True
    ):
        raise GateError("Expected the published dev prerelease")
    body = release.get("body")
    if not isinstance(body, str):
        raise GateError("dev release notes are missing")
    commits = re.findall(r"^Commit:[ \t]*(.*)$", body, re.MULTILINE)
    builds = re.findall(r"^development-build:[ \t]*(.*)$", body, re.MULTILINE)
    if len(commits) != 1 or not re.fullmatch(r"[0-9a-f]{40}", commits[0].strip()):
        raise GateError("dev must identify exactly one full source Commit")
    if len(builds) != 1 or not re.fullmatch(r"[1-9][0-9]*", builds[0].strip()):
        raise GateError("dev must identify exactly one development-build")
    build = builds[0].strip()
    assets = release.get("assets")
    if not isinstance(assets, list) or any(not isinstance(asset, dict) for asset in assets):
        raise GateError("dev assets are missing")
    for name in (f"androidApp-release-{build}.apk", f"SHA256SUMS-{build}.txt"):
        matching = [asset for asset in assets if asset.get("name") == name]
        if len(matching) != 1 or matching[0].get("state") != "uploaded" or (
            type(matching[0].get("size")) is not int or matching[0]["size"] <= 0
        ):
            raise GateError(f"dev publication is incomplete: {name}")
    return commits[0].strip()


def load_published_baseline(repository):
    # A failed request is an error, never evidence that this is the first build.
    result = subprocess.run(
        ["gh", "api", f"repos/{repository}/releases/tags/dev"],
        capture_output=True, text=True, check=False,
    )
    if result.returncode:
        raise GateError(f"Cannot read the published dev release: {result.stderr.strip()}")
    try:
        release = json.loads(result.stdout)
        if not isinstance(release, dict):
            raise GateError("Invalid dev release response")
        return published_baseline(release)
    except (ValueError, TypeError, AttributeError) as exc:
        raise GateError("Invalid dev release metadata") from exc


@dataclass(frozen=True)
class Decision:
    should_publish: bool
    reason: str
    paths: tuple = ()


def decide(git, baseline, candidate, master):
    baseline, candidate, master = (git.commit(ref) for ref in (baseline, candidate, master))
    if not git.is_ancestor(baseline, candidate):
        return Decision(False, "Candidate predates or diverges from the published APK")
    if not git.is_ancestor(candidate, master):
        return Decision(False, "Candidate is not on current master")
    changes = meaningful_changes(git, baseline, candidate)
    if not changes:
        return Decision(False, "Android inputs match the already published APK")
    newer = meaningful_changes(git, candidate, master)
    if newer:
        return Decision(False, "Newer Android inputs are waiting on master", tuple(newer))
    return Decision(True, "Android inputs changed since the published APK", tuple(changes))


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repository", default=os.environ.get("GITHUB_REPOSITORY"), required=False)
    parser.add_argument("--candidate", default=os.environ.get("GITHUB_SHA"), required=False)
    args = parser.parse_args(argv)
    try:
        if not args.repository or not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", args.repository):
            raise GateError("A GitHub repository is required")
        if not args.candidate or not re.fullmatch(r"[0-9a-f]{40}", args.candidate):
            raise GateError("A full candidate SHA is required")
        git = Git(Path.cwd())
        git.run("fetch", "--no-tags", "origin", "refs/heads/master:refs/remotes/origin/master")
        baseline = load_published_baseline(args.repository)
        decision = decide(git, baseline, args.candidate, "origin/master")
        print(f"{decision.reason}. Published source: {baseline}; candidate: {args.candidate}")
        for path in decision.paths:
            print(f"  {path}")
        if output := os.environ.get("GITHUB_OUTPUT"):
            with open(output, "a", encoding="utf-8") as stream:
                stream.write(f"should_publish={str(decision.should_publish).lower()}\n")
        if summary := os.environ.get("GITHUB_STEP_SUMMARY"):
            with open(summary, "a", encoding="utf-8") as stream:
                stream.write(f"Android APK: **{'changed' if decision.should_publish else 'skipped'}**\n\n")
                stream.write(f"{decision.reason}.\n\nPublished source: `{baseline}`\n\nCandidate: `{args.candidate}`\n")
        return 0
    except (GateError, OSError, UnicodeError) as exc:
        print(f"Android release gate failed; publication is blocked: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())

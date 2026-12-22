#!/usr/bin/env python3
"""Unit tests for Open Music Guessr release SemVer calculation and Gradle/Fastlane bumping."""

from __future__ import annotations

import os
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from bump_version import (
    FDROID_CHANGELOG_MAX_CHARS,
    bump_all,
    format_fastlane_changelog,
    read_gradle_version,
)
from compute_next_version import compute_next_version
import generate_changelog

SAMPLE_BUILD_GRADLE_KTS = """\
android {
    namespace = "com.openmusicguessr.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.marcscodebase.openmusicguessr"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}
"""


class ComputeNextVersionTests(unittest.TestCase):
    def test_first_release_with_no_existing_tags(self) -> None:
        self.assertEqual(compute_next_version([], "release", "PATCH").tag, "v0.0.1")
        self.assertEqual(compute_next_version([], "release", "MINOR").tag, "v0.1.0")
        self.assertEqual(compute_next_version([], "release", "MAJOR").tag, "v1.0.0")
        self.assertEqual(compute_next_version([], "pre-release", "PATCH").tag, "v0.0.1-beta.1")
        self.assertEqual(compute_next_version([], "pre-release", "MINOR").tag, "v0.1.0-beta.1")
        self.assertEqual(compute_next_version([], "pre-release", "MAJOR").tag, "v1.0.0-beta.1")

    def test_bumps_from_stable_tag(self) -> None:
        tags = ["v0.1.0", "v0.2.0"]
        self.assertEqual(compute_next_version(tags, "release", "PATCH").tag, "v0.2.1")
        self.assertEqual(compute_next_version(tags, "release", "MINOR").tag, "v0.3.0")
        self.assertEqual(compute_next_version(tags, "release", "MAJOR").tag, "v1.0.0")
        self.assertEqual(compute_next_version(tags, "pre-release", "PATCH").tag, "v0.2.1-beta.1")
        self.assertEqual(compute_next_version(tags, "pre-release", "MINOR").tag, "v0.3.0-beta.1")
        self.assertEqual(compute_next_version(tags, "pre-release", "MAJOR").tag, "v1.0.0-beta.1")

    def test_increments_existing_beta_series_and_promotes_to_stable(self) -> None:
        tags = ["v0.2.0", "v0.3.0-beta.1", "v0.3.0-beta.2"]
        self.assertEqual(compute_next_version(tags, "pre-release", "PATCH").tag, "v0.3.0-beta.3")
        self.assertEqual(compute_next_version(tags, "pre-release", "MINOR").tag, "v0.3.0-beta.3")
        self.assertEqual(compute_next_version(tags, "release", "MINOR").tag, "v0.3.0")
        self.assertEqual(compute_next_version(tags, "release", "PATCH").tag, "v0.2.1")
        self.assertEqual(compute_next_version(tags, "pre-release", "MAJOR").tag, "v1.0.0-beta.1")

    def test_pre_first_stable_never_downgrades_active_beta_series(self) -> None:
        tags = ["v0.1.0-beta.1"]
        self.assertEqual(compute_next_version(tags, "pre-release", "PATCH").tag, "v0.1.0-beta.2")
        self.assertEqual(compute_next_version(tags, "pre-release", "MINOR").tag, "v0.1.0-beta.2")
        self.assertEqual(compute_next_version(tags, "pre-release", "MAJOR").tag, "v1.0.0-beta.1")
        self.assertEqual(compute_next_version(tags, "release", "PATCH").tag, "v0.1.0")
        self.assertEqual(compute_next_version(tags, "release", "MINOR").tag, "v0.1.0")
        self.assertEqual(compute_next_version(tags, "release", "MAJOR").tag, "v1.0.0")

    def test_handles_double_digit_beta_numbers(self) -> None:
        tags = ["v0.2.0", "v0.3.0-beta.2", "v0.3.0-beta.10"]
        self.assertEqual(compute_next_version(tags, "pre-release", "MINOR").tag, "v0.3.0-beta.11")

    def test_ignores_non_semver_tags(self) -> None:
        tags = ["latest", "backup-2026", "v0.2.0"]
        self.assertEqual(compute_next_version(tags, "release", "PATCH").tag, "v0.2.1")


class BumpVersionTests(unittest.TestCase):
    def _make_repo(self) -> tempfile.TemporaryDirectory:
        tmp = tempfile.TemporaryDirectory()
        root = Path(tmp.name)
        (root / "app").mkdir(parents=True)
        (root / "app/build.gradle.kts").write_text(SAMPLE_BUILD_GRADLE_KTS, encoding="utf-8")
        return tmp

    def test_prerelease_bumps_gradle_without_creating_fastlane_changelog(self) -> None:
        with self._make_repo() as tmp_dir:
            root = Path(tmp_dir)
            result = bump_all(root, "0.3.0-beta.1", is_prerelease=True)

            self.assertEqual(result["version_code"], 3)
            self.assertEqual(result["version_name"], "0.3.0-beta.1")
            self.assertEqual(result["fastlane_changelog"], "")

            code, name = read_gradle_version((root / "app/build.gradle.kts").read_text(encoding="utf-8"))
            self.assertEqual(code, 3)
            self.assertEqual(name, "0.3.0-beta.1")
            self.assertFalse(
                (root / "fastlane/metadata/android/en-US/changelogs/3.txt").exists()
            )

    def test_stable_release_bumps_gradle_and_generates_fastlane_changelog(self) -> None:
        with self._make_repo() as tmp_dir:
            root = Path(tmp_dir)
            commits = [
                "chore(release): bump version to v0.3.0-beta.1",
                "feat(scanner): add Hitster QR resolver fallback (#10)",
                "fix(player): keep lockscreen metadata spoiler-free (#8)",
                "chore(ci): rename workflows",
            ]
            result = bump_all(
                root,
                "0.3.0",
                is_prerelease=False,
                min_version_code=4,
                commit_subjects=commits,
            )

            self.assertEqual(result["version_code"], 5)
            self.assertEqual(result["version_name"], "0.3.0")
            self.assertEqual(
                result["fastlane_changelog"],
                "fastlane/metadata/android/en-US/changelogs/5.txt",
            )

            changelog = (root / "fastlane/metadata/android/en-US/changelogs/5.txt").read_text(
                encoding="utf-8"
            )
            self.assertLessEqual(len(changelog), FDROID_CHANGELOG_MAX_CHARS)
            self.assertIn("scanner: Add Hitster QR resolver fallback", changelog)
            self.assertIn("player: Keep lockscreen metadata spoiler-free", changelog)
            self.assertNotIn("bump version", changelog)
            self.assertNotIn("(#10)", changelog)

    def test_preserves_existing_handwritten_fastlane_changelog(self) -> None:
        with self._make_repo() as tmp_dir:
            root = Path(tmp_dir)
            cl_dir = root / "fastlane/metadata/android/en-US/changelogs"
            cl_dir.mkdir(parents=True)
            custom = "- Hand-written release notes for v0.3.0\n"
            (cl_dir / "3.txt").write_text(custom, encoding="utf-8")

            result = bump_all(root, "0.3.0", is_prerelease=False, commit_subjects=[])
            self.assertEqual(result["version_code"], 3)
            self.assertEqual((cl_dir / "3.txt").read_text(encoding="utf-8"), custom)

    def test_rejects_existing_fastlane_changelog_over_500_chars(self) -> None:
        with self._make_repo() as tmp_dir:
            root = Path(tmp_dir)
            cl_dir = root / "fastlane/metadata/android/en-US/changelogs"
            cl_dir.mkdir(parents=True)
            (cl_dir / "3.txt").write_text("x" * 501, encoding="utf-8")

            with self.assertRaises(RuntimeError):
                bump_all(root, "0.3.0", is_prerelease=False, commit_subjects=[])

    def test_fastlane_changelog_respects_500_char_limit_with_many_commits(self) -> None:
        commits = [
            f"feat(module{i}): add a relatively long feature description number {i} for testing"
            for i in range(20)
        ]
        rendered = format_fastlane_changelog(commits, "0.3.0")
        self.assertLessEqual(len(rendered), FDROID_CHANGELOG_MAX_CHARS)
        self.assertTrue(rendered.startswith("- module0:"))

    def test_fastlane_changelog_fallback_when_no_user_commits(self) -> None:
        rendered = format_fastlane_changelog(
            ["chore(ci): update workflow", "chore(release): bump version to v0.3.0-beta.1"],
            "0.3.0",
        )
        self.assertEqual(rendered, "Open Music Guessr 0.3.0 release.\n")


class GenerateChangelogTests(unittest.TestCase):
    def test_semver_sort_key_orders_prerelease_before_stable(self) -> None:
        beta2 = generate_changelog.semver_sort_key("v0.2.0-beta.2")
        beta10 = generate_changelog.semver_sort_key("v0.2.0-beta.10")
        stable = generate_changelog.semver_sort_key("v0.2.0")
        self.assertIsNotNone(beta2)
        self.assertIsNotNone(beta10)
        self.assertIsNotNone(stable)
        self.assertLess(beta2, beta10)
        self.assertLess(beta10, stable)
        self.assertIsNone(generate_changelog.semver_sort_key("not-a-version"))

    def test_generates_grouped_markdown_and_skips_release_bump(self) -> None:
        sample_log = "\n".join(
            [
                "aaa1111\x1fchore(release): bump version to v0.2.0",
                "bbb2222\x1ffeat(scanner)!: replace QR parser contract",
                "ccc3333\x1ffeat(player): add flip-to-play detection",
                "ddd4444\x1ffix(wireguard): close tunnel on network loss",
                "eee5555\x1fchore(ci): tighten permissions",
                "fff6666\x1fnon-conventional note",
            ]
        )
        with tempfile.TemporaryDirectory() as tmp_dir:
            out_file = Path(tmp_dir) / "notes.md"
            with mock.patch.object(
                generate_changelog, "find_previous_semver_tag", return_value="v0.1.0"
            ), mock.patch.object(
                generate_changelog, "run_git", return_value=sample_log
            ), mock.patch.dict(
                os.environ, {"GITHUB_REPOSITORY": "marcscodebase/open-music-guessr"}
            ), mock.patch.object(
                sys, "argv", ["generate_changelog.py", "v0.2.0", str(out_file)]
            ):
                rc = generate_changelog.main()

            self.assertEqual(rc, 0)
            content = out_file.read_text(encoding="utf-8")
            self.assertIn("## What's Changed since `v0.1.0`", content)
            self.assertIn("### Breaking Changes", content)
            self.assertIn("### Features", content)
            self.assertIn("### Bug Fixes", content)
            self.assertIn("### Build, CI & Maintenance", content)
            self.assertIn("### Other Changes", content)
            self.assertNotIn("bump version to v0.2.0", content)
            self.assertIn("https://github.com/marcscodebase/open-music-guessr/compare/v0.1.0...v0.2.0", content)

    def test_stable_release_ignores_prerelease_tags_for_previous_tag(self) -> None:
        with mock.patch.object(
            generate_changelog,
            "run_git",
            return_value="v0.1.0\nv0.2.0-beta.1\nv0.2.0-beta.2\n",
        ):
            self.assertEqual(generate_changelog.find_previous_semver_tag("v0.2.0"), "v0.1.0")
            self.assertEqual(
                generate_changelog.find_previous_semver_tag("v0.2.0-beta.3"), "v0.2.0-beta.2"
            )

    def test_rejects_invalid_semver_tag(self) -> None:
        with mock.patch.object(sys, "argv", ["generate_changelog.py", "bad-tag"]):
            self.assertEqual(generate_changelog.main(), 1)


if __name__ == "__main__":
    unittest.main()

#!/usr/bin/env python3
"""Static release-policy regression checks; not a substitute for a live publish test."""
from pathlib import Path
import unittest


WORKFLOW = Path(__file__).resolve().parents[1] / ".github/workflows/maven.yml"


class ImmutableReleaseWorkflowTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.workflow = WORKFLOW.read_text(encoding="utf-8")
        cls.publish = cls.workflow.split("- name: Publish raw JAR release asset", 1)[1]

    def test_exact_version_marker_or_existing_explicit_routes(self):
        expected = "        if: >-\n          (github.event_name == 'workflow_dispatch' &&\n           github.ref_name == github.event.repository.default_branch) ||\n          (github.event_name == 'push' && startsWith(github.ref, 'refs/tags/v')) ||\n          (github.event_name == 'push' && github.ref == 'refs/heads/master' &&\n           contains(github.event.head_commit.message, '[release-danktech2-1.1.05]'))\n"
        self.assertEqual(expected, self.publish[self.publish.index("        if: >-"):self.publish.index("        env:")])
        self.assertIn("git log -1 --format=%B | grep -Fq '[release-danktech2-1.1.05]'", self.publish)
        self.assertIn("test \"$LEGACY_VERSION\" = '1.1.05'", self.publish)
        self.assertEqual(2, self.publish.count('test "$(gh api "repos/$GITHUB_REPOSITORY/git/ref/heads/master" --jq \'.object.sha\')" = "$GITHUB_SHA"'))
        self.assertIn("elif ! grep -Fq 'HTTP 404'", self.publish)
        self.assertIn('gh api --method POST "repos/$GITHUB_REPOSITORY/git/refs" -f "ref=refs/tags/$TAG" -f "sha=$GITHUB_SHA"', self.publish)
        self.assertIn('gh release create "$TAG" "$JAR" --verify-tag', self.publish)
        self.assertIn('cmp "$JAR" "verified-release/$OUTPUT_NAME"', self.publish)
        self.assertNotIn("gh release edit", self.publish)

    def test_default_branch_push_never_publishes(self):
        self.assertIn("github.event_name == 'workflow_dispatch' &&", self.publish)
        self.assertIn("github.ref_name == github.event.repository.default_branch", self.publish)
        self.assertIn("github.event_name == 'push' && startsWith(github.ref, 'refs/tags/v')", self.publish)
        self.assertNotIn("github.ref_name == github.event.repository.default_branch\n", self.publish.split("env:", 1)[0])

    def test_existing_release_is_read_only(self):
        self.assertIn('gh release view "$TAG"', self.publish)
        self.assertIn('gh release download "$TAG"', self.publish)
        self.assertIn('test -s "$EXISTING"', self.publish)
        self.assertIn('cmp -s "$JAR" "$EXISTING"', self.publish)
        self.assertNotIn("--clobber", self.publish)
        self.assertNotIn("gh release upload", self.publish)
        self.assertIn("refusing overwrite", self.publish)

    def test_only_missing_release_can_be_created(self):
        self.assertIn('if gh release view "$TAG"', self.publish)
        self.assertIn('else\n            # Only create a missing tag', self.publish)
        self.assertIn('gh release create "$TAG" "$JAR" --verify-tag', self.publish)
        self.assertIn('"$TAG_SOURCE" != "$GITHUB_SHA"', self.publish)


    def test_native_numeric_proof_precedes_any_publication(self):
        setup = self.workflow.split("- name: Stage exact native numeric proof inputs", 1)[1]
        setup = setup.split("- name: Publish raw JAR release asset", 1)[0]
        self.assertIn("select(.id == 273", setup)
        self.assertIn("gh release download v4.1.83", setup)
        self.assertIn("sha256sum --check --strict", setup)
        self.assertIn("--numeric-preparation", setup)
        self.assertIn("--legacy-alias-restart --unreadable-item-restart --pending-migration-restart", setup)
        self.assertIn("for phase in first second pending-migration pending-migration-repeat pending-migration-cleared legacy-alias unreadable-item", setup)
        self.assertIn("pending evidence blocks dirty ordinary registry save", setup)
        self.assertIn("probe-result-pending-migration-cleared.txt", setup)
        self.assertIn('grep -Fxq "PASS $phase"', setup)
        self.assertIn("detached numeric pack 4 retains exact native bytes after restart", setup)
        self.assertIn("native memory refuses stale input and lost custody without compensation", setup)
        self.assertIn("native paired transaction publishes exact physical memory and disk images", setup)
        self.assertIn("native paired transaction refuses replay and retains receipt", setup)
        self.assertIn("for phase in second pending-migration-cleared legacy-alias", setup)
        self.assertIn("paired transaction physical and registered mirror retain exact native bytes after restart", setup)
        self.assertIn("probe-numeric-*.bin", setup)
        self.assertNotIn("continue-on-error", setup)

    def test_shell_continuations_have_exactly_one_backslash(self):
        # A doubled trailing slash becomes a literal argument, not a newline escape.
        for line in self.publish.splitlines():
            if line.endswith("\\"):
                self.assertFalse(line.endswith("\\\\"), "Invalid doubled shell line continuation")


if __name__ == "__main__":
    unittest.main()

import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path


SCRIPT = Path(__file__).with_name("consistency_sweep.py")


class ConsistencySweepTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.root = Path(self._tmp.name)

    def tearDown(self):
        self._tmp.cleanup()

    def write(self, relative_path, content):
        path = self.root / relative_path
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content, encoding="utf-8")
        return path

    def run_sweep(self, config):
        config_path = self.write("sweep.json", json.dumps(config))
        return self.run_with_config_path(config_path)

    def run_with_config_path(self, config_path):
        return subprocess.run(
            [
                sys.executable,
                str(SCRIPT),
                "--root",
                str(self.root),
                "--config",
                str(config_path),
            ],
            text=True,
            capture_output=True,
            check=False,
        )

    def run_sweep_text(self, config_text):
        return self.run_with_config_path(self.write("sweep.json", config_text))

    def run_sweep_with_external_config(self, config):
        descriptor, name = tempfile.mkstemp(
            prefix="consistency-sweep-",
            suffix=".json",
            dir="/private/tmp",
        )
        os.close(descriptor)
        config_path = Path(name)
        config_path.write_text(json.dumps(config), encoding="utf-8")
        try:
            return subprocess.run(
                [
                    sys.executable,
                    str(SCRIPT),
                    "--root",
                    str(self.root),
                    "--config",
                    str(config_path),
                ],
                text=True,
                capture_output=True,
                check=False,
            )
        finally:
            config_path.unlink(missing_ok=True)

    def test_forbid_check_passes_when_pattern_is_absent(self):
        self.write("docs/contracts/current.md", "NewStore is the active contract.\n")

        result = self.run_sweep(
            {
                "include": ["docs/**/*.md"],
                "text_checks": [
                    {
                        "id": "no-old-contract",
                        "kind": "forbid",
                        "pattern": "OldStore",
                        "globs": ["docs/**/*.md"],
                    }
                ],
            }
        )

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("[PASS] no-old-contract", result.stdout)
        self.assertIn("SUMMARY pass=1 fail=0", result.stdout)

    def test_forbid_check_reports_the_matching_location(self):
        self.write(
            "docs/contracts/stale.md",
            "Current summary.\nOldStore is still active.\n",
        )

        result = self.run_sweep(
            {
                "include": ["docs/**/*.md"],
                "text_checks": [
                    {
                        "id": "no-old-contract",
                        "kind": "forbid",
                        "pattern": "OldStore",
                    }
                ],
            }
        )

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("[FAIL] no-old-contract", result.stdout)
        self.assertIn("docs/contracts/stale.md:2", result.stdout)
        self.assertIn("SUMMARY pass=0 fail=1", result.stdout)

    def test_require_check_fails_below_the_minimum(self):
        self.write("docs/contracts/current.md", "NewStore is active.\n")

        result = self.run_sweep(
            {
                "include": ["docs/**/*.md"],
                "text_checks": [
                    {
                        "id": "new-contract-repeated",
                        "kind": "require",
                        "pattern": "NewStore",
                        "min_count": 2,
                    }
                ],
            }
        )

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("[FAIL] new-contract-repeated expected>=2 actual=1", result.stdout)

    def test_exact_check_fails_when_the_count_differs(self):
        self.write("docs/contracts/current.md", "four ports\n")

        result = self.run_sweep(
            {
                "include": ["docs/**/*.md"],
                "text_checks": [
                    {
                        "id": "cardinality-is-consistent",
                        "kind": "exact",
                        "pattern": "four ports",
                        "count": 2,
                    }
                ],
            }
        )

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn(
            "[FAIL] cardinality-is-consistent expected=2 actual=1",
            result.stdout,
        )

    def test_required_path_check_fails_when_acceptance_is_missing(self):
        self.write("acceptance/unrelated.md", "unrelated\n")

        result = self.run_sweep(
            {
                "include": ["**/*.md"],
                "required_paths": [
                    {
                        "id": "task-acceptance-present",
                        "glob": "acceptance/*task*.md",
                        "min_count": 1,
                    }
                ],
            }
        )

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn(
            "[FAIL] task-acceptance-present expected>=1 actual=0",
            result.stdout,
        )

    def test_javadoc_check_reports_duplicate_tag_keys_in_one_block(self):
        self.write(
            "src/main/Contract.java",
            """\
class Contract {
    /**
     * @param value first
     * @param value duplicate
     * @throws IOException first
     * @exception IOException duplicate
     * @return first
     * @return duplicate
     * @see Target first
     * @see Target duplicate
     */
    void call() {}
}
""",
        )

        result = self.run_sweep(
            {
                "include": ["src/**/*.java"],
                "javadoc_duplicate_tags": {
                    "id": "unique-javadoc-tags",
                    "globs": ["src/**/*.java"],
                },
            }
        )

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("[FAIL] unique-javadoc-tags duplicates=4", result.stdout)
        self.assertIn("@param value", result.stdout)
        self.assertIn("@throws IOException", result.stdout)
        self.assertIn("@return", result.stdout)
        self.assertIn("@see Target", result.stdout)

    def test_global_excludes_apply_to_every_check_type(self):
        self.write("docs/current.md", "NewStore\n")
        self.write("history/stale.md", "OldStore\nNewStore\n")
        self.write(".git/stale.md", "OldStore\n")
        self.write(
            "build/Generated.java",
            "/**\n * @return first\n * @return duplicate\n */\nclass Generated {}\n",
        )
        self.write("acceptance/current/task-current.md", "accepted\n")
        self.write("acceptance/history/task-old.md", "historical\n")

        result = self.run_sweep(
            {
                "include": ["**/*.md", "**/*.java"],
                "exclude": [
                    ".git/**",
                    "build/**",
                    "history/**",
                    "acceptance/history/**",
                ],
                "text_checks": [
                    {
                        "id": "no-old-contract",
                        "kind": "forbid",
                        "pattern": "OldStore",
                        "globs": ["**/*.md"],
                    },
                    {
                        "id": "one-current-contract",
                        "kind": "exact",
                        "pattern": "NewStore",
                        "count": 1,
                        "globs": ["**/*.md"],
                    },
                ],
                "required_paths": [
                    {
                        "id": "one-current-acceptance",
                        "glob": "acceptance/**/*.md",
                        "min_count": 1,
                    }
                ],
                "javadoc_duplicate_tags": {
                    "id": "unique-javadoc-tags",
                    "globs": ["**/*.java"],
                },
            }
        )

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn("[PASS] one-current-acceptance paths=1", result.stdout)
        self.assertIn("SUMMARY pass=4 fail=0", result.stdout)

    def test_check_ids_must_be_present_nonblank_and_unique(self):
        scenarios = {
            "missing": {
                "text_checks": [
                    {"kind": "forbid", "pattern": "OldStore"},
                ]
            },
            "blank": {
                "required_paths": [
                    {"id": "  ", "glob": "acceptance/*.md"},
                ]
            },
            "duplicate": {
                "text_checks": [
                    {
                        "id": "same-id",
                        "kind": "forbid",
                        "pattern": "OldStore",
                    }
                ],
                "javadoc_duplicate_tags": {
                    "id": "same-id",
                    "globs": ["**/*.java"],
                },
            },
        }

        for name, config in scenarios.items():
            with self.subTest(name=name):
                result = self.run_sweep(config)
                self.assertEqual(2, result.returncode, result.stdout + result.stderr)
                self.assertIn("ERROR", result.stderr)

    def test_scan_globs_must_be_relative_and_stay_below_root(self):
        scenarios = {
            "absolute-include": {"include": ["/tmp/**/*.md"]},
            "parent-exclude": {"exclude": ["../history/**"]},
            "absolute-check-glob": {
                "text_checks": [
                    {
                        "id": "safe-scan",
                        "kind": "forbid",
                        "pattern": "OldStore",
                        "globs": ["/tmp/**/*.md"],
                    }
                ]
            },
            "parent-required-path": {
                "required_paths": [
                    {
                        "id": "safe-path",
                        "glob": "../acceptance/*.md",
                    }
                ]
            },
        }

        for name, config in scenarios.items():
            with self.subTest(name=name):
                result = self.run_sweep(config)
                self.assertEqual(2, result.returncode, result.stdout + result.stderr)
                self.assertIn("unsafe glob", result.stderr)

    def test_config_may_live_outside_the_scan_root(self):
        self.write("docs/current.md", "NewStore\n")

        result = self.run_sweep_with_external_config(
            {
                "include": ["docs/*.md"],
                "text_checks": [
                    {
                        "id": "new-contract-present",
                        "kind": "require",
                        "pattern": "NewStore",
                    }
                ],
            }
        )

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn("[PASS] new-contract-present", result.stdout)

    def test_invalid_configuration_returns_exit_code_two(self):
        cases = {
            "malformed-json": self.run_sweep_text("{not-json"),
            "unknown-kind": self.run_sweep(
                {
                    "text_checks": [
                        {
                            "id": "unknown-kind",
                            "kind": "sometimes",
                            "pattern": "term",
                        }
                    ]
                }
            ),
            "invalid-regex": self.run_sweep(
                {
                    "text_checks": [
                        {
                            "id": "invalid-regex",
                            "kind": "forbid",
                            "pattern": "(",
                        }
                    ]
                }
            ),
        }

        for name, result in cases.items():
            with self.subTest(name=name):
                self.assertEqual(2, result.returncode, result.stdout + result.stderr)
                self.assertIn("ERROR", result.stderr)

    def test_configuration_root_must_be_an_object(self):
        result = self.run_sweep_text("[]")

        self.assertEqual(2, result.returncode, result.stdout + result.stderr)
        self.assertIn("config root must be an object", result.stderr)

    def test_check_shapes_patterns_and_counts_are_validated(self):
        scenarios = {
            "text-checks-not-list": {"text_checks": {}},
            "required-paths-not-list": {"required_paths": "acceptance/*.md"},
            "javadoc-not-object": {"javadoc_duplicate_tags": []},
            "pattern-not-string": {
                "text_checks": [
                    {
                        "id": "bad-pattern",
                        "kind": "forbid",
                        "pattern": 7,
                    }
                ]
            },
            "negative-minimum": {
                "text_checks": [
                    {
                        "id": "bad-minimum",
                        "kind": "require",
                        "pattern": "term",
                        "min_count": -1,
                    }
                ]
            },
            "boolean-exact-count": {
                "text_checks": [
                    {
                        "id": "bad-count",
                        "kind": "exact",
                        "pattern": "term",
                        "count": True,
                    }
                ]
            },
        }

        for name, config in scenarios.items():
            with self.subTest(name=name):
                result = self.run_sweep(config)
                self.assertEqual(2, result.returncode, result.stdout + result.stderr)
                self.assertIn("ERROR", result.stderr)

    def test_identical_tags_in_separate_javadoc_blocks_are_allowed(self):
        self.write(
            "src/main/Contract.java",
            """\
class Contract {
    /** @return first */
    Object first() { return null; }

    /** @return second */
    Object second() { return null; }
}
""",
        )

        result = self.run_sweep(
            {
                "include": ["src/**/*.java"],
                "javadoc_duplicate_tags": {
                    "id": "unique-javadoc-tags",
                    "globs": ["src/**/*.java"],
                },
            }
        )

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn("[PASS] unique-javadoc-tags duplicates=0", result.stdout)

    def test_scan_does_not_modify_the_root(self):
        self.write("docs/current.md", "NewStore\n")
        before = {
            path.relative_to(self.root).as_posix(): (
                path.read_bytes(),
                path.stat().st_mode,
                path.stat().st_mtime_ns,
            )
            for path in self.root.rglob("*")
            if path.is_file()
        }

        result = self.run_sweep_with_external_config(
            {
                "include": ["docs/*.md"],
                "text_checks": [
                    {
                        "id": "new-contract-present",
                        "kind": "require",
                        "pattern": "NewStore",
                    }
                ],
            }
        )

        after = {
            path.relative_to(self.root).as_posix(): (
                path.read_bytes(),
                path.stat().st_mode,
                path.stat().st_mtime_ns,
            )
            for path in self.root.rglob("*")
            if path.is_file()
        }
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(before, after)


if __name__ == "__main__":
    unittest.main()

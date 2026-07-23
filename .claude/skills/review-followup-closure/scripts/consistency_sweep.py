#!/usr/bin/env python3
"""Run deterministic, read-only consistency checks declared in JSON."""

import argparse
import json
import re
import sys
from pathlib import Path, PurePosixPath


class ConfigError(ValueError):
    pass


def matches_any(relative_path, globs):
    path = PurePosixPath(relative_path)
    return any(path.match(pattern) for pattern in globs)


def load_config(path):
    try:
        config = json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as error:
        raise ConfigError(f"cannot read config: {error}") from error
    if not isinstance(config, dict):
        raise ConfigError("config root must be an object")
    return config


def selected_files(root, globs, excludes):
    return [
        path
        for path in sorted(root.rglob("*"))
        if path.is_file()
        and matches_any(path.relative_to(root).as_posix(), globs)
        and not matches_any(path.relative_to(root).as_posix(), excludes)
    ]


def find_matches(root, files, pattern):
    locations = []
    for path in files:
        text = path.read_text(encoding="utf-8")
        for match in pattern.finditer(text):
            line = text.count("\n", 0, match.start()) + 1
            locations.append(f"{path.relative_to(root).as_posix()}:{line}")
    return locations


def javadoc_tag_key(line):
    tag = line.strip()
    if tag.startswith("*"):
        tag = tag[1:].strip()
    patterns = (
        (r"@param\s+(\S+)", lambda value: f"@param {value}"),
        (
            r"@(?:throws|exception)\s+(\S+)",
            lambda value: f"@throws {value}",
        ),
        (r"@return\b", lambda _: "@return"),
        (r"@see\s+(\S+)", lambda value: f"@see {value}"),
    )
    for pattern, normalize in patterns:
        match = re.match(pattern, tag)
        if match:
            value = match.group(1) if match.lastindex else ""
            return normalize(value)
    return None


def find_duplicate_javadoc_tags(root, files):
    duplicates = []
    for path in files:
        text = path.read_text(encoding="utf-8")
        for block in re.finditer(r"/\*\*(.*?)\*/", text, re.DOTALL):
            seen = set()
            block_start_line = text.count("\n", 0, block.start()) + 1
            for offset, line in enumerate(block.group(1).splitlines()):
                key = javadoc_tag_key(line)
                if key is None:
                    continue
                line_number = block_start_line + offset
                if key in seen:
                    duplicates.append(
                        f"{path.relative_to(root).as_posix()}:{line_number} {key}"
                    )
                else:
                    seen.add(key)
    return duplicates


def require_check_list(config, name):
    checks = config.get(name, [])
    if not isinstance(checks, list):
        raise ConfigError(f"{name}: expected a list")
    if not all(isinstance(check, dict) for check in checks):
        raise ConfigError(f"{name}: every check must be an object")
    return checks


def require_nonnegative_integer(value, label):
    if isinstance(value, bool) or not isinstance(value, int) or value < 0:
        raise ConfigError(f"{label}: expected a nonnegative integer")


def validate_config_shape(config):
    text_checks = require_check_list(config, "text_checks")
    required_paths = require_check_list(config, "required_paths")
    javadoc_check = config.get("javadoc_duplicate_tags")
    if javadoc_check is not None and not isinstance(javadoc_check, dict):
        raise ConfigError("javadoc_duplicate_tags: expected an object")

    for check in text_checks:
        check_id = check.get("id", "text check")
        kind = check.get("kind")
        if kind not in {"forbid", "require", "exact"}:
            raise ConfigError(f"{check_id}: unsupported check kind")
        if not isinstance(check.get("pattern"), str):
            raise ConfigError(f"{check_id}: pattern must be a string")
        if kind == "require":
            require_nonnegative_integer(
                check.get("min_count", 1),
                f"{check_id}.min_count",
            )
        elif kind == "exact":
            require_nonnegative_integer(check.get("count"), f"{check_id}.count")

    for check in required_paths:
        require_nonnegative_integer(
            check.get("min_count", 1),
            f"{check.get('id', 'required path')}.min_count",
        )


def validate_check_ids(config):
    checks = list(config.get("text_checks", []))
    checks.extend(config.get("required_paths", []))
    javadoc_check = config.get("javadoc_duplicate_tags")
    if javadoc_check is not None:
        checks.append(javadoc_check)

    seen = set()
    for check in checks:
        check_id = check.get("id")
        if not isinstance(check_id, str) or not check_id.strip():
            raise ConfigError("every check must have a nonblank id")
        if check_id in seen:
            raise ConfigError(f"duplicate check id: {check_id}")
        seen.add(check_id)


def validate_glob(pattern, label):
    if not isinstance(pattern, str) or not pattern.strip():
        raise ConfigError(f"{label}: glob must be a nonblank string")
    path = PurePosixPath(pattern)
    if path.is_absolute() or ".." in path.parts:
        raise ConfigError(f"{label}: unsafe glob: {pattern}")


def validate_glob_list(patterns, label):
    if not isinstance(patterns, list) or not patterns:
        raise ConfigError(f"{label}: expected a nonempty glob list")
    for pattern in patterns:
        validate_glob(pattern, label)


def validate_globs(config):
    validate_glob_list(config.get("include", ["**/*"]), "include")
    excludes = config.get("exclude", [])
    if not isinstance(excludes, list):
        raise ConfigError("exclude: expected a glob list")
    for pattern in excludes:
        validate_glob(pattern, "exclude")
    for check in config.get("text_checks", []):
        if "globs" in check:
            validate_glob_list(check["globs"], f"{check.get('id', 'text check')}")
    for check in config.get("required_paths", []):
        validate_glob(check.get("glob"), f"{check.get('id', 'required path')}")
    javadoc_check = config.get("javadoc_duplicate_tags")
    if javadoc_check is not None and "globs" in javadoc_check:
        validate_glob_list(
            javadoc_check["globs"],
            f"{javadoc_check.get('id', 'Javadoc check')}",
        )


def run(root, config):
    validate_config_shape(config)
    validate_check_ids(config)
    validate_globs(config)
    include = config.get("include", ["**/*"])
    files = selected_files(root, include, config.get("exclude", []))
    passed = 0
    failed = 0

    for check in config.get("text_checks", []):
        check_id = check["id"]
        kind = check.get("kind")
        if kind not in {"forbid", "require", "exact"}:
            raise ConfigError(f"{check_id}: unsupported check kind")
        try:
            pattern = re.compile(check["pattern"], re.MULTILINE)
        except re.error as error:
            raise ConfigError(f"{check_id}: invalid regex: {error}") from error
        check_files = [
            path
            for path in files
            if matches_any(
                path.relative_to(root).as_posix(),
                check.get("globs", include),
            )
        ]
        locations = find_matches(root, check_files, pattern)
        match_count = len(locations)
        if kind == "forbid":
            expected = "=0"
            passed_check = match_count == 0
        elif kind == "require":
            minimum = check.get("min_count", 1)
            expected = f">={minimum}"
            passed_check = match_count >= minimum
        else:
            count = check["count"]
            expected = f"={count}"
            passed_check = match_count == count

        if passed_check:
            passed += 1
            print(f"[PASS] {check_id} matches={match_count}")
        else:
            failed += 1
            print(f"[FAIL] {check_id} expected{expected} actual={match_count}")
            for location in locations:
                print(f"  {location}")

    for check in config.get("required_paths", []):
        check_id = check["id"]
        matched_paths = [
            path.relative_to(root).as_posix()
            for path in files
            if matches_any(path.relative_to(root).as_posix(), [check["glob"]])
        ]
        minimum = check.get("min_count", 1)
        if len(matched_paths) >= minimum:
            passed += 1
            print(f"[PASS] {check_id} paths={len(matched_paths)}")
        else:
            failed += 1
            print(
                f"[FAIL] {check_id} expected>={minimum} "
                f"actual={len(matched_paths)}"
            )
            for path in matched_paths:
                print(f"  {path}")

    javadoc_check = config.get("javadoc_duplicate_tags")
    if javadoc_check is not None:
        check_id = javadoc_check["id"]
        javadoc_files = [
            path
            for path in files
            if matches_any(
                path.relative_to(root).as_posix(),
                javadoc_check.get("globs", ["**/*.java"]),
            )
        ]
        duplicates = find_duplicate_javadoc_tags(root, javadoc_files)
        if duplicates:
            failed += 1
            print(f"[FAIL] {check_id} duplicates={len(duplicates)}")
            for duplicate in duplicates:
                print(f"  {duplicate}")
        else:
            passed += 1
            print(f"[PASS] {check_id} duplicates=0")

    print(f"SUMMARY pass={passed} fail={failed}")
    return 1 if failed else 0


def parse_args(argv):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", required=True, type=Path)
    parser.add_argument("--config", required=True, type=Path)
    return parser.parse_args(argv)


def main(argv=None):
    args = parse_args(argv)
    try:
        root = args.root.resolve()
        if not root.is_dir():
            raise ConfigError(f"root is not a directory: {root}")
        config_path = args.config.resolve()
        if not config_path.is_file():
            raise ConfigError(f"config does not exist: {config_path}")
        return run(root, load_config(config_path))
    except (ConfigError, KeyError, OSError, UnicodeError) as error:
        print(f"ERROR {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())

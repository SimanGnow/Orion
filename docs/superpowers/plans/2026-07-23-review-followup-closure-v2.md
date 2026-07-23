# Review Follow-up Closure Skill V2 Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Strengthen the review-remediation skill with explicit propagation topology gates, acceptance traceability, and a tested read-only consistency scanner.

**Architecture:** Keep semantic closure decisions in `SKILL.md` and the ledger. Add a standard-library Python helper that executes caller-declared deterministic checks and reports evidence without changing files or deciding closure.

**Tech Stack:** Markdown skills, Python 3 standard library, `unittest`, JSON, ripgrep, skill-creator validator

**Required skills:** `@review-followup-closure`, `@skill-creator`, `@orion-refactor-workflow`

**Approved spec:** `docs/superpowers/specs/2026-07-23-review-followup-closure-v2-design.md`

---

## File Structure

- Modify `.claude/skills/review-followup-closure/SKILL.md`: add semantic hard gates and script invocation guidance.
- Modify `.claude/skills/review-followup-closure/references/closure-ledger-template.md`: capture topology, type relationships, acceptance, claims, and persisted evidence.
- Create `.claude/skills/review-followup-closure/scripts/consistency_sweep.py`: read-only deterministic evidence generator.
- Create `.claude/skills/review-followup-closure/scripts/test_consistency_sweep.py`: standard-library unit tests for the scanner.
- Create `docs/superpowers/validation/2026-07-23-review-followup-closure-v2-forward-test.md`: persisted prompt, result, and evaluation for behavioral skill verification.
- Keep `.claude/skills/review-followup-closure/agents/openai.yaml` unchanged: its trigger contract already covers this update.

Do not copy the complete canonical skill or ledger into this plan. The approved spec defines behavior; the files above remain the single implementation sources.

## Chunk 1: Scanner Contract and Tests

### Task 1: Add failing scanner tests

**Files:**

- Create: `.claude/skills/review-followup-closure/scripts/test_consistency_sweep.py`
- Test target: `.claude/skills/review-followup-closure/scripts/consistency_sweep.py`

- [x] **Step 1: Create temporary fixture helpers**

Use `tempfile.TemporaryDirectory`, `pathlib.Path`, and `subprocess.run`. Each test writes only below its temporary directory. The helper invokes:

```python
subprocess.run(
    [sys.executable, str(SCRIPT), "--root", str(root), "--config", str(config_path)],
    text=True,
    capture_output=True,
    check=False,
)
```

- [x] **Step 2: Cover successful text and path checks**

Create Markdown and Java fixtures plus a JSON config containing:

```json
{
  "include": ["**/*.md", "**/*.java"],
  "exclude": ["build/**"],
  "text_checks": [
    {"id": "no-old-contract", "kind": "forbid", "pattern": "OldStore", "globs": ["docs/**/*.md"]},
    {"id": "new-contract-present", "kind": "require", "pattern": "NewStore", "min_count": 1, "globs": ["docs/**/*.md"]},
    {"id": "four-spis-once", "kind": "exact", "pattern": "four SPIs", "count": 1, "globs": ["docs/**/*.md"]}
  ],
  "required_paths": [
    {"id": "acceptance-present", "glob": "acceptance/*task*.md", "min_count": 1}
  ],
  "javadoc_duplicate_tags": {"id": "unique-javadoc-tags", "globs": ["src/**/*.java"]}
}
```

Assert exit code 0 and one `PASS` line per check.

- [x] **Step 3: Cover deterministic failures**

Add tests that independently assert exit code 1 and location-bearing `FAIL` output for:

- a forbidden old term;
- a missing required term;
- an exact-count mismatch;
- a missing required path;
- duplicate `@param`, `@throws`, `@return`, and `@see` keys within one Javadoc block.

- [x] **Step 4: Cover stable check IDs**

Assert a missing ID, blank ID, or duplicate ID returns exit code 2.

- [x] **Step 5: Cover exclusions and Javadoc block boundaries**

Configure `.git/**`, `build/**`, and `history/**` exclusions. Assert excluded files do not affect global selection, per-check globs, required-path counts, or Javadoc checks. Assert identical tags in different Javadoc blocks are not duplicates.

- [x] **Step 6: Cover configuration boundaries and read-only behavior**

Assert malformed JSON, unknown check kinds, invalid regex, absolute scan globs, and `..` scan globs return exit code 2. Assert an external `/private/tmp` config is allowed because it is read as configuration and is never a scan target. Snapshot fixture paths and contents before/after a successful run and assert they are unchanged.

- [x] **Step 7: Run tests to verify the implementation is absent**

Run:

```bash
python3 .claude/skills/review-followup-closure/scripts/test_consistency_sweep.py -v
```

Expected: failure because `consistency_sweep.py` does not exist.

### Task 2: Implement the scanner

**Files:**

- Create: `.claude/skills/review-followup-closure/scripts/consistency_sweep.py`
- Test: `.claude/skills/review-followup-closure/scripts/test_consistency_sweep.py`

- [x] **Step 1: Implement validated CLI loading**

Use `argparse` with required `--root` and `--config`. Resolve both paths, reject a missing/non-directory root and a missing config. Permit a config below `/private/tmp` or any other readable location because it is not a scan target. Reject absolute or parent-traversing include, exclude, per-check, and required-path globs so selected files cannot escape the root.

- [x] **Step 2: Implement deterministic file selection**

Use `Path.rglob("*")`, include only regular files matching at least one configured include glob, and remove paths matching any exclude glob. Sort relative POSIX paths before scanning.

Validate that every text check, required-path check, and Javadoc check has a present, nonblank, globally unique stable `id`. Apply global excludes before per-check globs so excluded files cannot re-enter any text, path, or Javadoc check.

- [x] **Step 3: Implement text checks**

Compile every pattern with `re.MULTILINE`. Count `finditer` matches across files selected by each check's globs. Validate:

- `forbid`: expected count 0;
- `require`: expected count at least `min_count`, default 1;
- `exact`: expected count equal to `count`.

Print failure locations as `relative/path:line`.

- [x] **Step 4: Implement required-path checks**

Count sorted files matching each `glob`. Compare with `min_count`, default 1, and report matched paths when failing.

- [x] **Step 5: Implement duplicate Javadoc tag checks**

Extract each `/** ... */` block. Normalize keys as:

- `@param <name>`;
- `@throws <exception>` and `@exception <exception>` as the same throws key;
- `@return`;
- `@see <first target token>`.

Report the second and later occurrence of the same normalized key within a block.

- [x] **Step 6: Implement output and exit codes**

Print `[PASS] <id> ...` or `[FAIL] <id> ...` in configuration order, followed by `SUMMARY pass=<n> fail=<n>`. Return 0 when all checks pass, 1 for check failures, and 2 for configuration/runtime input errors.

- [x] **Step 7: Run focused tests**

Run:

```bash
python3 .claude/skills/review-followup-closure/scripts/test_consistency_sweep.py -v
```

Expected: all tests pass.

## Chunk 2: Skill and Ledger Gates

### Task 3: Strengthen the skill workflow

**Files:**

- Modify: `.claude/skills/review-followup-closure/SKILL.md`
- Reference: `docs/superpowers/specs/2026-07-23-review-followup-closure-v2-design.md`

- [x] **Step 1: Add a propagation-topology gate before editing**

Require the authority-to-derived chain and the four surface statuses from the approved spec. State that an unexplained `STALE` surface blocks closure.

- [x] **Step 2: Replace the loose propagation sweep with explicit checks**

Require whole-document scanning and an explicit type-model/prose comparison covering independent ports, parent/child relationships, replacement versus complement wording, deprecation/compatibility status, stale `@see` references, and duplicate `@param` / `@throws` / `@return` / `@see` tags. Also require acceptance trace, claim-to-proof calibration, and canonical-source duplication checks.

- [x] **Step 3: Document the scanner's role**

Reference `scripts/consistency_sweep.py`, describe its JSON-configured check types, require recording command/output in the ledger, and state that it provides evidence rather than a semantic verdict.

- [x] **Step 4: Extend adversarial verification and hard gates**

Add stale summaries, wrong parent/child wording, missing acceptance/index/hash, duplicate Javadocs, transient-only verification evidence, and duplicated authority to the falsification targets and closure gates.

- [x] **Step 5: Keep the skill concise**

Run:

```bash
wc -l .claude/skills/review-followup-closure/SKILL.md
rg -n "ProjectionCheckpointStore|CheckpointedProjectionStore|C3a|InvokerSameTransactionIT" \
  .claude/skills/review-followup-closure/SKILL.md \
  .claude/skills/review-followup-closure/references/closure-ledger-template.md \
  .claude/skills/review-followup-closure/scripts/consistency_sweep.py
```

Expected: `SKILL.md` is at most 220 lines, and no Orion/C3a-specific term is embedded in the generic skill, ledger, or production script. Generic `OldStore`/`NewStore` fixture terms are permitted only in tests.

### Task 4: Extend the closure ledger

**Files:**

- Modify: `.claude/skills/review-followup-closure/references/closure-ledger-template.md`

- [x] **Step 1: Add the propagation topology table**

Columns: `Surface`, `Authority/Derived`, `Expected term/role/count`, `Search/config check`, `Status`, `Evidence/reason`.

Require status to be exactly one of `CURRENT`, `HISTORICAL_WITH_FOLLOWUP`, `NOT_APPLICABLE`, or `STALE`.

- [x] **Step 2: Add contract and acceptance evidence**

Add sections for:

- intra-document headings/tables/redlines/tasks/diagrams/cross-references;
- declared relationship versus actual `extends`/`implements`;
- task acceptance, append-only follow-up, index/hash, and persisted verification;
- universal claim wording and its proof threshold.

- [x] **Step 3: Add scanner and duplication evidence**

Record the exact consistency-sweep command/result, unexplained failures, canonical source, duplicated derived surfaces, and synchronization disposition.

- [x] **Step 4: Preserve existing exact status semantics**

Verify:

```bash
rg -nF '`CLOSED`' .claude/skills/review-followup-closure/references/closure-ledger-template.md
rg -nF '`VERIFIED WITH APPROVED EXCEPTION`' .claude/skills/review-followup-closure/references/closure-ledger-template.md
rg -nF '`PARTIALLY CLOSED`' .claude/skills/review-followup-closure/references/closure-ledger-template.md
rg -nF '`DEFERRED`' .claude/skills/review-followup-closure/references/closure-ledger-template.md
rg -nF '`REJECTED`' .claude/skills/review-followup-closure/references/closure-ledger-template.md
rg -nF 'Do not report “all fixed”' .claude/skills/review-followup-closure/references/closure-ledger-template.md
```

Expected: all exact statuses and the prohibition against an “all fixed” summary remain present.

## Chunk 3: Validation and Forward Test

### Task 5: Validate the packaged skill

**Files:**

- Verify: `.claude/skills/review-followup-closure/`

- [x] **Step 1: Run the scanner test suite**

Run:

```bash
python3 .claude/skills/review-followup-closure/scripts/test_consistency_sweep.py -v
```

Expected: all tests pass.

- [x] **Step 2: Run skill-creator validation**

Run:

```bash
/private/tmp/orion-review-skill-validator/bin/python \
  /Users/simanone/.codex/skills/.system/skill-creator/scripts/quick_validate.py \
  .claude/skills/review-followup-closure
```

Expected: validation succeeds. If the temporary environment no longer exists, recreate it exactly with:

```bash
/Users/simanone/.cache/codex-runtimes/codex-primary-runtime/dependencies/python/bin/python3 \
  -m venv /private/tmp/orion-review-skill-validator
/private/tmp/orion-review-skill-validator/bin/python \
  -m pip install PyYAML==6.0.2
```

- [x] **Step 3: Inspect package residue and diff**

Run:

```bash
rg -n "TODO|placeholder|similar to" .claude/skills/review-followup-closure
git status --short
git diff --check
git diff --stat
```

Expected: no scaffold residue or whitespace errors; changed files match this plan.

### Task 6: Run a clean-context forward test

**Files:**

- Review target: commit `1a0ea8d`
- Skill under test: `.claude/skills/review-followup-closure/`

- [x] **Step 1: Dispatch a fresh reviewer**

Give the reviewer only:

- the original four-SPI single-contract synchronization claim;
- remediation commit `1a0ea8d`;
- the updated skill and ledger;
- instruction to inspect the repository and report exact closure status.

Do not provide the known stale file list or expected conclusion.

- [x] **Step 2: Evaluate forward-test behavior**

The skill passes only if the reviewer independently:

- builds a propagation topology;
- checks whole-document consistency;
- compares Java type relationships with prose;
- checks acceptance/index/persisted evidence;
- detects duplicate Javadoc tags;
- refuses an “all synchronized” conclusion when unexplained stale surfaces remain.

- [x] **Step 3: Record forward-test evidence**

Create `docs/superpowers/validation/2026-07-23-review-followup-closure-v2-forward-test.md`. Persist the exact reviewer prompt, remediation range, result summary, evaluation against every criterion above, and the exact consistency-sweep command/result. Do not treat chat-only evidence as sufficient.

### Task 7: Final self-review

**Files:**

- Review all files listed in this plan.

- [x] **Step 1: Confirm scope**

Run:

```bash
git status --short
git diff --name-only
```

Expected: only the approved skill v2 design, plan, skill, ledger, scanner, scanner tests, and forward-test validation record changed.

- [x] **Step 2: Re-review on two axes**

Standards: skill packaging, single source, generic scope, plan/spec agreement, and validation.

Spec: deterministic checks catch the targeted omission classes without deciding semantic closure or writing files.

- [x] **Step 3: Report exact result**

Report completed files, exact commands/results, forward-test findings, and any remaining acceptance or commit action. Do not create a commit unless explicitly authorized.

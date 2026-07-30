# SR-4d Mainline Reconciliation Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Reconcile the independently completed SR-4b-b stability gate with SR-4d's accepted history, then merge the complete 2.x retirement line into `main` without rewriting evidence.

**Architecture:** Merge `main` into the existing SR-4d branch to retain both histories, then make the acceptance index and 2.x execution plan describe one current state. SR-4b-b’s frozen `f3d3277` evidence remains the sole proof of its 5/5 gate; SR-4d’s `9ea44c9` evidence remains a separate later-source regression result.

**Tech Stack:** Git, Markdown, repository acceptance records, Python consistency sweep.

---

## File structure and responsibility map

| Area | Files | Responsibility |
| --- | --- | --- |
| Current execution state | `document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md` | Report all completed 2.x SR tasks and preserve historical task definitions. |
| Current acceptance index | `document/project-refactor-plan/acceptance/README.md` | Link the two independent evidence records and close cross-task baseline item 0 accurately. |
| SR-4b-b evidence | `document/project-refactor-plan/acceptance/2x-sr4b-a-terminal-manifest-baseline.md` | Preserve the frozen SHA, five runs, counts, and environment as the canonical stability proof. |
| SR-4d follow-up | `document/project-refactor-plan/acceptance/2x-sr4d-final-deprecation-retirement.md` | Append the P2 finding, root cause, remedy, and verification without rewriting the original acceptance. |
| Closure record | `docs/superpowers/validation/2026-07-30-sr-4d-mainline-reconciliation-closure-ledger.md` | Persist finding lifecycle, propagation topology, checks, and two-axis re-review. |

## Chunk 1: Merge, reconcile, verify, and close the P2 finding

### Task 1: Bring the independent SR-4b-b evidence into the SR-4d line

**Files:**
- Reference: `main:document/project-refactor-plan/acceptance/2x-sr4b-a-terminal-manifest-baseline.md`
- Reference: `main:document/project-refactor-plan/acceptance/README.md`
- Modify only through merge resolution: `document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md`, `document/project-refactor-plan/acceptance/README.md`, `document/project-refactor-plan/acceptance/2x-sr4b-a-terminal-manifest-baseline.md`

- [ ] **Step 1: Freeze the user-owned dirty baseline.**

  Run `git status --short` and preserve every pre-existing path as out of scope. Use explicit staging lists for every commit; do not stash, reset, clean, or stage unrelated files.

- [ ] **Step 2: Record the pre-fix contradiction.**

  Use `rg` to show that the SR-4d branch still says `SR-4b-b` is waiting in the 2.x execution plan, acceptance README, and SR-4d boundary record, while `main` records the completed five-run evidence. This is the P2 finding's characterization proof.

- [ ] **Step 3: Assert the intended commit graph before any merge.**

  Run:

  ```bash
  git rev-parse main
  git rev-parse HEAD
  git merge-base main HEAD
  ```

  Expected at approval time: `main` is
  `c5a11ac9f7f5e0003295d55a96d22bfcacf80eb1`, `HEAD` is
  `6557292e40717c57fc64a127e9f08077edd36ce5`, and the merge base is
  `631f97a63c9575e525911716a4ceda78cc7466d7`. If any value differs, stop and
  re-evaluate the source graph before merging; do not silently integrate a later local change.

- [ ] **Step 4: Merge `main` into the existing SR-4d branch.**

  Run `git merge --no-ff main` from `refactor/2x-sr4d-final-deprecation-retirement`. Resolve only documentation conflicts by preserving both facts: the frozen five-run `f3d3277` record and the later SR-4d `9ea44c9` record. Do not rebase, amend, or change application code.

- [ ] **Step 5: Verify the merged SR-4b-b acceptance record.**

  Confirm it still names `f3d3277e8689fd348749c3f779846d805fce30bc`, all five `541 / 0 / 0 / 0` results, 140 reports per run, and the unchanged candidate condition.

### Task 2: Reconcile current-status documents and append the review follow-up

**Files:**
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`
- Modify: `document/project-refactor-plan/acceptance/2x-sr4d-final-deprecation-retirement.md`
- Modify: `docs/superpowers/validation/2026-07-30-sr-4d-mainline-reconciliation-closure-ledger.md`

- [ ] **Step 1: Make the 2.x execution status current.**

  Set the top-level state to `已验收`, list SR-4b-b and SR-4d as accepted, mark the SR-4b-a and SR-4b-b task headings as accepted, and append a dated reconciliation entry. Preserve prior revisions and historical task scopes; any dated section that still says only SR-4b remained must be explicitly labeled as a historical snapshot and point to the current r23/r24 status.

- [ ] **Step 2: Make the acceptance index current without conflating evidence.**

  Retain separate accepted rows for SR-4b-b and SR-4d. Close cross-task item 0 using the five-run frozen evidence, include the later 544 result as a different-source fact only, and state that neither result substitutes for the other. Keep item 0a closed for the independent current-document reconciliation work.

- [ ] **Step 3: Append the SR-4d P2 follow-up.**

  Add a `## P1 / P2 review followup 修复对照` section to the end of SR-4d acceptance. Record the original status contradiction, the divergent branch ancestry root cause, the merge/index correction, and the exact verification commands. Update the row’s state to `review 已 followup ×1` only after the correction is verified.

- [ ] **Step 4: Update the closure ledger lifecycle.**

  Move the atomic P2 finding from `ANALYZED` through `IMPLEMENTED` and `VERIFIED` only after every propagation surface is `CURRENT` or `HISTORICAL_WITH_FOLLOWUP`. Record why code tests and RED/GREEN are not applicable to a documentation-only remediation.

### Task 3: Verify, commit the follow-up, and fast-forward `main`

**Files:**
- Verify: all files listed above
- Create temporarily outside the repository: `/private/tmp/sr4d-mainline-reconciliation-consistency.json`

- [ ] **Step 1: Create and run the scoped deterministic documentation checks.**

  Create `/private/tmp/sr4d-mainline-reconciliation-consistency.json` with this exact content. The narrow `globs` deliberately prohibit pending wording only in the two current-state documents; the historical SR-4d acceptance remains eligible to retain its original pre-closure boundary text because its appended follow-up is checked separately.

  ```json
  {
    "include": [
      "document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md",
      "document/project-refactor-plan/acceptance/README.md",
      "document/project-refactor-plan/acceptance/2x-sr4d-final-deprecation-retirement.md",
      "document/project-refactor-plan/acceptance/2x-sr4b-a-terminal-manifest-baseline.md"
    ],
    "text_checks": [
      {
        "id": "execution-plan-terminal-status",
        "kind": "require",
        "pattern": "状态：\\*\\*已验收\\*\\*.*SR-4b-b.*SR-4d",
        "globs": ["document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md"]
      },
      {
        "id": "execution-plan-sr4bb-accepted-heading",
        "kind": "require",
        "pattern": "SR-4b-b.*✅ 已验收",
        "globs": ["document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md"]
      },
      {
        "id": "index-sr4bb-accepted",
        "kind": "require",
        "pattern": "2\\.x-SR-4b-b.*✅ 已验收",
        "globs": ["document/project-refactor-plan/acceptance/README.md"]
      },
      {
        "id": "current-status-no-sr4bb-waiting",
        "kind": "forbid",
        "pattern": "SR-4b-b.{0,100}(仍待|等待|待执行)",
        "globs": [
          "document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md",
          "document/project-refactor-plan/acceptance/README.md"
        ]
      },
      {
        "id": "sr3b-historical-pending-status-is-qualified",
        "kind": "require",
        "pattern": "历史快照（2026-07-29）.*仅 SR-4b 尚待执行.*当前状态见 r23/r24",
        "globs": ["document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md"]
      },
      {
        "id": "index-preserves-frozen-five-run-proof",
        "kind": "require",
        "pattern": "f3d3277e8689fd348749c3f779846d805fce30bc.*541 / 0 / 0 / 0.*5/5",
        "globs": ["document/project-refactor-plan/acceptance/README.md"]
      },
      {
        "id": "index-preserves-distinct-sr4d-proof",
        "kind": "require",
        "pattern": "9ea44c9.*544 / 0 / 0 / 0",
        "globs": ["document/project-refactor-plan/acceptance/README.md"]
      },
      {
        "id": "sr4d-followup-recorded",
        "kind": "require",
        "pattern": "## P1 / P2 review followup 修复对照",
        "globs": ["document/project-refactor-plan/acceptance/2x-sr4d-final-deprecation-retirement.md"]
      },
      {
        "id": "sr4d-followup-states-independent-completion",
        "kind": "require",
        "pattern": "SR-4b-b 已.*独立.*5×.*541 / 0 / 0 / 0",
        "globs": ["document/project-refactor-plan/acceptance/2x-sr4d-final-deprecation-retirement.md"]
      }
    ],
    "required_paths": [
      {
        "id": "sr4bb-canonical-acceptance-present",
        "glob": "document/project-refactor-plan/acceptance/2x-sr4b-a-terminal-manifest-baseline.md",
        "min_count": 1
      }
    ]
  }
  ```

  Run `git diff --check`, exact `rg` searches for stale current-state wording, and:

  ```bash
  python3 .claude/skills/review-followup-closure/scripts/consistency_sweep.py \
    --root /Users/simanone/Developer/Java/Orion \
    --config /private/tmp/sr4d-mainline-reconciliation-consistency.json
  ```

  Expected: the declared current-state files require a completed SR-4b-b and SR-4d, forbid unresolved waiting wording, and preserve both source SHA/count facts.

- [ ] **Step 2: Re-review two axes.**

  Standards review confirms the append-only follow-up, index state, original-history preservation, and no unauthorized branch/contract change. Spec review confirms that the current plan/index no longer claim SR-4b-b is pending and do not use SR-4d’s run as its proof.

- [ ] **Step 3: Commit only reconciliation artifacts.**

  Stage the explicit merged acceptance record plus the execution plan, README, SR-4d acceptance, design, implementation plan, and closure ledger. Commit with a `docs(2x-SR-4d)` conventional message; no unrelated user-owned path may be included.

- [ ] **Step 4: Fast-forward `main` to the reconciled SR-4d tip.**

  In the existing isolated `main` worktree, verify it is clean and on `main`, verify `main` is an ancestor of the reconciled SR-4d tip, then run `git merge --ff-only refactor/2x-sr4d-final-deprecation-retirement`. Compare both refs with `git rev-parse` and require the same commit. Do not use reset, forced update, or a destructive checkout.

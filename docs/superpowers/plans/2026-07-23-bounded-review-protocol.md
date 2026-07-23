# Bounded Review Protocol Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make Orion review follow-ups finite: close only a frozen ledger plus regressions directly introduced by the reviewed diff, while recording unrelated discoveries in a durable backlog.

**Architecture:** Keep `review-followup-closure` as the canonical closure protocol, but add a scope charter, causal routing, bounded propagation manifests, and a review-round stop rule. The ledger operationalizes the protocol; the Orion workflow and acceptance index provide the single backlog route.

**Tech Stack:** Markdown skills, existing Python standard-library consistency-sweep tests, ripgrep, skill-creator validation, Git.

**Required skills:** `@review-followup-closure`, `@orion-refactor-workflow`, `@skill-creator`

**Approved spec:** `docs/superpowers/specs/2026-07-23-bounded-review-protocol-design.md`

---

## File Structure

- Modify `.claude/skills/review-followup-closure/SKILL.md`: make scope freezing, direct-diff causality, and backlog routing mandatory before propagation scanning.
- Modify `.claude/skills/review-followup-closure/references/closure-ledger-template.md`: add a scope charter, finding disposition/causality, manifest, and backlog record.
- Modify `.claude/skills/orion-refactor-workflow/SKILL.md`: make the repository index point review users to the bounded protocol.
- Modify `/Users/simanone/.claude/skills/orion-refactor-workflow/SKILL.md`: synchronize the actual user-level runtime workflow after explicit approval for this external write.
- Modify `doc/project-refactor-plan/acceptance/README.md`: define the cross-task residual section as the default durable backlog and its required fields.
- Create `docs/superpowers/validation/2026-07-23-bounded-review-protocol-forward-test.md`: persist protocol scenarios and a clean-context review result.

Do not change production Java code, existing task acceptance findings, or the behavior of `consistency_sweep.py`. This protocol limits finding routing; it does not weaken proof for an in-scope finding.

## Chunk 1: Scope Charter and Ledger

### Task 1: Write protocol characterization scenarios before changing the workflow

**Files:**

- Create: `docs/superpowers/validation/2026-07-23-bounded-review-protocol-forward-test.md`
- Reference: `docs/superpowers/specs/2026-07-23-bounded-review-protocol-design.md`

- [ ] **Step 1: Define the four required scenarios**

Create a table with `Case`, `Review range`, `Observation`, `Expected disposition`, and `Reason`. It must cover:

| Case | Expected disposition |
| --- | --- |
| Frozen P1 has insufficient proof | `BLOCKER` |
| Follow-up diff directly introduces a P1 compatibility/data/evidence regression | `BLOCKER` |
| Historical P2 wording outside the frozen ledger and propagation manifest | `BACKLOG` + `PRE_EXISTING` |
| Reviewer preference with no invariant or causal hunk | `INVALID` |

- [ ] **Step 2: Add the universal-claim and round-limit cases**

Add two more rows: an `all synchronized` claim without a finite manifest must be rejected/reworded, and a third follow-up round must require a recorded re-baseline or architecture decision.

- [ ] **Step 3: Record the pre-change failure criterion**

State that the current skill's unconditional `all applicable surfaces` and `unexplained STALE blocks closure` wording cannot distinguish the historical-P2 scenario from an in-scope propagation surface. This is the characterization gap the next tasks must close.

### Task 2: Add bounded scope rules to the canonical closure skill

**Files:**

- Modify: `.claude/skills/review-followup-closure/SKILL.md`
- Reference: `docs/superpowers/specs/2026-07-23-bounded-review-protocol-design.md`

- [ ] **Step 1: Add a “Review Scope Charter” before context gathering**

Require `base/range`, frozen ledger, propagation manifest for universal claims, per-finding proof, approved exceptions, and backlog destination. State that the frozen ledger cannot grow merely because a reviewer found another historical concern.

- [ ] **Step 2: Add a three-way disposition and causality gate to “Freeze Findings”**

Define `BLOCKER`, `BACKLOG`, and `INVALID`. Require all three direct-diff questions before adding a new blocker: it disappears at base, a specific hunk causes it, and it violates an approved invariant. Require labels `PRE_EXISTING` or `OUT_OF_SCOPE` otherwise.

- [ ] **Step 3: Replace unbounded universal wording with manifest wording**

Change the core-rule and propagation-topology language so “all synchronized”, “all fixed”, and equivalent claims refer only to the finite declared manifest. Require quantified final wording such as `8/8 declared propagation surfaces synchronized`.

- [ ] **Step 4: Bound propagation and adversarial review without weakening it**

Keep exhaustive topology and adversarial verification for each frozen finding's declared surfaces. Explicitly route a stale surface outside that topology to backlog unless the current diff directly introduces P0/P1. Preserve the requirement that an unexplained `STALE` inside the topology blocks closure.

- [ ] **Step 5: Add reopening and round-limit rules**

Permit reopening a closed finding only when later work changes its direct surface or directly disproves its recorded proof. Set a maximum of two follow-up rounds; require an explicit re-baseline or architecture decision before a third.

- [ ] **Step 6: Verify required protocol terms are present**

Run:

```bash
rg -n "Review Scope Charter|BLOCKER|BACKLOG|INVALID|PRE_EXISTING|OUT_OF_SCOPE|propagation manifest|third" \
  .claude/skills/review-followup-closure/SKILL.md
```

Expected: every term appears in an operative rule, not only an example.

### Task 3: Extend the ledger template to make routing auditable

**Files:**

- Modify: `.claude/skills/review-followup-closure/references/closure-ledger-template.md`

- [ ] **Step 1: Extend `## Scope` into the scope charter**

Add fields for frozen-ledger source/version, propagation manifest, approved exceptions, and backlog destination. Include a statement that the review only blocks on ledger items and direct-diff P0/P1 findings.

- [ ] **Step 2: Add disposition and causality columns to the finding table**

Add `Disposition`, `Causality evidence`, and `Backlog reference` columns. Keep original priority and invariant immutable; do not use a new priority to rewrite a historic observation.

- [ ] **Step 3: Add a declared propagation-manifest table**

Make the table finite and scoped: `Surface`, `Why in scope`, `Expected term/role`, `Evidence`, `Status`. Preserve only `CURRENT`, `HISTORICAL_WITH_FOLLOWUP`, `NOT_APPLICABLE`, and `STALE` as valid surface statuses.

- [ ] **Step 4: Add a backlog-record template and round decision record**

Require `classification`, location/evidence, why it does not block the range, and recommended owner/earliest triggering task. Add fields for review-round number and re-baseline/decision reference when the count exceeds two.

- [ ] **Step 5: Verify the template retains closure rigor**

Run:

```bash
rg -nF '`CLOSED`' .claude/skills/review-followup-closure/references/closure-ledger-template.md
rg -nF '`VERIFIED WITH APPROVED EXCEPTION`' .claude/skills/review-followup-closure/references/closure-ledger-template.md
rg -nF 'PRE_EXISTING' .claude/skills/review-followup-closure/references/closure-ledger-template.md
rg -nF 'OUT_OF_SCOPE' .claude/skills/review-followup-closure/references/closure-ledger-template.md
```

Expected: exact closure outcomes and non-blocking classifications are both present.

- [ ] **Step 6: Commit the canonical protocol chunk**

```bash
git add .claude/skills/review-followup-closure/SKILL.md \
  .claude/skills/review-followup-closure/references/closure-ledger-template.md \
  docs/superpowers/validation/2026-07-23-bounded-review-protocol-forward-test.md
git commit -m "docs: bound review follow-up scope"
```

## Chunk 2: Orion Routing and Backlog Ownership

### Task 4: Update the repository workflow index

**Files:**

- Modify: `.claude/skills/orion-refactor-workflow/SKILL.md`

- [ ] **Step 1: Amend `## Review 整改编排`**

After the required `review-followup-closure` invocation, state that it starts by freezing the scope charter. State the only current-round blockers: frozen ledger findings and direct-diff P0/P1 regressions.

- [ ] **Step 2: Define the non-blocking route**

State that `PRE_EXISTING`, `OUT_OF_SCOPE`, and new P2/P3 observations must enter the cross-task backlog rather than be appended to the current task's review follow-up.

- [ ] **Step 3: Verify index wording**

Run:

```bash
rg -n "冻结|P0/P1|PRE_EXISTING|OUT_OF_SCOPE|backlog|跨任务" \
  .claude/skills/orion-refactor-workflow/SKILL.md
```

Expected: the index explains both blocker and non-blocker paths.

### Task 5: Synchronize the actual user-level workflow

**Files:**

- Modify: `/Users/simanone/.claude/skills/orion-refactor-workflow/SKILL.md`
- Mirror: `.claude/skills/orion-refactor-workflow/SKILL.md`

- [ ] **Step 1: Request explicit external-write approval**

Do not edit the user-level file until the user approves the exact external path. Explain that it is the active workflow source while the repository file is only an index.

- [ ] **Step 2: Apply the same bounded-review contract to Step 5**

Add the scope charter, direct-diff P0/P1 blocker rule, backlog route, manifest rule, and two-round re-baseline rule without duplicating the complete closure skill.

- [ ] **Step 3: Compare the runtime source and repository index**

Run:

```bash
rg -n "冻结|P0/P1|PRE_EXISTING|OUT_OF_SCOPE|传播清单|两轮|re-baseline" \
  /Users/simanone/.claude/skills/orion-refactor-workflow/SKILL.md \
  .claude/skills/orion-refactor-workflow/SKILL.md
```

Expected: both files refer to the same bounded-review rule; the detailed contract remains canonical in `review-followup-closure`.

### Task 6: Make the acceptance index the durable backlog destination

**Files:**

- Modify: `doc/project-refactor-plan/acceptance/README.md`

- [ ] **Step 1: Add a short backlog convention before `## 跨任务通用遗留`**

Require each non-blocking review discovery to contain: title, `PRE_EXISTING`/`OUT_OF_SCOPE`/new-P2/new-P3 classification, evidence/location, why it does not block the reviewed range, and a responsible owner or earliest triggering task.

- [ ] **Step 2: Preserve existing residual history**

Do not renumber, rewrite, or relabel existing entries. The new convention applies to new records only.

- [ ] **Step 3: Verify the convention and markdown integrity**

Run:

```bash
rg -n "PRE_EXISTING|OUT_OF_SCOPE|触发清理|不阻塞" \
  doc/project-refactor-plan/acceptance/README.md
git diff --check
```

Expected: the convention is visible and `git diff --check` has no output.

- [ ] **Step 4: Commit Orion routing and backlog changes**

```bash
git add .claude/skills/orion-refactor-workflow/SKILL.md \
  doc/project-refactor-plan/acceptance/README.md
git commit -m "docs: route out-of-scope review findings to backlog"
```

Do not include the external user-level workflow file in this repository commit.

## Chunk 3: Validation and Closure

### Task 7: Run a clean-context protocol exercise

**Files:**

- Modify: `docs/superpowers/validation/2026-07-23-bounded-review-protocol-forward-test.md`
- Review target: a small follow-up range containing one frozen finding, one pre-existing P2, and one diff-introduced P1 fixture or documented scenario

- [ ] **Step 1: Dispatch a fresh reviewer without the expected classifications**

Provide the updated skill, ledger template, review range, original frozen ledger, and three observations. Do not disclose the expected results.

- [ ] **Step 2: Evaluate the reviewer outcome**

The protocol passes only if the reviewer: keeps the frozen P1 as blocker; promotes the direct-diff P1; routes the historical P2 to backlog; refuses a universal claim without a manifest; and asks for re-baseline at a third round.

- [ ] **Step 3: Persist prompt, result, and assessment**

Record the exact prompt, range, classifications, supporting causal evidence, and pass/fail assessment in the validation document. Do not count chat-only recollection as evidence.

### Task 8: Verify existing deterministic tooling and skill packaging

**Files:**

- Verify: `.claude/skills/review-followup-closure/`
- Verify: all files in this plan

- [ ] **Step 1: Run the existing scanner tests unchanged**

```bash
python3 .claude/skills/review-followup-closure/scripts/test_consistency_sweep.py -v
```

Expected: all standard-library tests pass; this protocol change does not alter scanner behavior.

- [ ] **Step 2: Validate the skill package**

```bash
python3 /Users/simanone/.codex/skills/.system/skill-creator/scripts/quick_validate.py \
  .claude/skills/review-followup-closure
```

Expected: the validator succeeds.

- [ ] **Step 3: Run scope and whitespace checks**

```bash
rg -n "ProjectionCheckpointStore|CheckpointedProjectionStore|C3a" \
  .claude/skills/review-followup-closure \
  .claude/skills/orion-refactor-workflow/SKILL.md
git diff --check
git status --short
```

Expected: generic skills contain no C3a-specific policy, no whitespace errors exist, and only files named in this plan changed.

- [ ] **Step 4: Commit validation evidence**

```bash
git add docs/superpowers/validation/2026-07-23-bounded-review-protocol-forward-test.md
git commit -m "docs: validate bounded review protocol"
```

### Task 9: Final two-axis self-review

**Files:**

- Review: every changed file from this plan

- [ ] **Step 1: Standards review**

Confirm the canonical closure skill, ledger, workflow index, and acceptance backlog rule agree; confirm external runtime sync is either completed with approval or explicitly recorded as pending.

- [ ] **Step 2: Spec review**

Confirm all approved decisions hold: frozen ledger, direct P0/P1 blocking, new P2/P3 backlog routing, finite manifests for universal wording, and two-round re-baseline.

- [ ] **Step 3: Report exact status**

Report `CLOSED` only if all in-repository work and the approved runtime sync are complete. Otherwise report `PARTIALLY CLOSED` and name the external synchronization as remaining work.

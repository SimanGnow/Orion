# Bounded Review Protocol Design

## Context

The C3a follow-up reviews correctly uncovered real propagation and evidence gaps, but
the review boundary kept expanding from the original findings into a full historical
architecture audit. A remediation commit could therefore resolve every agreed item and
still receive an unbounded stream of new, unrelated observations.

This protocol preserves rigorous closure for agreed findings while separating that work
from backlog discovery. It complements `review-followup-closure`; it does not weaken
the evidence required for a finding that is in scope.

## Goals

- Make the unit of a follow-up review a frozen, atomic finding ledger.
- Block a remediation only for unresolved ledger findings or P0/P1 regressions caused
  directly by the reviewed diff.
- Route pre-existing, out-of-scope, and new P2/P3 observations into a durable backlog.
- Bound universal claims such as "all synchronized" to a declared propagation manifest.
- Make a review's exit condition objective and reproducible.

## Non-Goals

- Do not suppress a P0/P1 defect introduced by the reviewed diff.
- Do not allow a finding in the frozen ledger to close with weaker proof.
- Do not reinterpret an approved architecture decision without a new decision record.
- Do not treat a backlog item as fixed, deferred, or accepted without an owner.

## Decision

### 1. Review Scope Charter

Every review and review-follow-up starts with a fixed charter:

```text
review base / range:
frozen finding ledger:
propagation manifest (only for universal claims):
per-finding closure evidence:
approved exceptions:
backlog destination:
```

The ledger records one atomic observation per row, with its original priority,
required invariant, direct surface, allowed propagated surfaces, and proof required for
closure. A reviewer may not silently add an unrelated historical concern to that ledger.

### 2. Finding Routing

Every observation receives exactly one disposition:

| Disposition | Condition | Effect on current review |
| --- | --- | --- |
| `BLOCKER` | An original ledger item is not closed, or the diff directly introduces P0/P1 | Blocks |
| `BACKLOG` | Pre-existing issue, out-of-scope issue, or a new P2/P3 | Does not block |
| `INVALID` | No concrete invariant, no causal hunk, or only reviewer preference | Does not block |

An observation is a new diff regression only if all three questions are true:

1. It disappears when the reviewed `HEAD` is replaced by the review base.
2. A specific hunk in the reviewed diff causes it.
3. It violates an approved invariant, not merely a reviewer preference.

Otherwise it is labelled `PRE_EXISTING` or `OUT_OF_SCOPE` and routed to the backlog.

### 3. Severity Rules

| Priority | Definition | Blocking rule |
| --- | --- | --- |
| P0 | Security breach, data loss/corruption, or unrecoverable production outage | Always blocks |
| P1 | Violation of an approved in-scope invariant, or a diff-introduced observable correctness/compatibility/evidence failure | Always blocks |
| P2 | Coverage, structure, documentation, or future-risk gap that does not invalidate an in-scope invariant | Blocks only when already in the frozen ledger |
| P3 | Smell or optional improvement | Backlog |

Documentation is P1 only when it is an item in the propagation manifest or the diff
directly corrupts a canonical contract. Historical wording outside that scope is
backlog work, not a reason to reopen the current remediation.

### 4. Bounded Propagation Claims

The author must attach a finite propagation manifest before claiming "all", "zero
residual", "single contract", or equivalent universal wording. Each listed surface
must be marked `CURRENT`, `HISTORICAL_WITH_FOLLOWUP`, or `NOT_APPLICABLE` with evidence.

The safe completion wording is quantified, for example: "8/8 declared propagation
surfaces synchronized." A repository-wide claim is prohibited unless the manifest itself
declares and accounts for the repository-wide scope.

### 5. Closure and Stop Rules

1. A follow-up review rechecks only frozen ledger items and P0/P1 issues newly caused by
   the follow-up diff.
2. A closed finding may reopen only when a later diff changes its direct surface or new
   evidence directly disproves its recorded closure proof.
3. A finding requiring new architecture, a new module, or new acceptance criteria is
   split into a new task and backlog entry instead of being appended to the current
   remediation.
4. At most two follow-up rounds are allowed. A third round requires an explicit
   re-baseline or architecture decision; it is not another patch-only review.
5. A review can end only as `CLOSED` or `VERIFIED WITH APPROVED EXCEPTION`; any
   `PARTIALLY CLOSED`, `DEFERRED`, or `REJECTED` ledger row remains visible and prevents
   an "all fixed" claim.

## Integration with Existing Workflow

`review-followup-closure` remains responsible for atomic findings, proof quality,
propagation checks, acceptance evidence, and Standards/Spec re-review. Its invocation
must first establish the scope charter above:

- The existing propagation topology is exhaustive only for the declared affected
  surfaces of a frozen finding or manifest; it is not a licence to turn every discovery
  into a blocker.
- An unexplained `STALE` item within that declared topology blocks closure.
- A stale item outside the topology is recorded in the backlog with its classification
  and owner, unless the current diff directly introduced a P0/P1 issue.

`orion-refactor-workflow` continues to require acceptance/index evidence for work that
is actually in scope. It should also define a single backlog location and ownership
format so deferred observations do not disappear.

## Backlog Record

Each non-blocking observation records:

```text
title:
classification: PRE_EXISTING | OUT_OF_SCOPE | new P2 | new P3
evidence and location:
why it does not block this range:
recommended owner / earliest triggering task:
```

The current acceptance index's cross-task residual section is the preferred Orion
destination when no task-specific issue already exists.

## Verification of the Protocol

- A paper exercise using C3a distinguishes an original ledger item from a stale
  historical acceptance sentence outside its manifest.
- A direct P1 regression in a follow-up diff is still promoted to `BLOCKER`.
- A new P2 documentation improvement is written to backlog and does not reopen the
  remediation.
- A universal claim without a finite manifest is rejected or rewritten as a quantified
  claim.
- A third review round cannot proceed without a recorded re-baseline/decision.

## Files Expected to Change During Implementation

- `.claude/skills/review-followup-closure/SKILL.md`
- `.claude/skills/review-followup-closure/references/closure-ledger-template.md`
- `.claude/skills/orion-refactor-workflow/SKILL.md`
- `doc/project-refactor-plan/acceptance/README.md` (backlog ownership convention)
- `docs/superpowers/plans/2026-07-23-bounded-review-protocol.md`

---
name: review-followup-closure
description: Use when addressing, implementing, or re-reviewing code review, architecture review, or spec review findings; when a user reports P0/P1/P2 fixes; or when verifying that review remediation is genuinely closed across implementation, contracts, architecture, evidence, documentation, and process exceptions.
---

# Review Follow-up Closure

## Core Rule

Treat one atomic finding as the unit of closure. Treat a commit, a green suite, or an author statement as evidence input, never as closure by itself.

Before editing or re-reviewing, read `references/closure-ledger-template.md` completely and instantiate its ledger for the current findings.

Calibrate summary language to evidence. Universal claims such as "single contract", "all synchronized", or "all fixed" require every applicable propagation surface to be accounted for.

## Gather Context

Resolve these inputs from the request and repository before changing anything:

- review baseline and remediation commit range;
- original findings with their exact priority and claim;
- applicable ADRs, specs, plans, compatibility promises, and acceptance records;
- repository-specific verification commands.
- the authoritative source for each changed decision and every known derived copy;
- repository rules for append-only follow-ups, acceptance indexes, hashes, and persisted verification.

Do not invent a missing finding. Ask only when the missing information would materially change the remediation decision; otherwise record the bounded assumption.

## Workflow

### 1. Freeze Findings

Copy each original finding into the ledger. Split compound findings into atomic IDs while retaining their parent ID. Preserve the original observation and required invariant; do not rewrite the problem in terms of the chosen fix.

Never use a priority bucket, commit, or author summary as the tracking unit.

Track work through `OPEN -> ANALYZED -> IMPLEMENTED -> VERIFIED -> CLOSED`. Use `DEFERRED` or `REJECTED` only as explicit dispositions. Record the reason and the accountable decision owner's approval on that finding; never count either disposition as closed.

### 2. Analyze Before Editing

Record the root cause and classify each finding before implementing it:

| Change class | Mandatory surfaces |
| --- | --- |
| Implementation | Production path, failure path, focused tests |
| Contract/API/SPI | Callers, implementations, adapters, exceptions, Javadoc, compatibility |
| Architecture | ADR, execution plan, architecture tables, package docs, acceptance, module boundaries |
| Test evidence | Claimed side effect, observation layer, production fidelity, negative proof |
| Process | RED provenance, approved waiver, sequencing, acceptance trace |

Upgrade remediation to an architecture change when it adds or deprecates an independent port/SPI, replaces or splits an abstraction, moves a responsibility, creates dual contracts, or changes transaction, idempotency, checkpoint, or broker-ack boundaries.

Pause before implementation when an architecture decision or compatibility choice is unresolved. Present the alternatives and request a decision; do not hide a new architecture inside a local fix.

### 3. Build the Propagation Topology Before Editing

For every contract, architecture, terminology, cardinality, or responsibility change, map the authority-to-derived chain:

`authoritative ADR/spec -> summaries/tables/redlines/tasks/diagrams -> execution-plan scope/files/acceptance -> API/Javadoc/package docs -> acceptance/follow-up -> index/hash -> persisted verification`

Give every applicable surface exactly one status:

- `CURRENT`: agrees with the authoritative decision;
- `HISTORICAL_WITH_FOLLOWUP`: immutable history is corrected by an explicit append-only follow-up;
- `NOT_APPLICABLE`: excluded with a recorded reason;
- `STALE`: still contradicts or omits the decision.

Do not edit until this inventory is recorded. Do not close while any applicable surface is missing from the topology or remains unexplained `STALE`.

### 4. Define Proof Before the Fix

Write down what evidence would close each finding before editing production behavior.

Prefer a failing test or characterization that fails for the observed reason. If RED evidence is unavailable, record why and obtain the required exception before continuing production implementation. A retrospective note restores traceability but is not pre-approved TDD evidence.

Calibrate evidence to the claim:

- An invocation counter proves invocation, not persistence.
- A mock save proves an interaction, not a committed or rolled-back database row.
- A rollback claim requires the real write to execute before failure and the durable state to be absent afterward.
- A transaction-boundary claim requires every claimed participant to enter that transaction.
- A broker metadata claim requires production first-delivery and recovery/redelivery paths, not only a fixture wrapper.

For each proof, answer:

- Would it fail if the key fix were removed?
- Does it exercise the production entry point and relevant adapter?
- Does it observe the same layer of reality as the claim?
- Does the failure path exclude silent skip, fallback, partial commit, or swallowed error?

### 5. Implement One Finding at a Time

Keep every finding separately traceable even when one code change addresses several findings. Update `Direct surface`, `Propagated surface`, `Proof`, and `Status` as work proceeds.

Follow the user's requested mode: inspect and report for review-only requests; edit and verify only when remediation is authorized.

### 6. Sweep Propagated Surfaces

Search the entire repository using both old and new symbols and responsibility wording. Use `rg` first. Inspect:

- interface and method names, type parameters, deprecated types, and all implementations/callers;
- replacement, complementary, coexistence, cardinality, ownership, and transaction wording;
- every heading, introduction, summary, table, redline, frozen task, diagram, conclusion, and cross-reference in each authoritative document;
- ADRs, plans, architecture tables, Javadocs, package docs, examples, fixtures, and acceptance records;
- first delivery, retry, recovery, fallback, compatibility, and alternate-adapter paths.

Compare prose with the actual type model. Record whether a type is an independent port or a parent/child contract, whether relationships are replacement or complement, and whether deprecated types are compatibility-only or still active. Search stale `@see` references and duplicate `@param`, `@throws`, `@return`, and `@see` tags.

When the repository has an acceptance process, verify the task acceptance, append-only follow-up, index/status/hash, and persisted command results. Compilation and behavior tests do not prove documentation synchronization.

Keep one canonical source. Plans and reports should reference canonical artifacts and exact edit intent instead of embedding their complete bodies. If duplication is unavoidable, add every copy to the propagation topology.

Treat zero search hits only as search evidence. Explain which source is authoritative and whether every derived surface agrees with it.

For deterministic checks, use `scripts/consistency_sweep.py` relative to this skill directory:

```bash
python3 scripts/consistency_sweep.py --root <repository> --config <config.json>
```

Create the task-specific JSON outside the repository when it is temporary. It supports:

- `text_checks`: `forbid`, `require` with `min_count`, and `exact` with `count`;
- `required_paths`: a glob and `min_count`;
- `javadoc_duplicate_tags`: Java globs;
- global `include` and `exclude` globs.

Every check needs a nonblank, unique `id`. The script is read-only; exit 0 means declared checks passed, 1 means check failures, and 2 means invalid input. Record the exact command and output in the ledger. Script success is evidence, never a semantic closure verdict.

### 7. Verify Adversarially

Try to falsify the remediation. Look for an unregistered handler, missing metadata, an unexecuted write, a swallowed exception, a deprecated contract still serving the new path, stale document summaries or tasks, wrong parent/child wording, duplicate Javadocs, missing acceptance/index/hash, transient-only verification evidence, duplicated authority, or one transport path that bypasses the fix.

Run focused tests first, then the relevant regression gate. Record exact commands, outcomes, and material environment limits.

### 8. Persist Verification and Acceptance Evidence

Store the proof where repository policy requires it: task acceptance, append-only follow-up, closure report, index, or validation record. Chat output alone is insufficient when the repository requires a durable acceptance trace.

### 9. Re-review on Two Axes

Review both axes independently:

- **Standards:** ADR, plan, compatibility, module boundary, TDD/process, and acceptance consistency.
- **Spec:** production behavior, failure semantics, data fidelity, and whether tests prove the original invariant.

Keep the finding open if either axis fails.

When `orion-refactor-workflow` is active, run its repository-specific gates after this generic closure pass.

### 10. Report Exact Status

Use only these final closure outcomes:

- `CLOSED`
- `VERIFIED WITH APPROVED EXCEPTION`
- `PARTIALLY CLOSED`
- `DEFERRED`
- `REJECTED`

Do not collapse `PARTIALLY CLOSED`, `DEFERRED`, or `REJECTED` into an “all fixed” summary. Report remaining decisions and surfaces explicitly.

## Hard Gates

Do not mark a finding closed unless all applicable gates pass:

1. The original invariant now holds.
2. No unapproved contract or architecture fork was introduced.
3. Authoritative and derived documentation agree.
4. Evidence directly proves the remediation claim.
5. Process and compatibility exceptions were approved at the required time and recorded accurately.
6. Propagation searches have no unexplained stale references or bypass paths.
7. Focused tests, relevant regressions, and both review axes pass.
8. The propagation topology covers all applicable authority and derived surfaces.
9. Type relationships, deprecation state, Javadocs, and prose agree.
10. Required acceptance/follow-up/index/hash and verification evidence are persisted.
11. Universal closure claims meet their declared proof threshold.
12. No untracked duplicate of a canonical contract or instruction remains.

If a gate is inapplicable, record why instead of silently omitting it.

---
name: review-followup-closure
description: Use when addressing, implementing, or re-reviewing code review, architecture review, or spec review findings; when a user reports P0/P1/P2 fixes; or when verifying that review remediation is genuinely closed across implementation, contracts, architecture, evidence, documentation, and process exceptions.
---

# Review Follow-up Closure

## Core Rule

Treat one atomic finding as the unit of closure. Treat a commit, a green suite, or an author statement as evidence input, never as closure by itself.

Before editing or re-reviewing, read `references/closure-ledger-template.md` completely and instantiate its ledger for the current findings.

## Gather Context

Resolve these inputs from the request and repository before changing anything:

- review baseline and remediation commit range;
- original findings with their exact priority and claim;
- applicable ADRs, specs, plans, compatibility promises, and acceptance records;
- repository-specific verification commands.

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

### 3. Define Proof Before the Fix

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

### 4. Implement One Finding at a Time

Keep every finding separately traceable even when one code change addresses several findings. Update `Direct surface`, `Propagated surface`, `Proof`, and `Status` as work proceeds.

Follow the user's requested mode: inspect and report for review-only requests; edit and verify only when remediation is authorized.

### 5. Sweep Propagated Surfaces

Search the entire repository using both old and new symbols and responsibility wording. Use `rg` first. Inspect:

- interface and method names, type parameters, deprecated types, and all implementations/callers;
- replacement, complementary, coexistence, cardinality, ownership, and transaction wording;
- ADRs, plans, architecture tables, Javadocs, package docs, examples, fixtures, and acceptance records;
- first delivery, retry, recovery, fallback, compatibility, and alternate-adapter paths.

Treat zero search hits only as search evidence. Explain which source is authoritative and whether every derived surface agrees with it.

### 6. Verify Adversarially

Try to falsify the remediation. Look for an unregistered handler, missing metadata, an unexecuted write, a swallowed exception, a deprecated contract still serving the new path, or one transport path that bypasses the fix.

Run focused tests first, then the relevant regression gate. Record exact commands, outcomes, and material environment limits.

### 7. Re-review on Two Axes

Review both axes independently:

- **Standards:** ADR, plan, compatibility, module boundary, TDD/process, and acceptance consistency.
- **Spec:** production behavior, failure semantics, data fidelity, and whether tests prove the original invariant.

Keep the finding open if either axis fails.

When `orion-refactor-workflow` is active, run its repository-specific gates after this generic closure pass.

### 8. Report Exact Status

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

If a gate is inapplicable, record why instead of silently omitting it.

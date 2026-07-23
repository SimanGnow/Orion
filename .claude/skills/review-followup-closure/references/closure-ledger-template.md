# Review Remediation Closure Ledger

Copy this template when starting remediation or re-review. Keep one row per atomic finding.

## Scope

- Review baseline:
- Remediation range:
- Original review source:
- Applicable standards/specs:
- Verification commands:
- Bounded assumptions:

## Finding Ledger

| ID | Priority | Observation | Required invariant | Root cause | Change class | Decision | Direct surface | Propagated surface | Proof | Exception | Disposition owner/approval | Status |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
|  |  |  |  |  |  |  |  |  |  |  |  | OPEN |

Move active findings through `OPEN -> ANALYZED -> IMPLEMENTED -> VERIFIED -> CLOSED`. `DEFERRED` and `REJECTED` require a reason and accountable owner approval in the same finding row; neither counts as closed.

## Per-Finding Proof

### Finding `<ID>`

- Proof defined before fix:
- Failure observed before fix or characterization:
- Would proof fail without the key fix?:
- Production entry point exercised:
- Production adapter exercised:
- Real side effect observed before rollback/failure:
- Failure semantics checked:
- Focused verification command and result:
- Regression command and result:
- Working-state transitions:
- Deferred/rejected reason, if any:
- Disposition owner/approval evidence, if any:

## Propagation Sweep

- Old symbols and wording searched:
- New symbols and wording searched:
- Callers and implementations checked:
- ADR/spec/plan checked:
- Architecture tables checked:
- Javadoc/package docs/examples checked:
- Acceptance and compatibility records checked:
- First delivery/retry/recovery/fallback paths checked:
- Remaining stale references with explanation:

## Decision and Exception Record

- Architecture or compatibility decision:
- Decision owner/approval evidence:
- TDD or process exception:
- Was the exception approved before the gated action?:
- Retrospective facts that must not be described as prior approval:

## Two-Axis Re-review

- Standards result:
- Spec result:
- Unresolved standards findings:
- Unresolved spec findings:

## Closure Report

Use only `CLOSED`, `VERIFIED WITH APPROVED EXCEPTION`, `PARTIALLY CLOSED`, `DEFERRED`, or `REJECTED`.

| ID | Status | Evidence | Remaining work or approved exception |
| --- | --- | --- | --- |
|  |  |  |  |

Do not report “all fixed” while any finding is `PARTIALLY CLOSED`, `DEFERRED`, or `REJECTED`.

# Review Remediation Closure Ledger

Copy this template when starting remediation or re-review. Keep one row per atomic finding.

## Scope

- Review baseline:
- Remediation range:
- Original review source:
- Applicable standards/specs:
- Verification commands:
- Bounded assumptions:
- Canonical source for each changed decision:
- Repository acceptance/follow-up/index rules:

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

## Claim-to-Proof Threshold

| Claim wording | Quantified scope | Evidence required | Evidence present | Safe final wording |
| --- | --- | --- | --- | --- |
|  |  |  |  |  |

Universal claims such as "single contract", "all synchronized", or "all fixed" require every applicable propagation surface to be accounted for.

## Propagation Topology

| Surface | Authority/Derived | Expected term/role/count | Search/config check | Status | Evidence/reason |
| --- | --- | --- | --- | --- | --- |
|  |  |  |  | STALE |  |

Use only `CURRENT`, `HISTORICAL_WITH_FOLLOWUP`, `NOT_APPLICABLE`, or `STALE`. An unexplained `STALE` surface blocks closure.

## Intra-document Consistency

- Headings and introduction checked:
- Summaries and tables checked:
- Redlines and frozen tasks checked:
- Diagrams and conclusions checked:
- Cross-references checked:
- Conflicting cardinality, ownership, or responsibility wording:

## Type Relationship Check

| Type/contract | Declared prose relationship | Actual `extends`/`implements` | Active/deprecated/compatibility-only | Stale Javadoc references or duplicate tags | Result |
| --- | --- | --- | --- | --- | --- |
|  |  |  |  |  |  |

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
- Consistency-sweep config:
- Consistency-sweep command and exit code:
- Consistency-sweep output or persisted evidence:
- Unexplained failed checks:

## Acceptance Trace

- Task acceptance file:
- Append-only follow-up section:
- Acceptance index/status/hash:
- Persisted focused and regression results:
- Persisted clean-context/forward-test evidence:
- Missing trace and accountable next action:

## Canonical Source and Duplication

- Canonical contract/instruction source:
- Plans or reports that duplicate canonical content:
- Why duplication is necessary:
- Synchronization disposition and evidence:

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

Do not report “all fixed” while any finding is `PARTIALLY CLOSED`, `DEFERRED`, or `REJECTED`, any propagation surface is unexplained `STALE`, or required acceptance evidence is missing.

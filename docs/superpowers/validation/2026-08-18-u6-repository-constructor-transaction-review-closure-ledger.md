# U6 Repository Constructor Transaction Review Closure Ledger

## Scope

- Review baseline: `9bdafc6`
- Remediation range: `9bdafc6..HEAD` after implementation
- Original review source: U6 overall acceptance, repository-constructor transaction-path finding
- Applicable standards/specs: approved U6 LOCAL_FIRST safe-activation design, U6-S3 implementation plan, Orion refactor workflow, TDD, review-followup-closure
- Verification commands: focused real-MySQL repository-constructor regression, U6-S3 focused regression gate, architecture guards, full reactor verification, `git diff --check`
- Bounded assumptions: the compatibility guarantee covers a Spring-managed `ReceivedEventHandlerInvoker` constructed with the public `ReceivedEventRepository` constructor; manually instantiated objects remain outside Spring proxy transaction semantics
- Canonical source for changed decision: the approved transaction-safety design created for this remediation; the original U6 design remains authoritative for shared executor ownership
- Repository acceptance/follow-up/index rules: append follow-up evidence to the existing U6-S3 acceptance record; do not rewrite its historical TDD evidence; synchronize the acceptance index only if its current status or implementation hash changes

## Finding Ledger

| ID | Priority | Observation | Required invariant | Root cause | Change class | Decision | Direct surface | Propagated surface | Proof | Exception | Disposition owner/approval | Status |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| U6S3-TX-P1-01 | P1 | A Spring bean created through the public repository constructor directly instantiates `TransactionalReceiptAwareEventExecutor`, so its `@Transactional` method is not proxy-intercepted and `saveAndFlush` can commit the receipt before a failing handler. | Every Spring-managed repository-constructor invoker rolls back the receipt and same-datasource handler effects together; a later retry executes instead of being skipped. | U6-S3 moved transaction ownership to the shared executor but kept the compatibility constructor public while enforcing its non-transactional-test-only restriction only in Javadoc and the implementation plan. | Runtime transaction safety / compatibility | Keep the constructor and restore a `REQUIRES_NEW`, `rollbackFor=Exception.class` transaction safety net at the Spring-managed `consume` entry point; canonical starter assembly continues to inject the proxied shared executor. | `ReceivedEventHandlerInvoker.consume`; real-MySQL integration test | Approved remediation design and plan; U6-S3 acceptance append-only follow-up; acceptance index if applicable; final Standards/Spec re-review | On unmodified production code, a Spring-managed repository-constructor invoker must fail assertions for receipt rollback, side-effect rollback, and retry execution; after the minimal fix the identical test and U6-S3 regressions must pass. | None | User approved Option A and the real-MySQL public-seam test on 2026-08-18. | ANALYZED |

Move active findings through `OPEN -> ANALYZED -> IMPLEMENTED -> VERIFIED -> CLOSED`. `DEFERRED` and `REJECTED` require a reason and accountable owner approval in the same finding row; neither counts as closed.

## Per-Finding Proof

### Finding `U6S3-TX-P1-01`

- Proof defined before fix: load a Spring bean created through `ReceivedEventHandlerInvoker(ReceivedEventRepository, EventHandlerRegistry, String)` against MySQL 8.4; register a handler that writes a same-datasource row and throws; assert the original exception propagates, receipt and side effect are absent, and a retry invokes the handler again and commits once.
- Failure observed before fix or characterization: pending RED run.
- Would proof fail without the key fix?: pending RED confirmation; the expected old-code failure is a durable receipt and skipped retry after the first handler exception.
- Production entry point exercised: Spring-proxied `ReceivedEventHandlerInvoker.consume`.
- Production adapter exercised: `JpaReceivedEventRepository` backed by MySQL 8.4 Testcontainers.
- Real side effect observed before rollback/failure: a JDBC insert into a test-owned table on the same datasource before the handler throws.
- Failure semantics checked: exact handler exception type/message/cause propagation, receipt absence, side-effect absence, and second-attempt execution.
- Focused verification command and result: pending.
- Regression command and result: pending.
- Working-state transitions: `OPEN -> ANALYZED`; implementation and verification transitions pending.
- Deferred/rejected reason, if any: not applicable.
- Disposition owner/approval evidence, if any: user approval on 2026-08-18.

## Claim-to-Proof Threshold

| Claim wording | Quantified scope | Evidence required | Evidence present | Safe final wording |
| --- | --- | --- | --- | --- |
| Repository-constructor Spring beans preserve receipt/handler atomicity | The exercised public constructor, Spring proxy, JPA receipt adapter, same MySQL datasource, handler failure, and retry | Assertion-level RED on old code; identical GREEN after fix; receipt/effect database assertions; retry invocation assertion | Pending | Do not claim fixed until the identical MySQL regression and related gate are green. |

## Propagation Topology

| Surface | Authority/Derived | Expected term/role/count | Search/config check | Status | Evidence/reason |
| --- | --- | --- | --- | --- | --- |
| Approved remediation design | Authority | Compatibility safety net without moving canonical ownership back from the shared executor | Design review | STALE | Pending creation and commit. |
| U6-S3 implementation plan | Historical authority | Original shared-executor decision remains historical; repository-constructor restriction receives append-only correction | Plan/follow-up review | HISTORICAL_WITH_FOLLOWUP | Original plan is preserved; remediation plan will record the corrected compatibility invariant. |
| `ReceivedEventHandlerInvoker` | Direct runtime surface | Public constructor retained; `consume` becomes a proxied `REQUIRES_NEW` safety boundary | Source and transaction integration test | STALE | Production fix not implemented yet. |
| Real-MySQL transaction regression | Direct proof | Failure rolls back receipt and same-datasource effect; retry executes | Focused Testcontainers run | STALE | Test and RED evidence pending. |
| U6-S3 acceptance record | Derived evidence | Append-only P1 follow-up preserving historical TDD record | Acceptance review | STALE | Follow-up pending final code hash and test evidence. |
| Acceptance index | Derived status | Remains synchronized with U6-S3 status and follow-up evidence | Index review | STALE | Applicability decided after code and acceptance commits. |

## Intra-document Consistency

- Headings and introduction checked: pending final propagation.
- Summaries and tables checked: pending final propagation.
- Redlines and frozen tasks checked: original U6-S3 design and TDD history will remain unchanged; correction is append-only.
- Diagrams and conclusions checked: no diagram change is in scope.
- Cross-references checked: pending after design and plan creation.
- Conflicting cardinality, ownership, or responsibility wording: canonical transaction ownership remains on `ReceiptAwareEventExecutor`; `consume` is a compatibility safety net for the retained constructor.

## Type Relationship Check

| Type/contract | Declared prose relationship | Actual `extends`/`implements` | Active/deprecated/compatibility-only | Stale Javadoc references or duplicate tags | Result |
| --- | --- | --- | --- | --- | --- |
| `ReceiptAwareEventExecutor` | Shared LOCAL/broker receipt transaction contract | `TransactionalReceiptAwareEventExecutor implements ReceiptAwareEventExecutor` | Active | None known | CURRENT |
| `ReceivedEventHandlerInvoker` | Broker consumer facade with a retained repository compatibility constructor | `ReceivedEventHandlerInvoker implements ReceivedEventConsumer` | Active; repository constructor compatibility-only | Current Javadoc is too weak for a public Spring-bean path | STALE |

## Propagation Sweep

- Old symbols and wording searched: repository-constructor and transaction-ownership references identified in the U6 design, implementation plan, production class, starter assembly, tests, acceptance, and prior closure ledger.
- New symbols and wording searched: pending implementation.
- Callers and implementations checked: canonical starter injects a proxied executor; tests and custom Spring configurations can still select the repository constructor.
- ADR/spec/plan checked: U6 design requires independent `REQUIRES_NEW` receipt/handler transactions; the S3 implementation plan made the unenforced constructor assumption.
- Architecture tables checked: no architecture table change identified.
- Javadoc/package docs/examples checked: constructor Javadoc requires correction with the runtime fix.
- Acceptance and compatibility records checked: U6-S3 acceptance is the append-only target.
- First delivery/retry/recovery/fallback paths checked: first failure and immediate retry are in the required regression; broader broker recovery remains in the existing U6-S3 gate.
- Remaining stale references with explanation: listed in Propagation Topology until implementation and verification complete.
- Consistency-sweep config: pending determination after propagated edits.
- Consistency-sweep command and exit code: pending.
- Consistency-sweep output or persisted evidence: pending.
- Unexplained failed checks: none yet.

## Acceptance Trace

- Task acceptance file: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md`
- Append-only follow-up section: pending P1 repository-constructor transaction follow-up.
- Acceptance index/status/hash: pending applicability and final commit hashes.
- Persisted focused and regression results: pending.
- Persisted clean-context/forward-test evidence: pending.
- Missing trace and accountable next action: implement the approved TDD plan and append verified evidence.

## Canonical Source and Duplication

- Canonical contract/instruction source: approved remediation design for the compatibility safety net; original U6 design for shared executor semantics.
- Plans or reports that duplicate canonical content: remediation implementation plan, U6-S3 acceptance follow-up, and this closure ledger.
- Why duplication is necessary: executable steps, acceptance evidence, and review closure have distinct repository roles.
- Synchronization disposition and evidence: pending final sweep.

## Decision and Exception Record

- Architecture or compatibility decision: retain the public repository constructor and restore a Spring-proxy transaction safety net on `consume`; do not remove the constructor or add a transaction-manager constructor.
- Decision owner/approval evidence: user approved Option A on 2026-08-18.
- TDD or process exception: none.
- Was the exception approved before the gated action?: not applicable.
- Retrospective facts that must not be described as prior approval: the original U6-S3 repository-constructor restriction was not enforced and its existing green tests did not prove this Spring transaction path.

## Two-Axis Re-review

- Standards result: pending.
- Spec result: pending.
- Unresolved standards findings: `U6S3-TX-P1-01` until verified and propagated.
- Unresolved spec findings: `U6S3-TX-P1-01` until verified and propagated.

## Closure Report

| ID | Status | Evidence | Remaining work or approved exception |
| --- | --- | --- | --- |
| U6S3-TX-P1-01 | PARTIALLY CLOSED | Root cause analyzed; Option A and the MySQL regression seam approved. | Design/plan commit, assertion-level RED, minimal production fix, GREEN/regression evidence, acceptance propagation, and final two-axis re-review. |

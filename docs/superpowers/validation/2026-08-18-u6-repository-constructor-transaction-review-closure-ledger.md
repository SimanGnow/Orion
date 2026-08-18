# U6 Repository Constructor Transaction Review Closure Ledger

## Scope

- Review baseline: `9bdafc6`
- Remediation range: `9bdafc6..72cdfb4`
- Original review source: U6 overall acceptance, repository-constructor transaction-path finding
- Applicable standards/specs: approved U6 LOCAL_FIRST safe-activation design, U6-S3 implementation plan, Orion refactor workflow, TDD, review-followup-closure
- Verification commands: focused real-MySQL repository-constructor regression, U6-S3 focused regression gate, architecture guards, full reactor verification, `git diff --check`
- Bounded assumptions: the compatibility guarantee covers a Spring-managed `ReceivedEventHandlerInvoker` constructed with the public `ReceivedEventRepository` constructor; manually instantiated objects remain outside Spring proxy transaction semantics
- Canonical source for changed decision: the approved transaction-safety design created for this remediation; the original U6 design remains authoritative for shared executor ownership
- Repository acceptance/follow-up/index rules: append follow-up evidence to the existing U6-S3 acceptance record; do not rewrite its historical TDD evidence; synchronize the acceptance index only if its current status or implementation hash changes

## Finding Ledger

| ID | Priority | Observation | Required invariant | Root cause | Change class | Decision | Direct surface | Propagated surface | Proof | Exception | Disposition owner/approval | Status |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| U6S3-TX-P1-01 | P1 | A Spring bean created through the public repository constructor directly instantiates `TransactionalReceiptAwareEventExecutor`, so its `@Transactional` method is not proxy-intercepted and `saveAndFlush` can commit the receipt before a failing handler. | Every Spring-managed repository-constructor invoker rolls back the receipt and same-datasource handler effects together; a later retry executes instead of being skipped. | U6-S3 moved transaction ownership to the shared executor but kept the compatibility constructor public while enforcing its non-transactional-test-only restriction only in Javadoc and the implementation plan. | Runtime transaction safety / compatibility | Keep the constructor and restore a `REQUIRES_NEW`, `rollbackFor=Exception.class` transaction safety net at the Spring-managed `consume` entry point; canonical starter assembly continues to inject the proxied shared executor. | `ReceivedEventHandlerInvoker.consume`; real-MySQL integration test | Approved remediation design and plan; U6-S3 acceptance append-only follow-up; acceptance index if applicable; final Standards/Spec re-review | On unmodified production code, a Spring-managed repository-constructor invoker must fail assertions for receipt rollback, side-effect rollback, and retry execution; after the minimal fix the identical test and U6-S3 regressions must pass. | None | User approved Option A and the real-MySQL public-seam test on 2026-08-18. | CLOSED |

Move active findings through `OPEN -> ANALYZED -> IMPLEMENTED -> VERIFIED -> CLOSED`. `DEFERRED` and `REJECTED` require a reason and accountable owner approval in the same finding row; neither counts as closed.

## Per-Finding Proof

### Finding `U6S3-TX-P1-01`

- Proof defined before fix: load a Spring bean created through `ReceivedEventHandlerInvoker(ReceivedEventRepository, EventHandlerRegistry, String)` against MySQL 8.4; register a handler that writes a same-datasource row and throws; assert the original exception propagates, receipt and side effect are absent, and a retry invokes the handler again and commits once.
- Failure observed before fix or characterization: the baseline production code reached assertion-level RED on MySQL 8.4: `1 / 1 / 0 / 0`. The exact handler exception object, message, and cause propagated first; the state assertions then observed receipt `true`, handler effect `1`, and handler call count `1` after retry instead of the required `false`, `0`, and `2`.
- Would proof fail without the key fix?: yes. The unproxied internal executor committed the first receipt and JDBC effect, and the durable receipt skipped the second handler invocation.
- Production entry point exercised: Spring-proxied `ReceivedEventHandlerInvoker.consume`.
- Production adapter exercised: `JpaReceivedEventRepository` backed by MySQL 8.4 Testcontainers.
- Real side effect observed before rollback/failure: a JDBC insert into a test-owned table on the same datasource before the handler throws.
- Failure semantics checked: exact handler exception type/message/cause propagation, receipt absence, side-effect absence, and second-attempt execution.
- Focused verification command and result: the pre-fix real-MySQL command `mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -pl orion-integration-test -am -Dtest=RepositoryConstructorReceiptTransactionIT -Dsurefire.failIfNoSpecifiedTests=false test` exited 1 with `1 / 1 / 0 / 0` and the three expected state mismatches. After adding the `consume` safety net, the identical command exited 0 with `1 / 0 / 0 / 0` and no test change.
- Regression command and result: the selected invoker/executor plus MySQL suite passed `22 / 0 / 0 / 0`; the bounded U4/U5/U6 architecture gate passed `32 / 0 / 0 / 0`; `mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -DskipTests install` exited 0; `git diff --check` passed.
- Working-state transitions: `OPEN -> ANALYZED -> IMPLEMENTED -> VERIFIED -> CLOSED`; the first Standards review's three P2 evidence findings were remediated before both review axes reran and passed.
- Deferred/rejected reason, if any: not applicable.
- Disposition owner/approval evidence, if any: user approval on 2026-08-18.

## Claim-to-Proof Threshold

| Claim wording | Quantified scope | Evidence required | Evidence present | Safe final wording |
| --- | --- | --- | --- | --- |
| Repository-constructor Spring beans preserve receipt/handler atomicity | The exercised public constructor, Spring proxy, JPA receipt adapter, same MySQL datasource, handler failure, and retry | Assertion-level RED on old code; identical GREEN after fix; receipt/effect database assertions; retry invocation assertion | Present in the `1 / 1 / 0 / 0` RED, unchanged `1 / 0 / 0 / 0` GREEN, and `22 / 0 / 0 / 0` focused regression | The exercised Spring-managed repository-constructor path now rolls back both rows on handler failure and executes the retry. |

## Propagation Topology

| Surface | Authority/Derived | Expected term/role/count | Search/config check | Status | Evidence/reason |
| --- | --- | --- | --- | --- | --- |
| Approved remediation design | Authority | Compatibility safety net without moving canonical ownership back from the shared executor | Design review | CURRENT | Approved and committed at `8114aa7`. |
| Reviewed remediation implementation plan | Derived executable plan | Assertion-level RED, minimal fix, bounded regression, separate commits, and append-only closure | Independent chunk reviews | CURRENT | Both plan chunks passed independent review and the plan was committed at `76e5b11`. |
| U6-S3 implementation plan | Historical authority | Original shared-executor decision remains historical; repository-constructor restriction receives append-only correction | Plan/follow-up review | HISTORICAL_WITH_FOLLOWUP | Original plan is preserved; the remediation plan records the corrected compatibility invariant. |
| `ReceivedEventHandlerInvoker` | Direct runtime surface | Public constructor retained; `consume` becomes a proxied `REQUIRES_NEW` safety boundary | Source and transaction integration test | CURRENT | Minimal source change is committed separately; real-MySQL GREEN and related regressions pass. |
| Real-MySQL transaction regression | Direct proof | Failure rolls back receipt and same-datasource effect; retry executes | Focused Testcontainers run | CURRENT | Exact assertion-level RED and unchanged GREEN are recorded; focused regression passes `22 / 0 / 0 / 0`. |
| U6-S3 acceptance record | Derived evidence | Append-only P1 follow-up preserving historical TDD record | Acceptance review | CURRENT | Follow-up records root cause, RED, fix, identical GREEN, regressions, and unchanged historical status. |
| Acceptance index | Derived status | Remains synchronized with U6-S3 status and follow-up evidence | Index review | CURRENT | Conditional historical-TDD status is retained and the P1 transaction follow-up is indexed. |

## Intra-document Consistency

- Headings and introduction checked: the historical U6-S3 status and implementation summary remain unchanged; the correction is appended after the existing P2 section.
- Summaries and tables checked: the index retains the conditional status and adds only the new follow-up evidence/hash.
- Redlines and frozen tasks checked: original U6-S3 design and TDD history remain unchanged; correction is append-only.
- Diagrams and conclusions checked: no diagram change is in scope.
- Cross-references checked: the approved remediation design, reviewed plan, acceptance record, index, production path, and this ledger resolve.
- Conflicting cardinality, ownership, or responsibility wording: canonical transaction ownership remains on `ReceiptAwareEventExecutor`; `consume` is a compatibility safety net for the retained constructor.

## Type Relationship Check

| Type/contract | Declared prose relationship | Actual `extends`/`implements` | Active/deprecated/compatibility-only | Stale Javadoc references or duplicate tags | Result |
| --- | --- | --- | --- | --- | --- |
| `ReceiptAwareEventExecutor` | Shared LOCAL/broker receipt transaction contract | `TransactionalReceiptAwareEventExecutor implements ReceiptAwareEventExecutor` | Active | None known | CURRENT |
| `ReceivedEventHandlerInvoker` | Broker consumer facade with a retained repository compatibility constructor | `ReceivedEventHandlerInvoker implements ReceivedEventConsumer` | Active; repository constructor compatibility-only | Javadoc now states the Spring-managed `consume` transaction guarantee | CURRENT |

## Propagation Sweep

- Old symbols and wording searched: repository-constructor and transaction-ownership references identified in the U6 design, implementation plan, production class, starter assembly, tests, acceptance, and prior closure ledger.
- New symbols and wording searched: finding ID, repository-constructor wording, assertion-level RED, identical GREEN, `REQUIRES_NEW`, retry, and committed implementation identity are present on the required surfaces.
- Callers and implementations checked: canonical starter injects a proxied executor; tests and custom Spring configurations can still select the repository constructor.
- ADR/spec/plan checked: U6 design requires independent `REQUIRES_NEW` receipt/handler transactions; the S3 implementation plan made the unenforced constructor assumption.
- Architecture tables checked: no architecture table change identified.
- Javadoc/package docs/examples checked: constructor Javadoc now states the Spring-managed transactional compatibility guarantee; no example or package doc requires a change.
- Acceptance and compatibility records checked: U6-S3 acceptance and index are updated append-only while the original TDD evidence remains historical.
- First delivery/retry/recovery/fallback paths checked: first failure and immediate retry are in the required regression; broader broker recovery remains in the existing U6-S3 gate.
- Remaining stale references with explanation: none; every propagation surface is current or explicitly historical with follow-up.
- Consistency-sweep config: not required for this two-code-surface and three-document-surface remediation; exact hash, term, index-row, TDD-section checksum, diff, and test checks are defined in the reviewed plan.
- Consistency-sweep command and exit code: not applicable; all targeted `rg`, checksum, and diff commands exited 0.
- Consistency-sweep output or persisted evidence: implementation hash counts are `1 / 1 / 1`; finding/RED/GREEN/transaction/retry evidence covers both required files; the conditional index row count is 1; the historical TDD section hashes to `4d911319cead0b4c669bfc264481e18b848895029018beb4141dd5bab6ea609d` before and after the append; `git diff --check` passes.
- Unexplained failed checks: none.

## Acceptance Trace

- Task acceptance file: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md`
- Append-only follow-up section: `P1 review followup #2: repository constructor transaction path` records `U6S3-TX-P1-01` without altering the original TDD section.
- Acceptance index/status/hash: conditional historical-TDD status retained; P1 transaction follow-up and the code commit recorded.
- Persisted focused and regression results: RED `1 / 1 / 0 / 0`; identical GREEN `1 / 0 / 0 / 0`; focused `22 / 0 / 0 / 0`; architecture `32 / 0 / 0 / 0`; reactor install exit 0.
- Persisted clean-context/forward-test evidence: design, plan, code/test, and acceptance commits have disjoint intended file lists; the final branch status is clean and the remediation-range diff check passes.
- Missing trace and accountable next action: none for finding closure; persist this reviewed acceptance diff in the dedicated documentation commit.

## Canonical Source and Duplication

- Canonical contract/instruction source: approved remediation design for the compatibility safety net; original U6 design for shared executor semantics.
- Plans or reports that duplicate canonical content: remediation implementation plan, U6-S3 acceptance follow-up, and this closure ledger.
- Why duplication is necessary: executable steps, acceptance evidence, and review closure have distinct repository roles.
- Synchronization disposition and evidence: design, reviewed plan, code path, regression test, acceptance follow-up, index, and ledger agree; targeted hash, evidence, conditional-status, checksum, and diff checks pass.

## Decision and Exception Record

- Architecture or compatibility decision: retain the public repository constructor and restore a Spring-proxy transaction safety net on `consume`; do not remove the constructor or add a transaction-manager constructor.
- Decision owner/approval evidence: user approved Option A on 2026-08-18.
- TDD or process exception: none.
- Was the exception approved before the gated action?: not applicable.
- Retrospective facts that must not be described as prior approval: the original U6-S3 repository-constructor restriction was not enforced and its existing green tests did not prove this Spring transaction path.

## Two-Axis Re-review

- Standards result: **PASS** after follow-up. The first review found three P2 evidence issues: missing exact acceptance commands, stale Closure Report progress, and omission of the modified plan from the final docs commit. All three were corrected; the rerun confirmed exact commands/counts, unchanged historical TDD checksum, separate commit boundaries, and no scope expansion.
- Spec result: **PASS** on both runs. The Spring repository constructor, real JPA/MySQL side effect, exact exception propagation, rollback/retry proof, `consume` transaction interception, and unchanged canonical executor semantics satisfy the approved design.
- Unresolved standards findings: none for `U6S3-TX-P1-01`.
- Unresolved spec findings: none for `U6S3-TX-P1-01`.

## Closure Report

| ID | Status | Evidence | Remaining work or approved exception |
| --- | --- | --- | --- |
| U6S3-TX-P1-01 | CLOSED | Approved design and reviewed plan; assertion-level RED; minimal production fix; identical GREEN; `22 / 0 / 0 / 0` focused regression; `32 / 0 / 0 / 0` architecture gate; reactor install; deterministic documentation checks; append-only acceptance propagation; Standards and Spec PASS. | None. |

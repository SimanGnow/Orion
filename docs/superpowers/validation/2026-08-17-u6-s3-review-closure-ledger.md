# U6-S3 Review Remediation Closure Ledger

## Scope

- Review baseline: `5312113e5266c2647e5083c6d21382cdefeb96b5`
- Remediation range: `5312113e5266c2647e5083c6d21382cdefeb96b5..40a8c6f`
- Original review source: U6-S3 Standards review, finding `U6S3-TST-01`
- Applicable standards/specs: approved U6 LOCAL_FIRST safe-activation design, U6-S3 execution plan, Orion refactor workflow
- Verification commands: focused real-MySQL `LocalFirstSharedReceiptIT`, U6-S3 focused regression gate, full reactor compile/install, `git diff --check`
- Bounded assumptions: MySQL Connector/J exposes duplicate-key error 1062 as a `SQLIntegrityConstraintViolationException` in Spring's cause chain
- Canonical source for changed decision: no production decision changes; the test assertion is the canonical proof for the database failure identity
- Repository acceptance/follow-up/index rules: append the P2 follow-up to the U6-S3 acceptance record and synchronize its status and implementation hash in the acceptance index

## Finding Ledger

| ID | Priority | Observation | Required invariant | Root cause | Change class | Decision | Direct surface | Propagated surface | Proof | Exception | Disposition owner/approval | Status |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| U6S3-TST-01 | P2 | The concurrent MySQL test classified every `DataIntegrityViolationException` as the expected unique-race loser. | The losing attempt is accepted only when the cause chain proves MySQL 1062, SQLState 23000, and `uk_received_consumer_event`. | The test inspected only Spring's top-level exception type and did not identify the database cause, error code, or constraint. | Test evidence | Tighten the existing real-MySQL characterization without changing production behavior. | `LocalFirstSharedReceiptIT` | U6-S3 acceptance follow-up and acceptance index | Real MySQL Testcontainers run; any different integrity violation fails the test before returning `LOST_UNIQUE_RACE`. | No new TDD RED: this strengthens evidence for already-correct behavior. | User explicitly authorized the P2 remediation on 2026-08-17. | CLOSED |

## Per-Finding Proof

### Finding `U6S3-TST-01`

- Proof defined before fix: traverse the caught exception's cause chain, require `SQLIntegrityConstraintViolationException`, and assert error code 1062, SQLState 23000, and the receipt unique-constraint name before classifying the loser.
- Failure observed before fix or characterization: the pre-fix real-MySQL log showed `SQL Error: 1062`, `SQLState: 23000`, and `received_event.uk_received_consumer_event`; the old test did not assert those facts.
- Would proof fail without the key fix?: yes; removing the cause assertions again permits unrelated integrity failures to produce a false green.
- Production entry point exercised: `ReceiptAwareEventExecutor.execute` through the Spring transaction proxy.
- Production adapter exercised: `JpaReceivedEventRepository` and MySQL 8.4 Testcontainers.
- Real side effect observed before rollback/failure: two first arrivals reach the receipt insert race; exactly one handler executes and one receipt persists.
- Failure semantics checked: only the target duplicate-key failure is classified as `LOST_UNIQUE_RACE`; missing or mismatched database cause fails the test.
- Focused verification command and result:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=LocalFirstSharedReceiptIT \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Exit 0, `3 / 0 / 0 / 0`, with MySQL 1062 / 23000 / `received_event.uk_received_consumer_event` in Surefire evidence.
- Regression command and result: the pre-remediation U6-S3 focused gate remained `71 / 0 / 0 / 0`. After the test-only remediation, the following commands exited 0:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -DskipTests install
  git diff --check
  git diff --cached --check
  ```
- Working-state transitions: `OPEN -> ANALYZED -> IMPLEMENTED -> VERIFIED -> CLOSED`.
- Deferred/rejected reason, if any: not applicable.
- Disposition owner/approval evidence, if any: not applicable.

## Claim-to-Proof Threshold

| Claim wording | Quantified scope | Evidence required | Evidence present | Safe final wording |
| --- | --- | --- | --- | --- |
| Concurrent loser is the receipt unique-key race | Two simultaneous first arrivals for one `(consumerId,eventId)` in `LocalFirstSharedReceiptIT` | Real MySQL cause type, vendor code, SQLState, target constraint, one handler call, one durable receipt, clean retry skip | Yes: 3-test MySQL suite passed and Surefire captured the exact database error | The exercised MySQL race loses on 1062 for `uk_received_consumer_event`; no universal claim about other databases. |

## Propagation Topology

| Surface | Authority/Derived | Expected term/role/count | Search/config check | Status | Evidence/reason |
| --- | --- | --- | --- | --- | --- |
| Approved U6 design and S3 implementation plan | Authority | Transaction and receipt identity remain unchanged | No architecture or production behavior change | CURRENT | The P2 changes test evidence only. |
| `LocalFirstSharedReceiptIT` | Direct proof | Assert database cause before accepting the unique-race loser | Focused real-MySQL run | CURRENT | Cause type, 1062, 23000, and target constraint are asserted before loser classification. |
| U6-S3 acceptance record | Derived | Persist the P2 root cause, remediation, and final proof | Acceptance follow-up review | CURRENT | Append-only P2 section records root cause, code hash, exact assertions, and MySQL result. |
| Acceptance index and master plan status | Derived | Mark U6-S3 accepted with the real implementation hash | Final documentation review | CURRENT | Both identify U6-S3 as accepted; the index records `40a8c6f`. |

## Intra-document Consistency

- Headings and introduction checked: acceptance status and implementation summary agree with `40a8c6f`.
- Summaries and tables checked: checklist, test table, acceptance index, and master-plan status agree.
- Redlines and frozen tasks checked: no task scope change.
- Diagrams and conclusions checked: not applicable; no diagram or architectural conclusion changes.
- Cross-references checked: design, plan, acceptance, closure ledger, predecessor, and successor references resolve.
- Conflicting cardinality, ownership, or responsibility wording: none identified; the finding concerns only proof precision.

## Type Relationship Check

| Type/contract | Declared prose relationship | Actual `extends`/`implements` | Active/deprecated/compatibility-only | Stale Javadoc references or duplicate tags | Result |
| --- | --- | --- | --- | --- | --- |
| `ReceiptAwareEventExecutor` | Shared LOCAL/broker receipt execution contract | `TransactionalReceiptAwareEventExecutor implements ReceiptAwareEventExecutor` | Active | None implicated by this finding | CURRENT |

## Propagation Sweep

- Old symbols and wording searched: submission placeholders, working-tree markers, and stale P2 states were searched across all U6-S3 acceptance surfaces; no applicable stale state remains.
- New symbols and wording searched: 1062, 23000, `uk_received_consumer_event`, `40a8c6f`, and accepted status are present on their required surfaces.
- Callers and implementations checked: no production surface changed by this finding.
- ADR/spec/plan checked: no decision change.
- Architecture tables checked: not applicable.
- Javadoc/package docs/examples checked: not applicable.
- Acceptance and compatibility records checked: acceptance, index, execution status, and S3/S4 boundaries agree; compatibility removal remains assigned to S4b.
- First delivery/retry/recovery/fallback paths checked: the focused test covers concurrent first delivery and a later clean retry; broker recovery behavior is unchanged.
- Remaining stale references with explanation: none for this finding.
- Consistency-sweep config: not required for this atomic test-evidence change; targeted repository searches and diff checks are sufficient.
- Consistency-sweep command and exit code: not applicable.
- Consistency-sweep output or persisted evidence: not applicable.
- Unexplained failed checks: none.

## Acceptance Trace

- Task acceptance file: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md`
- Append-only follow-up section: `P2 review followup 修复对照` records feedback, root cause, fix, and verification.
- Acceptance index/status/hash: `✅ 已验收`, implementation `40a8c6f`.
- Persisted focused and regression results: acceptance and this ledger record MySQL `3 / 0 / 0 / 0`, prior focused `71 / 0 / 0 / 0`, reactor install, and diff checks.
- Persisted clean-context/forward-test evidence: not required for this pre-commit test-evidence correction; after `40a8c6f`, only documentation remained modified.
- Missing trace and accountable next action: none.

## Canonical Source and Duplication

- Canonical contract/instruction source: approved U6 design and `ReceiptAwareEventExecutor` production contract; neither changes here.
- Plans or reports that duplicate canonical content: the U6-S3 acceptance record summarizes the verified behavior.
- Why duplication is necessary: the repository requires durable task acceptance and review follow-up evidence.
- Synchronization disposition and evidence: acceptance record, index, master execution status, implementation plan, and this ledger all reference the same S3 outcome and implementation hash.

## Decision and Exception Record

- Architecture or compatibility decision: none introduced.
- Decision owner/approval evidence: the approved U6-S3 design remains authoritative.
- TDD or process exception: no new exception; this is a post-implementation evidence-strengthening change for existing correct behavior.
- Was the exception approved before the gated action?: not applicable; no production implementation is added by this follow-up.
- Retrospective facts that must not be described as prior approval: the original concurrent IT first ran green and remains characterization evidence, not RED.

## Two-Axis Re-review

- Standards result: PASS; the sole P2 test-evidence finding is remediated, verified, and propagated without changing architecture or compatibility boundaries.
- Spec result: PASS; the concurrent loser is proven against the intended MySQL receipt unique constraint, and no P0-P2 spec finding remains.
- Unresolved standards findings: none.
- Unresolved spec findings: none.

## Closure Report

| ID | Status | Evidence | Remaining work or approved exception |
| --- | --- | --- | --- |
| U6S3-TST-01 | CLOSED | `40a8c6f`; real MySQL `3 / 0 / 0 / 0`; exact 1062 / 23000 / constraint proof; reactor install and diff checks; acceptance surfaces synchronized. | None. |

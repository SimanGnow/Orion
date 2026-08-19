# U6 Milestone Transaction Reacceptance Closure Ledger

## Scope

- Review baseline: `c140a0a`
- Runtime remediation identity: `72cdfb4` restores the repository-constructor transaction boundary; `43311e7` selects
  class-based proxies and restores the U4 guard wording.
- Reacceptance date: 2026-08-19
- Runtime scope in this reacceptance: none; only authority, migration, acceptance, index, and closure evidence are changed.
- Review emphasis: repository-constructor atomicity, canonical executor ownership, nested `REQUIRES_NEW` semantics,
  concrete-class proxy compatibility, failure propagation, retry, and documentation consistency.
- Historical constraint: U6-S2/S3 TDD deviations remain accepted historical facts and are not rewritten or washed out.

## Finding Ledger

| ID | Priority | Observation | Required invariant | Root cause | Change class | Decision | Direct surface | Propagated surface | Proof | Exception | Disposition owner/approval | Status |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `U6-REACC-P1-01` | P1 | `proxyTargetClass=true` existed in runtime but was absent from the authoritative transaction design and migration compatibility surface. | The approved context-wide class proxy trade-off, including JDK proxy assumptions and `final` class/method limits, is explicit on every authority and consumer-facing surface. | `43311e7` fixed the runtime regression, but the milestone follow-up recorded only the immediate invoker assembly effect and did not propagate the shared Spring auto-proxy impact. | Architecture-decision and migration-compatibility evidence | Preserve the user-approved proxy-remediation Option A; distinguish it from repository transaction-safety Option A; propagate the complete context-wide impact. | Transaction-safety design §7; migration guide §5 | 09 plan U6-S3; S3 acceptance; milestone acceptance; acceptance index; this ledger | Proxy/guard `23 / 0 / 0 / 0`; transaction `22 / 0 / 0 / 0`; full Reactor `545 / 0 / 0 / 0`; exact propagation sweep | None; the class-proxy compatibility cost is an explicitly accepted trade-off, not an exception. | User approved the class-proxy Option A and reconfirmed it before this 2026-08-19 reacceptance. | CLOSED |
| `U6-REACC-P2-01` | P2 | The U6-S1b design still said “approved, awaiting implementation”, and the unchecked plan had no historical-snapshot marker after `b021f52` acceptance. | Design, plan, roadmap, acceptance, milestone, and index agree that S1b is implemented and accepted. | Lifecycle metadata in the pre-implementation design/plan was not synchronized when the accepted implementation was committed. | Lifecycle and evidence consistency | Mark the design implemented/accepted and mark the plan checklist as an immutable pre-implementation snapshot without rewriting its historical checkboxes. | S1b design and implementation plan | Existing S1b acceptance, roadmap, milestone, and index identities remain authoritative and linked | Exact stale-status, lifecycle-marker, acceptance-link, and file-existence sweep | None; append-only historical-plan handling is the repository rule. | Closed under the user's 2026-08-19 U6 reacceptance request. | CLOSED |
| `U6-REACC-P2-02` | P2 | Historical S3 and milestone prose called the `consume()` annotation class-level. | Evidence states that `@Transactional` is method-level without rewriting historical acceptance text. | The 2026-08-18 follow-up conflated a method annotation that triggers class proxy creation with a class-level annotation. | Terminology and historical evidence correction | Append an explicit `HISTORICAL_WITH_FOLLOWUP` correction to both acceptance records; preserve the original text. | `ReceivedEventHandlerInvoker.consume()` source and S3 correction | Milestone correction, acceptance index, and this ledger | Source inspection plus exact method-level and follow-up-marker sweep | None; append-only policy requires a follow-up rather than historical text mutation. | Closed under the user's 2026-08-19 U6 reacceptance request. | CLOSED |

Move active findings through `OPEN -> ANALYZED -> IMPLEMENTED -> VERIFIED -> CLOSED`. `DEFERRED` and `REJECTED`
require a reason and accountable approval in the same row; neither disposition is used here.

## Per-Finding Proof

### `U6-REACC-P1-01`

- Proof defined: the runtime setting, authoritative design, migration guide, roadmap, S3/milestone acceptance, index, and
  ledger must all identify the class-proxy decision and its JDK proxy plus subclass/`final` compatibility impact.
- Failure observed: on baseline `c140a0a`, runtime had `proxyTargetClass = true`, while the authoritative transaction design
  and migration guide contained no equivalent decision or compatibility constraints.
- Would proof fail without the key change?: yes; the exact propagation sweep would find the runtime setting but not the
  decision and impact on the authority/migration surfaces.
- Production entry point and adapter exercised: repository-constructor `consume()` through a Spring class proxy and the
  canonical LOCAL_FIRST topology through starter auto-configuration; MySQL 8.4 is the transaction adapter proof.
- Failure semantics checked: original exception identity/message/cause, receipt/effect rollback, retry execution, minimal
  context concrete-class assembly, and fail-closed LOCAL_FIRST topology.
- Verification: transaction gate `22 / 0 / 0 / 0`; proxy/guard gate `23 / 0 / 0 / 0`; full Reactor
  `545 / 0 / 0 / 0`; propagation sweep and `git diff --check` pass.
- Transition: `OPEN -> ANALYZED -> IMPLEMENTED -> VERIFIED -> CLOSED`.
- Deferred/rejected reason: not applicable.

### `U6-REACC-P2-01`

- Proof defined: the exact stale status must be absent; the design must identify `b021f52` as implemented/accepted; the
  plan must identify its unchecked checklist as a historical snapshot and link the authoritative acceptance.
- Failure observed: baseline design said “approved, awaiting implementation” and the plan exposed unchecked boxes without
  lifecycle context, contradicting roadmap, acceptance, milestone, and index.
- Would proof fail without the key change?: yes; the stale-status search and lifecycle-marker search are complementary.
- Verification: stale status count is 0; current design status and historical-plan marker each resolve exactly on their
  intended surface; linked S1b acceptance exists.
- Transition: `OPEN -> ANALYZED -> IMPLEMENTED -> VERIFIED -> CLOSED`.
- Deferred/rejected reason: not applicable.

### `U6-REACC-P2-02`

- Proof defined: preserve historical acceptance text while appending an unambiguous statement that the annotation is on
  `consume()` and the historical wording is `HISTORICAL_WITH_FOLLOWUP`.
- Failure observed: S3 and milestone historical sections called a method-level annotation class-level.
- Would proof fail without the key change?: yes; source inspection and evidence prose would disagree, and the correction
  marker would be absent.
- Verification: method-level correction and follow-up marker resolve in S3, milestone, and this ledger; source remains a
  method annotation on `consume()`.
- Transition: `OPEN -> ANALYZED -> IMPLEMENTED -> VERIFIED -> CLOSED`.
- Deferred/rejected reason: not applicable.

## Transaction Topology

| Path | Proxy and transaction sequence | Receipt/handler owner | Failure and retry proof |
| --- | --- | --- | --- |
| Public repository constructor as a Spring bean | class-proxied `consume()` opens T1; internally constructed executor is a plain object and joins T1 | `consume()` compatibility boundary | `RepositoryConstructorReceiptTransactionIT`: same exception object/message/cause; failed receipt and JDBC effect absent; retry invokes handler again and commits one of each on MySQL 8.4 |
| Canonical starter | class-proxied invoker opens compatibility T1; proxied executor opens T2 with `REQUIRES_NEW` and suspends T1 | `TransactionalReceiptAwareEventExecutor.execute()` authoritative inner boundary | `LocalFirstSharedReceiptIT` proves executor T2 rollback and outer transaction resume/commit; minimal-context gates prove concrete-class assembly; Kafka fidelity covers canonical success path |

The two boundaries are intentionally not co-owners. T1 is the retained-constructor safety net; T2 remains canonical receipt
transaction ownership. A handler failure rolls back T2 before propagating unchanged through the invoker, after which T1
also rolls back. On the repository path there is no proxied T2, so T1 directly contains receipt and handler work.

## Proxy Strategy And Compatibility

- `@EnableTransactionManagement(proxyTargetClass = true)` is the user-approved and reconfirmed proxy-remediation Option A.
- The setting affects the shared Spring auto-proxy infrastructure in the application context, not only transaction advice
  on the invoker; facilities such as `@Async` are also upgraded to class proxies.
- Beans requiring advice must be subclassable; advised methods cannot be `final` or `private`.
- Callers must not require a `java.lang.reflect.Proxy` implementation. Interface injection remains supported; existing
  concrete-class injection and lookup are preserved.
- The change does not alter receipt identity, handler order, ACK behavior, retry identity, or canonical executor ownership.

## Verification

### Transaction-focused real middleware gate

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=ReceivedEventHandlerInvokerTest,TransactionalReceiptAwareEventExecutorTest,RepositoryConstructorReceiptTransactionIT,LocalFirstSharedReceiptIT,OutboxDeliveryAfterCommitListenerIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Result: exit 0, `22 / 0 / 0 / 0`. MySQL 8.4 recorded the intended concurrent receipt loser as error 1062,
SQLState 23000, constraint `uk_received_consumer_event`. Failure-path logs show the executor running through
`CglibAopProxy` and `TransactionInterceptor`.

### Proxy assembly and guard gate

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=U4DecisionConsistencyGuardTest,LocalFirstCapabilityAutoConfigIT,PublishedEventContractValidatorIT,RepositoryConstructorReceiptTransactionIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Result: exit 0, `23 / 0 / 0 / 0`.

### Full Reactor

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository clean install
```

Result: exit 0, `545 / 0 / 0 / 0`; MySQL, Redis, Kafka, and MongoDB Testcontainers participated. The MySQL 8.4
Flyway compatibility warning, duplicate `org.json` warning, Mockito dynamic-agent warning, and expected failure-injection
logs are non-failing environmental or test-scenario evidence.

## Propagation Topology

| Surface | Role | Status | Evidence |
| --- | --- | --- | --- |
| `OrionAutoConfig` | Runtime proxy decision | CURRENT | `proxyTargetClass = true` at runtime commit `43311e7`. |
| Repository transaction-safety design | Authority | CURRENT | §7 distinguishes both Option A decisions and records context-wide impact. |
| U6-S1b design | Authority | CURRENT | Implemented status and acceptance link identify `b021f52`. |
| U6-S1b implementation plan | Historical executable plan | HISTORICAL_WITH_FOLLOWUP | Immutable snapshot marker links the authoritative acceptance without rewriting checkboxes. |
| 2.3 migration guide | Consumer compatibility | CURRENT | JDK proxy and subclass/final constraints are explicit. |
| 09 execution plan U6-S3 | Roadmap | CURRENT | starter-core proxy surface and ledger reference are present. |
| U6-S3 acceptance | Historical evidence with follow-up | HISTORICAL_WITH_FOLLOWUP | Method-level correction and proxy impact appended. |
| U6 milestone acceptance | Milestone evidence | CURRENT | Fresh focused/full results, finding closure, correction, and evidence boundary appended. |
| Acceptance index | Status/index | CURRENT | S1b lifecycle, S3 correction, and milestone reacceptance are linked. |

## Consistency Sweep

Exact commands executed from the repository root:

```bash
rg -n '状态：已批准，待按实施计划执行' \
  docs/superpowers/specs/2026-08-05-u6-outbox-contract-convergence-design.md

rg -n 'Lifecycle note|已实施并验收.*b021f52|immutable pre-implementation' \
  docs/superpowers/specs/2026-08-05-u6-outbox-contract-convergence-design.md \
  docs/superpowers/plans/2026-08-05-u6-outbox-contract-convergence.md

rg -n '方法级|HISTORICAL_WITH_FOLLOWUP|类级.*术语错误' \
  document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md \
  document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-milestone-closure.md \
  docs/superpowers/validation/2026-08-19-u6-milestone-reacceptance-closure-ledger.md

rg -n 'proxyTargetClass = true|class-based|JDK dynamic-proxy|JDK proxy|final.*private' \
  orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/OrionAutoConfig.java \
  docs/superpowers/specs/2026-08-18-u6-repository-constructor-transaction-safety-design.md \
  document/project-refactor-plan/migration/2.3-unified-event-bus-upgrade.md \
  document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md \
  document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md \
  document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-milestone-closure.md \
  document/project-refactor-plan/acceptance/README.md \
  docs/superpowers/validation/2026-08-19-u6-milestone-reacceptance-closure-ledger.md

git diff --check
```

Results:

- stale S1b status: 0 matches (the first `rg` exits 1 because absence is the expected result);
- current S1b design status and historical plan marker: present on their intended surfaces;
- method-level correction and `HISTORICAL_WITH_FOLLOWUP`: present in S3, milestone, and ledger;
- class-proxy setting/decision/compatibility impact: present from runtime through authority, migration, plan, acceptance,
  index, and ledger;
- all added Markdown links resolved in final Standards review;
- `git diff --check`: exit 0;
- persisted machine-readable snapshot during the review: `/tmp/u6-milestone-reacceptance-consistency.json`, validated by
  `jq`; the durable values are reproduced here: stale=0, transaction=`22/0/0/0`, proxy/guard=`23/0/0/0`, full
  Reactor=`545/0/0/0`, result=`PASS`.

## Evidence Boundary And Residual Risk

The current suite proves the two production transaction components and the observed proxy regression through complementary
tests. It does not contain one direct mutation-proof test that drives a failing canonical
`invoker -> proxied executor` call while observing both nested transactions, and it does not use a checked exception to
isolate the effect of `rollbackFor=Exception.class`. These are P3 test-hardening opportunities, not evidence of a current
runtime defect. This ledger therefore claims observed atomicity, retry, proxy assembly, and component transaction behavior;
it does not claim that every annotation attribute is independently mutation-tested.

## Two-Axis Re-review

- Standards: the original review found one P1 propagation gap and two P2 consistency gaps. All three are closed by this
  evidence change; status and terminology are synchronized without rewriting historical TDD evidence.
- Spec: runtime transaction semantics match the approved design on repository and canonical paths. The focused and full
  gates are green; the precise combined mutation-proof gap is bounded above as P3.
- Unresolved P0-P2: none.

## Closure Report

| ID | Status | Proof | Remaining work |
| --- | --- | --- | --- |
| `U6-REACC-P1-01` | CLOSED | Authority/migration/acceptance propagation, `22 + 23` focused gates, and `545` full Reactor. | None. |
| `U6-REACC-P2-01` | CLOSED | S1b design status, historical plan marker, acceptance identity, and consistency sweep. | None. |
| `U6-REACC-P2-02` | CLOSED | Method-level source inspection and append-only corrections in S3/milestone evidence. | None. |

U6 reacceptance result: **PASS**, with the pre-existing S2/S3 historical TDD deviations preserved and the P3 test-hardening
boundary stated explicitly.

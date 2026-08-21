# U7 Terminal Fidelity and Performance Validation Ledger

> Status: COMPLETE
> Branch: `refactor/2x-u7-terminal-fidelity-performance`
> Design: `a99b33c`
> Implementation plan: `341e5bb`
> Baseline source: `3ba0e06`
> Test baseline: `e3561dc`
> Final code: `b51ca44`

## Gate 0 Coverage Audit

This audit records existing assertion evidence before adding U7 tests. `COVERED` means the named method asserts the U7 field or transition itself. A class name or fixture alone is not treated as coverage.

| Requirement | Existing evidence | Result | Gap / action |
| --- | --- | --- | --- |
| LOCAL / rollback | `DistributedDomainEventOutboxIT#unannotatedAggregateEventKeepsLocalDeliveryEquivalentAfterCommit`; `#rolledBackAggregateEventWritesNoSnapshotAndDoesNotInvokeTheLocalHandler` | COVERED | Reuse existing evidence. |
| DISTRIBUTED Redis canonical | `DistributedDomainEventOutboxIT#publishedPureDomainEventTravelsThroughOutboxRedisCanonicalWireSiblingHandlerAndReceipt`; `ProjectionRedisFidelityIT#s1_mainChainProjectsAndCheckpoints` | PARTIAL | Existing wire/type/schema/topic/partition/receipt evidence lacks received Redis `BrokerPosition` and real Redis v1->v2 upgrade round-trip. Add the narrow receive upgrade/position assertion only if no existing facade test can be extended without duplicating the scenario. |
| LOCAL_FIRST Redis | `DistributedDomainEventOutboxIT#localFirstWritesBothRowsAndSameConsumerExecutesOnceAcrossLocalAndRedis`; `#brokerFirstArrivalExecutesOnceThenLocalSiblingCompletesIndependently` | COVERED | Reuse existing two-leg/origin/idempotency evidence. |
| LOCAL_FIRST Kafka | `KafkaLocalFirstFidelityIT#localFirstRoundTripPreservesKafkaOriginAndExecutesSameConsumerOnce` | PARTIAL | Real Kafka origin/payload/once is covered; topic/schema/partition/`BrokerPosition` and upgrade round-trip remain gaps for Task 10. |
| receipt identity / concurrency | `LocalFirstSharedReceiptIT#concurrentFirstArrivalExecutesOneHandlerAndRetrySkipsCleanly`; `DistributedDomainEventOutboxIT#ordinaryBrokerRedeliveryCommitsOneReceiptAndOneSameConsumerSideEffect`; `#matchingOriginWithoutReceiptStillExecutesAndSiblingConsumerHasItsOwnReceipt` | COVERED | The latter two methods explicitly cover same-consumer retry and independent receipts for different consumers. |
| transaction rollback | `RepositoryConstructorReceiptTransactionIT#repositoryConstructorRollsBackReceiptAndHandlerEffectBeforeRetry`; `LocalFirstSharedReceiptIT#handlerFailureRollsBackReceiptAndSideEffectButOuterMarkerCommits`; `#failedLocalOutboxDispatchRollsBackReceiptAndSideEffectAndMarksRowFailed`; `OutboxDeliveryWriterTransactionIT#repositoryConstraintFailureRollsBackTheWholeCallerTransaction` | PARTIAL | Handler/receipt rollback is covered. Repository constraint rollback exists but must be included in the Task 10 command; the constructor test itself throws from the handler, not the repository. |
| target mismatch | `DistributedDomainEventOutboxIT#storedTargetMismatchParksOnlyTheExactDistributedRowWithoutRedisIo` | COVERED | Reuse existing exact-row and no-Redis-I/O evidence. |
| capability / startup | `LocalFirstCapabilityAutoConfigIT#starterJpaProvidesCanonicalCapabilityAutoConfiguration`; `#canonicalCapabilityFailsClosedUnlessTheCompleteSharedTopologyIsProvable`; `#canonicalCapabilityRejectsAmbiguousRepositoryAndExecutorCandidates`; `LocalFirstDisabledCapabilityJpaIT#unscannedLocalFirstFailsBeforeRealJpaWriterWhenCapabilityIsDisabled`; `StarterKafkaDualBrokerFailFastTest#failsFastWhenRedisAndKafkaBothOnClasspath`; `PublishedEventContractValidatorIT#localFirstEventsFailWithoutCanonicalCapability`; `#localFirstEventsStartWithCanonicalCapability`; `ReceivedEventHandlerInvokerTest#rejectsDirectBrokerOnlyHandlersForLocalFirstPayloads` | COVERED | Include the exact methods in focused/container execution; no new test required. |
| Redis PEL / recovery / DLQ | `ProjectionRedisFidelityIT#s3_failureKeepsPelThenRecoveryRedispatches`; `#s5_dlqBoundary` | COVERED | These are the real Redis PEL/XCLAIM/DLQ assertions. `OutboxLeaseRecoveryIT` and `OutboxStartupAutoConfigIT` are MySQL outbox recovery, not Redis PEL evidence. |
| Kafka retry / DLT / offset | `KafkaDltErrorHandlerAssemblyTest#errorHandlerAssemblesUnderBootKafkaAutoConfiguration`; `#errorHandlerAbsentWhenDltDisabled`; `KafkaDltProducerLifecycleTest#dltProducerHolderDestroyedOnContextClose` | GAP | Existing tests only cover Spring assembly/lifecycle. No real Kafka test asserts retry count, DLT payload/headers, recovered offset, or receipt-before-offset. Add a focused Testcontainers IT in Task 10. |

## Gate 0 Non-Container Baseline

Command:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-event-bus-redis,orion-event-bus-kafka,orion-integration-test -am \
  -Dtest=RedisReceiveShapeTest,KafkaReceiveShapeTest,GsonEventJsonCodecTest,NeutralWireEnvelopeParityTest,EventBusRetirementGuardTest,DeprecatedManifestRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false clean test
```

Fresh reports produced:

| Report | Tests | Failures | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| `RedisReceiveShapeTest` | 2 | 0 | 0 | 0 |
| `KafkaReceiveShapeTest` | 2 | 0 | 0 | 0 |
| `GsonEventJsonCodecTest` | 9 | 0 | 0 | 0 |
| `NeutralWireEnvelopeParityTest` | 1 | 0 | 0 | 0 |
| `EventBusRetirementGuardTest` | 6 | 0 | 0 | 0 |
| `DeprecatedManifestRetirementGuardTest` | 9 | 0 | 0 | 0 |
| **TOTAL** | **29** | **0** | **0** | **0** |

Only these six `TEST-*.xml` reports existed after the selected modules were cleaned and the command completed. This is the existing green baseline, not U7 TDD RED evidence.

## TDD Evidence

All commands below used Corretto JDK 21.0.9 and
`-Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository`. The full commands and fixed
selections are frozen in implementation-plan Tasks 2, 5, 6, 7, 8 and 9.

| Slice | RED / baseline | GREEN |
| --- | --- | --- |
| Terminal structure | On the pre-U7 tree, the three independently selected `U7TerminalStructureGuardTest` methods failed on the intended assertions: missing shared module, two present/loadable adapter codecs, and adapter Gson/root helpers. | `U7TerminalStructureGuardTest`: 3 / 0 / 0 / 0; the shared module exists, both old codec sources/FQNs are absent, and adapters contain no direct Gson/root parser. |
| Shared decoder | With the decoder skeleton in place, the selected parse/decode methods failed because the new boundary still threw `UnsupportedOperationException`; this was the expected missing behavior, not a compile failure. | `CanonicalReceivedEventDecoderTest`: 7 / 0 / 0 / 0; `GsonEventJsonCodecTest`: 6 / 0 / 0 / 0. Parse/decode ordering, typed fallback, upgrade and original cause are covered. |
| Adapter migration | The original parity selection exercised the old duplicated facades before their migration and exposed the planned shared-validation/ordering differences. | Both facades delegate to the shared decoder, retain broker-specific mismatch messages and positions, and pass the focused gate. |
| Codec retirement | The remaining structure methods stayed RED while both adapter codec sources/direct Gson dependencies still existed. | Deletion and active-reference guards are GREEN with no shim, reflection fallback or relocation metadata. |
| R2/R3 review evidence | The `53be38d` Kafka/facade assertions and `b51ca44` parity additions tested behavior already present and passed on their first run. They are regression baselines, not fabricated TDD RED. | `CanonicalReceiveParityTest`: 52 / 0 / 0 / 0; complete focused gate: 93 / 0 / 0 / 0. |

The legacy benchmark is measurement evidence, not RED. Two environment-only failures are also excluded
from RED: the first full-Reactor attempt could not write the shared Maven repository from the restricted
process, and the first Kafka gate could not access Docker. The identical approved executions passed; no
production or test change was used to turn either environment failure green.

## Performance Evidence

The test-only benchmark was frozen in commit `e3561dcd32694b753561541dd07658fa5853c1da`.
The benchmark blob is `883369987d57552c0bece24e8544969f127d8488`; candidate runs must use this
same blob and source file bytes. The legacy run completed with exit 0 on JDK 21 using the exact
profile command from the approved design (only the two codec properties point at the retired FQNs):

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/sbin:/sbin:/bin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am -Pbenchmark \
  -Dtest=CanonicalReceiveDecodeBenchmark -Dsurefire.failIfNoSpecifiedTests=false \
  -DforkCount=1 -DreuseForks=true -Dparallel=none \
  -DargLine="-Xms512m -Xmx512m -XX:+AlwaysPreTouch" \
  -Dorion.benchmark.redis-codec-class=com.orion.eventbus.redis.codec.GsonEventJsonCodec \
  -Dorion.benchmark.kafka-codec-class=com.orion.eventbus.kafka.codec.GsonEventJsonCodec test
```

The raw output was captured at `/private/tmp/u7-legacy-benchmark.txt` (SHA-256
`f17ad2032d792f30fce4991c74127b7ffe5794890bf74ca7bb6c055d50dd9e30`) and is summarized below. Each
row has nine measured batches; the fifth sorted value is the median.

| Adapter | Payload | Mode | Median ns/op | Ops/s | Dispersion |
| --- | ---: | --- | ---: | ---: | ---: |
| Redis | 1 KiB | latest | 4,330.14 | 230,939.55 | 114.23% |
| Kafka | 1 KiB | latest | 4,326.79 | 231,118.35 | 100.09% |
| Redis | 1 KiB | v1->v2 | 6,219.23 | 160,791.74 | 4.40% |
| Kafka | 1 KiB | v1->v2 | 6,248.86 | 160,029.23 | 6.58% |
| Redis | 16 KiB | latest | 41,884.15 | 23,875.38 | 24.88% |
| Kafka | 16 KiB | latest | 40,446.25 | 24,724.17 | 2.95% |
| Redis | 16 KiB | v1->v2 | 71,751.73 | 13,936.95 | 4.17% |
| Kafka | 16 KiB | v1->v2 | 69,122.85 | 14,467.00 | 5.31% |

The benchmark is measurement evidence, not a TDD RED gate. `mvn help:effective-pom` could not be
used in this managed workspace because Maven attempted to update the shared read-only
`EAAS/.m2/.../resolver-status.properties`; the checked-in `orion-integration-test/pom.xml` profile
was inspected directly and confirms the default `*Test/*Tests/*IT` versus benchmark-only
`*Benchmark` include separation.

The candidate run used the same harness blob and JVM/profile settings, changing both properties to
`com.orion.event.codec.gson.GsonEventJsonCodec`. It completed with exit 0. Raw output was captured at
`/private/tmp/u7-candidate-benchmark.txt` (SHA-256
`9b4104420a0639ae4cc1d364a9992710ead23e35446b9a5df94196b42f41e5e0`).

| Adapter | Payload | Mode | Candidate median ns/op | Candidate ops/s | Change vs legacy |
| --- | ---: | --- | ---: | ---: | ---: |
| Redis | 1 KiB | latest | 2,342.48 | 426,898.90 | -45.89% |
| Kafka | 1 KiB | latest | 2,249.32 | 444,579.48 | -48.03% |
| Redis | 1 KiB | v1->v2 | 6,719.13 | 148,828.81 | +8.04% |
| Kafka | 1 KiB | v1->v2 | 6,159.73 | 162,344.91 | -1.43% |
| Redis | 16 KiB | latest | 13,274.58 | 75,331.93 | -68.29% |
| Kafka | 16 KiB | latest | 13,439.08 | 74,409.84 | -66.78% |
| Redis | 16 KiB | v1->v2 | 68,090.44 | 14,686.35 | -5.10% |
| Kafka | 16 KiB | v1->v2 | 67,577.04 | 14,797.93 | -2.24% |

The latest/no-upgrader path removes the adapter-side root parse plus payload String round-trip and
is materially faster. Upgrade-on-read remains String-based at the EventUpgrader SPI boundary, as
required by the frozen design; its Redis 1 KiB sample is an 8.04% regression while the remaining
three upgrade samples are flat or faster. This is recorded for acceptance review rather than made a
CI hard threshold.

## Correctness and Real-Container Completion

### Focused U7 Gate

The complete focused selection combines the design §9 shared/facade/parity core with the Task 8/9 codec,
module-boundary, wire, default-bean and terminal-API guards. It was rerun after the R3 parity additions:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-event-codec-gson,orion-event-bus-redis,orion-event-bus-kafka,orion-integration-test -am \
  -Dtest=U7TerminalStructureGuardTest,AdapterModulesBoundaryTest,CanonicalReceivedEventDecoderTest,RedisReceivedEventDeserializerTest,KafkaReceivedEventDeserializerTest,CanonicalReceiveParityTest,GsonEventJsonCodecTest,NeutralWireEnvelopeParityTest,GsonEventJsonCodecAutoConfigTest,U7TerminalApiManifestGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Result: **93 / 0 / 0 / 0**. `CanonicalReceiveParityTest` contributes **52 / 0 / 0 / 0** and covers
every design §7.1 shared failure category plus the three combined-priority cases. A separate retirement
selection of `GsonEventJsonCodecAutoConfigTest,U7TerminalApiManifestGuardTest,U5IntegrationRetirementGuardTest,EventBusRetirementGuardTest,DeprecatedManifestRetirementGuardTest`
also completed at **27 / 0 / 0 / 0**.

### Redis / MySQL Fixed Gate

The eleven-class clean selection from implementation-plan Task 10 produced exactly eleven fresh reports:

| Test class | Tests |
| --- | ---: |
| `DistributedDomainEventOutboxIT` | 9 |
| `LocalFirstSharedReceiptIT` | 3 |
| `RepositoryConstructorReceiptTransactionIT` | 1 |
| `OutboxDeliveryWriterTransactionIT` | 7 |
| `LocalFirstCapabilityAutoConfigIT` | 6 |
| `LocalFirstDisabledCapabilityJpaIT` | 1 |
| `OutboxConcurrencyIT` | 6 |
| `OutboxLeaseRecoveryIT` | 4 |
| `OutboxStartupAutoConfigIT` | 1 |
| `RedisNeutralPublisherFidelityIT` | 1 |
| `ProjectionRedisFidelityIT` | 6 |
| **TOTAL** | **45 / 0 / 0 / 0** |

This gate directly covers handler and repository rollback, receipt identity/concurrency, target mismatch,
capability startup, Redis position/typed payload, PEL recovery and DLQ.

### Kafka Fixed Gate

The seven-class clean selection from implementation-plan Task 10 produced exactly seven fresh reports:

| Test class | Tests |
| --- | ---: |
| `KafkaLocalFirstFidelityIT` | 1 |
| `KafkaNeutralPublisherFidelityIT` | 1 |
| `KafkaTopicProvisionerIT` | 1 |
| `KafkaDltErrorHandlerAssemblyTest` | 3 |
| `KafkaDltProducerLifecycleTest` | 3 |
| `KafkaCanonicalDltFidelityIT` | 2 |
| `StarterKafkaDualBrokerFailFastTest` | 1 |
| **TOTAL** | **12 / 0 / 0 / 0** |

The Maven tail reports 11 for `orion-integration-test`; the additional starter-kafka test makes the
seven-report aggregate 12. `KafkaCanonicalDltFidelityIT` proves v1->v2 typed upgrade, exact topic/partition/
offset, retry/DLT payload and headers, and recovered offset. `KafkaLocalFirstFidelityIT` observes the real
JPA receipt before listener return and later observes the committed consumer offset beyond the record.

### Full Reactor

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository clean install
```

Result: **32/32 modules, BUILD SUCCESS, 632 / 0 / 0 / 0**, with 142 fresh Surefire reports. The
integration module contributed 363 tests. The per-module table is persisted in the U7 acceptance record.

## Review Follow-up Closure Ledger

### Scope

- Review baseline: `a99b33c4ac19423625e5231eb276ac5558b46c25`
- First reviewed candidate: `c054e46` (`a99b33c...c054e46`)
- Original review source: independent Standards and Spec reviews required by Task 12
- Applicable authority: approved U7 design §§6.1, 7.1, 10.4, 11.3; U7 implementation plan Tasks 7, 10 and 12
- Repository rule: every P0-P2 must close through focused proof, affected container gates, full Reactor, two-axis re-review and persisted acceptance evidence
- Bounded assumption: no production behavior change is required unless the added fidelity assertions expose a defect; an added assertion for behavior already present is recorded as a regression baseline, not TDD RED

### Finding Ledger

| ID | Priority | Observation | Required invariant | Root cause | Change class | Direct surface | Propagated surface | Proof defined before fix | Status |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| U7-R1 | P1 | Task 10 Kafka command omitted `KafkaCanonicalDltFidelityIT`, so the fixed gate could pass without the only real retry/DLT/offset test | The fixed Kafka command must run every claimed fresh report, including canonical DLT fidelity | The gap test was added after the original six-class command was frozen and the command/count were not propagated | Test evidence / process | Task 10 Kafka command and report cardinality | plan, validation ledger, U7 acceptance, README | Seven fresh reports aggregate to 12 / 0 / 0 / 0 and include `KafkaCanonicalDltFidelityIT` | CLOSED |
| U7-R2 | P2 | Real Kafka evidence did not directly close upgrade, broker position and receipt-before-offset | Real Kafka must prove upgraded typed payload and exact `BrokerPosition`; the LOCAL_FIRST consumer must observe a committed receipt before returning to the listener, followed by committed offset advancement | Existing tests split publish/receipt and retry/DLT concerns but did not expose these ordering and metadata observations | Test evidence | `KafkaCanonicalDltFidelityIT`, `KafkaLocalFirstFidelityIT` | Task 10 mapping, acceptance matrix | True Kafka v1 input reaches upgraded payload with exact topic/partition/offset; receipt is visible before consumer return and group offset later exceeds the record offset | CLOSED |
| U7-R3 | P2 | Planned Redis/Kafka facade tests were absent and parity covered only a subset of the §7.1 matrix and priority combinations | Both facade seams must have broker-specific success/mismatch/order tests; shared invalid inputs must produce equal class/message/cause on both adapters | Adapter migration relied on shared decoder tests plus a narrow parity sample, leaving Task 7 facade evidence incomplete | Test evidence | adapter `*DeserializerTest`, `CanonicalReceiveParityTest` | focused command, acceptance RED/GREEN table | Adapter baselines pass; 52-case parity covers every §7.1 category and the three combined-priority cases | CLOSED |

### Proof Boundaries

- U7-R1 is closed by command/report identity, not by a prior ad hoc run of the omitted class.
- U7-R2 requires real Kafka and real MySQL for receipt/offset ordering; mocks or only inspecting the serialized record are insufficient.
- U7-R3 is a missing-evidence finding. First runs that pass are regression baselines and must not be called RED. A failure caused by an actual production defect would start a separate RED/GREEN cycle.
- No finding changes the public `EventJsonCodec` or `EventUpgrader` SPI, module ownership, or performance harness.

### Propagation Topology

| Surface | Authority/Derived | Expected state | Current status | Closure action |
| --- | --- | --- | --- | --- |
| Approved design §§6.1/7.1/10.4 | Authority | Full priority, fidelity and container matrix | CURRENT | Preserve unchanged |
| Implementation plan Task 7 | Derived | Two adapter tests plus full parity matrix | CURRENT | Both facade suites and 52-case parity are present |
| Implementation plan Task 10 Kafka command | Derived | Includes every claimed real Kafka class | CURRENT | Seven named classes, seven reports, 12 tests |
| Real Kafka test suite | Derived proof | Upgrade/position/receipt-before-offset/retry/DLT | CURRENT | Direct assertions execute at real broker/DB seams |
| Validation ledger | Derived evidence | Finding lifecycle and exact commands/results | CURRENT | GREEN, container, Reactor and re-review results persisted |
| Architecture/ADR/migration | Derived contract | Shared codec/data flow and migration facts | CURRENT | Recheck during Task 13; no finding-specific contract change |
| U7 acceptance and README index | Derived acceptance | Zero open P0-P2 with hashes and proof | CURRENT | Acceptance record and index row added after re-review |

No applicable surface is `NOT_APPLICABLE`. Historical U6-S2/U6-S3 TDD deviation text is outside these findings and remains immutable.

### Per-Finding Proof

#### U7-R1

- The fixed command now names `KafkaCanonicalDltFidelityIT` and uses `clean` to remove stale reports.
- Exactly seven selected reports were generated; all have zero failures, errors and skips and aggregate to 12 tests.
- The plan, ledger and acceptance record use the same seven-class selection and count.

#### U7-R2

- `KafkaCanonicalDltFidelityIT` sends a v1 record through real Kafka and observes upgraded typed content and
  exact Kafka topic/partition/offset, then exercises retry, DLT headers/payload and recovered offset.
- `KafkaLocalFirstFidelityIT` observes a committed MySQL receipt from inside the consumer before return, then
  waits until the committed group offset advances past the record.
- The seven-class Kafka gate completed at 12 / 0 / 0 / 0.

#### U7-R3

- Redis and Kafka facade tests cover success, broker mismatch, codec short-circuit, payload-before-broker
  ordering and adapter-specific `BrokerPosition`.
- `CanonicalReceiveParityTest` compares shared success data and exact exception class/message/cause across
  all §7.1 invalid-input categories and three combined-priority cases.
- The additions at `53be38d` and `b51ca44` passed first run because they characterized existing behavior;
  they are regression baselines. Focused result: 93 / 0 / 0 / 0, parity result: 52 / 0 / 0 / 0.

### Claim-to-Proof Threshold

| Claim | Scope | Required proof | Present |
| --- | --- | --- | --- |
| Shared canonical behavior | Redis and Kafka public receive facades | Shared decoder tests, facade tests and exact parity | Yes: focused 93, parity 52 |
| Real Kafka fidelity | Upgrade, position, receipt/offset, retry/DLT | Real broker plus real DB observations | Yes: seven reports, 12 tests |
| U7 regression safety | Entire Maven Reactor | Fresh full build with report aggregation | Yes: 32 modules, 632 / 0 / 0 / 0 |
| All review findings closed | U7-R1/R2/R3 | Standards and Spec re-review plus propagated docs | Yes: both axes PASS, no unexplained STALE surface |

### Propagation and Type Checks

- Authority-to-derived chain checked: approved design -> implementation plan -> code/tests -> architecture,
  abstraction and ADR -> migration guide -> acceptance -> README index -> this persisted ledger.
- Old and new codec FQNs, ownership wording, adapter Gson dependencies, active callers, manifests and
  auto-configuration override semantics were searched. Old FQNs remain only where historical evidence,
  migration instructions or retirement guards intentionally name them.
- `EventJsonCodec` remains the sole public extension SPI. `GsonEventJsonCodec` is the relocated built-in
  implementation; `TreeEventJsonCodec` is package-private and is neither a sibling SPI nor public API.
- Public API and retired TYPE/SOURCE manifests pass; no stale Javadoc relationship or duplicate public
  extension contract was found.
- U6-S2/U6-S3 acceptance rows and their historical TDD-deviation wording were not changed.

### Acceptance Trace

- Task acceptance: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u7-terminal-fidelity-performance.md`.
- Acceptance index: U7 row in `document/project-refactor-plan/acceptance/README.md`, with design, plan,
  baseline and final-code hashes.
- Persisted gates: focused 93, Redis/MySQL 45, Kafka 12, full Reactor 632, and the complete performance table.
- Process exceptions: none. First-green follow-up assertions are explicitly classified as regression
  baselines; sandbox/Maven/Docker failures are environment evidence only.

### Two-Axis Re-review

- Standards `a99b33c...53be38d`: **PASS**.
- Incremental Standards `53be38d...b51ca44`: **PASS**.
- Spec follow-up after R3: **PASS / Approved**.
- Unresolved Standards findings: none.
- Unresolved Spec findings: none.

### Closure Report

| ID | Status | Evidence | Remaining work or exception |
| --- | --- | --- | --- |
| U7-R1 | CLOSED | Corrected seven-class command; 12 / 0 / 0 / 0 | None |
| U7-R2 | CLOSED | Real Kafka upgrade/position and receipt-before-offset assertions | None |
| U7-R3 | CLOSED | Facade baselines plus 52-case exact parity; focused 93 / 0 / 0 / 0 | None |

Final review state: **0 P0, 0 P1 and 0 P2 open**.

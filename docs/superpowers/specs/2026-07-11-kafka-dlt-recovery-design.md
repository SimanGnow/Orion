# Kafka DLT + 错误恢复 K4 Design

## Context

2.1-K4 closes the Kafka consumption failure loop on top of K3. K3 deliberately left retry/DLT policy to K4: the listener throws on deserialize/consume failure without acknowledging, so the offset stays uncommitted, but the container's implicit `DefaultErrorHandler` (`FixedBackOff(0,9)`, ignores `orion.kafka.max-attempts`, no DLT) only skips the record in memory after retry exhaustion. Any later successful record's ack then commits a higher offset and permanently buries the failed record (K3 acceptance «已知遗留 #1»).

K4 lands the Kafka-shaped failure closure (capability-equivalent to redis DLQ + PEL recovery, different mechanism per ADR-0005 §2.6): explicit `DefaultErrorHandler` reading `max-attempts`, `DeadLetterPublishingRecoverer` to a dead-letter topic, `KafkaAdmin`/`NewTopic` topic provisioning gated by `autoCreate`, coordinated with K3's `MANUAL_IMMEDIATE` ack.

The implementation follows `doc/project-refactor-plan/09-execution-plan-2.1.md` §2.1-K4 and ADR-0005. It introduces no `orion-event-core`/`orion-api` SPI change, no DB migration, no received_event dependency (idempotency still inherited from `IntegrationEventHandlerInvoker`).

## Goals

- Retry a failing record up to `orion.kafka.max-attempts` deliveries, then publish it to a dead-letter topic instead of burying it.
- Publish to `{topicPrefix}{topic}{dltSuffix}`, retaining the original payload and failure-context headers.
- Let a recovered (DLT'd) record's offset advance so it is neither redelivered forever nor buried.
- Optionally auto-create business + DLT topics via `KafkaAdmin` + `NewTopic` when `orion.kafka.topic.auto-create=true` (default `false`).
- Preserve K3's `MANUAL_IMMEDIATE` ack-on-success contract and the K3 IT (no-DLT redelivery) behavior unchanged.

## Non-Goals

- Starter aggregation, dual-broker fail-fast (K5).
- Full five-scenario Fidelity IT, 5x flaky gate, container observability/metrics (K6).
- A Kafka analogue of `RedisStreamPendingRecoveryScheduler` — Kafka consumer-group offset naturally retains unprocessed records; no PEL recovery scheduler (ADR-0005 §2.6).

## Components

### `KafkaEventBusProperties` (extend)

Add `retryIntervalMs` (default `0`) feeding `FixedBackOff(interval, maxAttempts-1)`. Existing `maxAttempts=5`, `dltSuffix=".dlt"`, `topic.autoCreate/partitions/replicationFactor`, and `buildDltTopic(name)` are reused unchanged.

### `KafkaConsumerEndpointRegistrar` (seam)

Open an error-handler injection seam (K3 left `createContainer` private static with no hook). Constructor takes a nullable `CommonErrorHandler`; `createContainer` calls `container.setCommonErrorHandler(errorHandler)` when non-null. Null preserves the Spring Kafka implicit default (K3 IT path).

### `KafkaConsumerAutoConfig` (extend)

- **Error handler bean** — `@ConditionalOnBean(KafkaTemplate.class)` + `@ConditionalOnMissingBean(CommonErrorHandler.class)`:
  - `DeadLetterPublishingRecoverer(kafkaTemplate, (record, ex) -> new TopicPartition(record.topic() + dltSuffix, record.partition()))`, `setRetainExceptionHeader(true)` (default `appendOriginalHeaders=true` keeps original payload + `dlt-original-*` + `dlt-exception-*` headers).
  - `DefaultErrorHandler(recoverer, new FixedBackOff(retryIntervalMs, maxAttempts-1))`, `setCommitRecovered(true)`.
  - Conditional on `KafkaTemplate` because the DLT recoverer needs one; K3 IT imports only `KafkaConsumerAutoConfig` (no Boot `KafkaAutoConfiguration`) so no `KafkaTemplate` exists there → bean skipped → K3 behavior unchanged. Production (starter-kafka) has Boot's `KafkaTemplate` → DLT active.
- **`KafkaAdmin` bean** — `@ConditionalOnProperty(orion.kafka.topic.auto-create=true)` + `@ConditionalOnMissingBean(KafkaAdmin.class)`, bootstrap resolved like the consumer factory (`orion.kafka.bootstrap-servers` override else `spring.kafka.*`). Lets Boot's `KafkaAdmin` win in production; Orion's provides one for the K4 IT (no Boot KafkaAutoConfig).
- **`KafkaTopicProvisioner` bean** — wires admin + topicProvider + properties.
- Registrar bean now injects `ObjectProvider<CommonErrorHandler>` and passes `getIfAvailable()`.

### `KafkaTopicProvisioner` (new)

`SmartInitializingSingleton`. When `autoCreate=true`, builds one business `NewTopic` and one DLT `NewTopic` per logical topic from `topicProvider.getTopics()` (using `buildTopic`/`buildDltTopic`, `partitions`, `replicationFactor`) and calls `kafkaAdmin.createOrModifyTopics(...)`. No-op when `autoCreate=false`. Programmatic `createOrModifyTopics` (not dynamic `NewTopic` bean registration) so the NewTopic set is unit-testable.

## Failure Semantics

| Stage | Outcome | Offset |
| --- | --- | --- |
| Decode + consume succeed | Listener acks | Committed (K3, unchanged) |
| Failure within retry limit | Error handler seeks back, redelivers; no commit | Not advanced (criterion ②) |
| Failure exhausted | Recoverer publishes to DLT; `commitRecovered=true` | Advanced past recovered record (criterion ①⑥) |
| Normal consumption | No exception, no DLT | Committed, DLT empty (criterion ④) |

`commitRecovered=true` is the essential setting under `MANUAL_IMMEDIATE` + listener-acks-on-success: without it a recovered record's offset would not advance and the record would be redelivered → infinite DLT loop. The Testcontainers IT pins this (asserts exactly one DLT message per persistently-failing record).

## Kafka vs Redis Capability Mapping

| Concern | Redis (P0-7) | Kafka (K4) |
| --- | --- | --- |
| Retry ceiling | `max-delivery-count=5` (PEL) | `FixedBackOff(interval, maxAttempts-1)` ≈ 5 deliveries |
| Dead letter | `.dlq` stream via `DeadLetterPublisher` | DLT topic via `DeadLetterPublishingRecoverer` |
| Recovery scheduler | `RedisStreamPendingRecoveryScheduler` | N/A — offset + `DefaultErrorHandler` |
| Post-DLT offset | `XACK` original entry | `commitRecovered=true` advances offset |

## Verification

- Unit/slice (no broker): properties binding; registrar attaches/skips error handler; error handler assembled as `DefaultErrorHandler`+DLT+`FixedBackOff`+`commitRecovered=true` when `KafkaTemplate` present, absent otherwise; topic provisioner builds correct NewTopic set for `autoCreate` true/false.
- Testcontainers IT (real broker, no mocks): persistent failure → DLT; within-limit redelivery without offset advance; DLT retains payload + failure header; normal consumption no DLT; recovered record offset advances (no infinite redelivery); `autoCreate=true` creates business + DLT topics.
- K3 IT regression: `KafkaConsumerManualAckIT` stays green (no `KafkaTemplate` → no K4 error handler → K3 behavior).
- Architecture boundary + enforcer: `eventBusKafkaOnlyAllowedDeps` stays green (`KafkaAdmin`/`NewTopic`/error-handler classes are spring-kafka / transitive kafka-clients, already allow-listed).
- Full reactor `mvn clean install -DskipTests` for regression.

## Open Verification Points (pinned by IT)

- `FixedBackOff` off-by-one: IT counts handler invocations == `maxAttempts` before DLT; adjust `N` if `maxAttempts±1` and record as design deviation.
- `commitRecovered` + `MANUAL_IMMEDIATE` commit mechanics: IT asserts one DLT message per failing record (grows without bound if the setting is wrong).

## Dependency Note

K4 builds on the completed K3 branch (`refactor/2.1-k3-kafka-consumer`, tip `a1d792c`), per the chained-refactor-branch convention (not `main`). K3's K2/K1 dependencies are already on this branch.

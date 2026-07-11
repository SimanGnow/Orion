# Kafka Consumer K3 Design

## Context

2.1-K3 adds the Kafka integration-event consumption path on top of the K1 module skeleton and K2 publisher. It must preserve the existing Redis consumer contract without sharing Redis-private implementation classes, introduce no event-core or API SPI changes, and leave retry/DLT policy to K4.

The implementation follows `doc/project-refactor-plan/09-execution-plan-2.1.md` section 2.1-K3 and ADR-0005.

## Goals

- Decode Kafka records into typed `IntegrationEventData<IntegrationEvent>` values.
- Upgrade versioned records through `EventJsonCodec.decodeToLatest` before dispatch.
- Preserve legacy records through `topic -> IntegrationEventTypeResolver -> decode` without upgrading.
- Dynamically register one manual-ack Kafka listener container per topic.
- Commit an offset only after typed deserialization and `IntegrationEventConsumer.consume` both succeed.
- Reuse `IntegrationEventHandlerInvoker` idempotency without any Kafka adapter dependency on `received_event` persistence.

## Non-Goals

- Retry backoff, `DefaultErrorHandler`, DLT publication, and topic administration belong to K4.
- Starter aggregation and dual-broker fail-fast belong to K5.
- The full five-scenario Kafka fidelity suite and five-run flaky gate belong to K6.

## Components

### `KafkaReceivedIntegrationEventData`

A mutable receive-side carrier implementing `IntegrationEventData<IntegrationEvent>`. It holds event id, timestamp, Kafka topic, and the typed payload. It contains no persistence or broker behavior.

### `KafkaIntegrationEventDeserializer`

The deserializer accepts a `ConsumerRecord<String, String>` and an optional `IntegrationEventTypeResolver`.

- Metadata comes from the record value envelope (`eventId`, `timestamp`) and `record.topic()`.
- When both `eventType` and `schemaVersion` headers are present, the payload is decoded with `EventJsonCodec.decodeToLatest`.
- A versioned decode failure never falls back to legacy decoding, preventing silent schema downgrade.
- Without complete version headers, the legacy path resolves the event class from the Kafka topic and calls `EventJsonCodec.decode`.
- Blank, malformed, unresolved, or undecodable input produces data with a null payload. The listener treats that as failure.

Header lookup uses the last header value, matching Kafka's duplicate-header semantics and the producer's append behavior.

### `KafkaIntegrationEventListener`

The listener implements Spring Kafka's acknowledging message-listener contract. It deserializes the record, rejects a null payload, delegates to `IntegrationEventConsumer`, and calls `Acknowledgment.acknowledge()` only after the consumer returns normally.

Deserializer and consumer failures propagate from the listener. No exception is swallowed and no acknowledgment is issued. K3 therefore keeps the offset uncommitted; K4 can attach its error handler without changing listener semantics.

### `KafkaConsumerEndpointRegistrar`

The registrar owns one `ConcurrentMessageListenerContainer<String, String>` per topic supplied by `IntegrationEventTopicProvider`. Each container uses `AckMode.MANUAL_IMMEDIATE`, the configured consumer group, and the shared `KafkaIntegrationEventListener`. The registrar starts and stops all containers as a Spring lifecycle component.

Per-topic containers are preferred over one multi-topic container because they match the execution plan's endpoint model, give each topic an explicit lifecycle/debugging boundary, and allow K4 to attach one consistent error handler to all endpoints.

### `KafkaConsumerAutoConfig`

Consumer auto-configuration is conditional on `IntegrationEventConsumer`. It wires the deserializer, listener, consumer factory, and endpoint registrar from existing Kafka properties and Spring Boot Kafka configuration. It does not create topics or configure retry/DLT behavior.

## Failure Semantics

| Stage | Outcome | Offset |
| --- | --- | --- |
| Typed decode succeeds and consumer succeeds | Acknowledge immediately | Committed |
| Record/envelope/header decode fails | Throw; K4 handles later | Not committed |
| Topic cannot resolve a legacy type | Throw because payload is null | Not committed |
| Consumer/handler throws | Propagate; K4 handles later | Not committed |

## Verification

- Unit tests cover versioned upgrade, legacy decode, incomplete headers, no downgrade on versioned failure, and receive metadata.
- Listener tests prove acknowledge-after-success and no-ack on decode/consumer failure.
- Configuration/lifecycle tests prove one container per topic and `MANUAL_IMMEDIATE` mode.
- A Testcontainers Kafka integration test proves successful offset commit and failure redelivery/non-advance.
- Existing `IntegrationEventHandlerInvoker` idempotency coverage is reused with a duplicate Kafka delivery scenario; the adapter remains free of repository imports.
- Existing architecture boundary tests guard the Kafka module dependency surface.

## Dependency Note

The K2 commits are not yet on `main`, so `refactor/2.1-k3-kafka-consumer` is intentionally based on the completed K2 branch. This preserves the declared K3 dependency and avoids duplicating or cherry-picking K2 production code.

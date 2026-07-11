# Kafka Consumer K3 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add typed, upgrade-aware Kafka event consumption with per-topic manual-ack containers and inherited handler idempotency.

**Architecture:** A Kafka-private deserializer mirrors the Redis versioned/legacy contract, an acknowledging listener owns the consume-then-ack boundary, and a lifecycle registrar owns one `ConcurrentMessageListenerContainer` per discovered topic. K4 retry/DLT policy is excluded.

**Tech Stack:** Java 21, Spring Kafka 3.2.5, Spring Boot auto-configuration, Gson, JUnit 5, AssertJ, Mockito, Testcontainers Kafka 2.0.5.

---

### Task 1: Typed receive data and dual-path deserializer

**Files:**
- Create: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/KafkaReceivedIntegrationEventData.java`
- Create: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/codec/KafkaIntegrationEventDeserializer.java`
- Modify: `orion-event-bus-kafka/pom.xml`
- Create: `orion-event-bus-kafka/src/test/java/com/orion/eventbus/kafka/codec/KafkaIntegrationEventDeserializerTest.java`

- [x] **Step 1: Add module test dependencies and write failing tests**

Add JUnit, AssertJ, and Mockito as test dependencies and enforcer allowances. Cover:

```java
@Test void versionedRecordUsesDecodeToLatestAndReturnsTypedPayload() { }
@Test void legacyRecordResolvesRecordTopicAndUsesDecode() { }
@Test void versionedDecodeFailureDoesNotFallBackToLegacy() { }
@Test void incompleteVersionHeadersUseLegacyPath() { }
@Test void metadataComesFromEnvelopeAndKafkaTopic() { }
```

- [x] **Step 2: Run the test and verify RED**

```bash
mvn -pl orion-event-bus-kafka -am -Dtest=KafkaIntegrationEventDeserializerTest -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: compilation fails because the codec classes do not exist.

- [x] **Step 3: Implement the minimal codec**

```java
public final class KafkaIntegrationEventDeserializer {
    public KafkaIntegrationEventDeserializer(EventJsonCodec codec) { }
    public KafkaReceivedIntegrationEventData deserialize(
            ConsumerRecord<String, String> record,
            IntegrationEventTypeResolver resolver) { }
}
```

`KafkaReceivedIntegrationEventData` implements `IntegrationEventData<IntegrationEvent>`. Parse metadata from the K2 JSON envelope and topic from `record.topic()`. A complete last-header pair `eventType/schemaVersion` calls `decodeToLatest`; versioned failure leaves payload null and never falls back. Otherwise resolve the record topic and call `decode`.

- [x] **Step 4: Re-run Task 1 tests and verify GREEN**

Expected: five tests pass.

### Task 2: Manual acknowledging listener

**Files:**
- Create: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/KafkaIntegrationEventListener.java`
- Create: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/KafkaIntegrationEventConsumptionException.java`
- Create: `orion-event-bus-kafka/src/test/java/com/orion/eventbus/kafka/KafkaIntegrationEventListenerTest.java`

- [x] **Step 1: Write failing listener tests**

```java
@Test void successfulConsumeAcknowledgesExactlyOnce() { }
@Test void nullTypedPayloadThrowsAndDoesNotAcknowledge() { }
@Test void consumerFailurePropagatesAndDoesNotAcknowledge() { }
```

- [x] **Step 2: Run the listener test and verify RED**

```bash
mvn -pl orion-event-bus-kafka -am -Dtest=KafkaIntegrationEventListenerTest -Dsurefire.failIfNoSpecifiedTests=false test
```

- [x] **Step 3: Implement consume-then-ack**

```java
KafkaReceivedIntegrationEventData data = deserializer.deserialize(record, typeResolver);
if (data.getPayload() == null) {
    throw new KafkaIntegrationEventConsumptionException(record.topic(), record.offset());
}
eventConsumer.consume(data);
acknowledgment.acknowledge();
```

Do not catch codec/consumer exceptions and do not acknowledge in `finally`.

- [x] **Step 4: Run codec and listener tests and verify GREEN**

```bash
mvn -pl orion-event-bus-kafka -am -Dtest='KafkaIntegrationEventDeserializerTest,KafkaIntegrationEventListenerTest' -Dsurefire.failIfNoSpecifiedTests=false test
```

### Task 3: Per-topic endpoint registrar and consumer auto-configuration

**Files:**
- Create: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/config/KafkaConsumerEndpointRegistrar.java`
- Create: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/config/KafkaConsumerAutoConfig.java`
- Create: `orion-event-bus-kafka/src/test/java/com/orion/eventbus/kafka/config/KafkaConsumerEndpointRegistrarTest.java`

- [x] **Step 1: Write failing registrar tests**

```java
@Test void createsOneManualImmediateContainerPerPrefixedTopic() { }
@Test void startAndStopControlEveryContainer() { }
@Test void consumerConfigurationDisablesAutoCommitAndUsesConfiguredGroup() { }
```

- [x] **Step 2: Run the registrar test and verify RED**

```bash
mvn -pl orion-event-bus-kafka -am -Dtest=KafkaConsumerEndpointRegistrarTest -Dsurefire.failIfNoSpecifiedTests=false test
```

- [x] **Step 3: Implement registrar and auto-configuration**

For each logical topic create:

```java
ContainerProperties cp = new ContainerProperties(properties.buildTopic(topic));
cp.setGroupId(properties.getConsumerGroupOrDefault());
cp.setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
cp.setMessageListener(listener);
var container = new ConcurrentMessageListenerContainer<String, String>(consumerFactory, cp);
```

The registrar implements idempotent `SmartLifecycle.start/stop`. Auto-config is after publisher auto-config and conditional on `IntegrationEventConsumer`. Consumer properties include string deserializers, configured bootstrap servers/group, and `enable.auto.commit=false`. Do not add K4 error handlers or topic administration.

- [x] **Step 4: Run all Kafka module tests and verify GREEN**

```bash
mvn -pl orion-event-bus-kafka -am test
```

### Task 4: True Kafka offset and idempotency integration test

**Files:**
- Modify: `orion-integration-test/pom.xml`
- Create: `orion-integration-test/src/test/java/com/orion/it/fixture/KafkaContainerFixture.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaConsumerManualAckIT.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaRedisDeserializerParityTest.java`

- [x] **Step 1: Add `testcontainers-kafka` and write the failing IT**

Use a static `@Container`, explicit topic creation, K3 auto-config, a real `IntegrationEventHandlerInvoker`, and a repository fake that throws `DataIntegrityViolationException` for a duplicate `(consumerId,eventId)`.

```java
@Test void successCommitsOffsetAndDispatchesTypedHandler() { }
@Test void handlerFailureDoesNotAdvanceOffsetAndRecordIsRedelivered() { }
@Test void duplicateEventIdForSameConsumerInvokesHandlerOnce() { }
```

The parity test builds the Kafka and Redis deserializers with equivalent real codecs/registry/upgrader chains and covers:

```java
@Test void versionedKafkaHeadersAndRedisEnvelopeUpgradeToEquivalentPayloads() { }
@Test void legacyKafkaRecordAndRedisEnvelopeDecodeToEquivalentPayloads() { }
```

- [x] **Step 2: Run the IT and verify RED**

```bash
mvn -pl orion-integration-test -am -Dtest='KafkaConsumerManualAckIT,KafkaRedisDeserializerParityTest' -Dsurefire.failIfNoSpecifiedTests=false test
```

- [x] **Step 3: Correct only K3 lifecycle/group/serialization wiring exposed by the broker**

Do not add `DefaultErrorHandler`, retries, DLT, `KafkaAdmin`, or `NewTopic`.

- [x] **Step 4: Re-run the tests and verify three broker tests plus two parity tests GREEN**

### Task 5: Boundaries, reactor gate, and acceptance

**Files:**
- Modify if required: `orion-integration-test/src/test/java/com/orion/it/arch/InfrastructureSplitBoundaryTest.java`
- Create: `doc/project-refactor-plan/acceptance/2.1-k3-kafka-consumer.md`
- Modify: `doc/project-refactor-plan/acceptance/README.md`

- [x] **Step 1: Run focused boundary and module verification**

```bash
mvn -pl orion-integration-test -am -Dtest='InfrastructureSplitBoundaryTest,KafkaConsumerManualAckIT,KafkaRedisDeserializerParityTest,ReceivedEventIdempotencyIT' -Dsurefire.failIfNoSpecifiedTests=false test
mvn -pl orion-event-bus-kafka -am verify
```

- [x] **Step 2: Run full reactor compilation**

```bash
mvn clean install -DskipTests
```

- [x] **Step 3: Write K3 acceptance documentation**

Map all six K3 criteria to concrete tests and results. Record K4 retry/DLT and K6 full cross-adapter fidelity as downstream scope, then add K3 to the acceptance index.

- [x] **Step 4: Verify final diff**

```bash
git diff --check
git status --short
git diff --stat HEAD~1
```

Expected: only K3 design/code/tests/acceptance changes and no whitespace errors.

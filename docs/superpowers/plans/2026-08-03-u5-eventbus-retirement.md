# U5 EventBus Retiring Implementation Plan

> **For agentic workers:** Use the repository TDD workflow. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Retire `EventBus` as an active publishing port and migrate the neutral broker adapter to `EventTransport`.

**Architecture:** `DurableEventPublisher` remains the only active publication port. A short-lived deprecated
`EventBus` facade, bean, and two listener constructors remain solely for source compatibility. The outbound
broker seam moves from `com.orion.event.bus.EventBusImplementation` to
`com.orion.event.transport.EventTransport` with `transportTarget()` and `send(OutboxDelivery)`.

**Tech Stack:** Java 21, Maven multi-module reactor, JUnit 5, AssertJ, Spring Boot, ArchUnit/source guards.

---

## Task 1: Add the retirement guard and prove RED

**Files:**
- Create: `orion-integration-test/src/test/java/com/orion/it/arch/EventBusRetirementGuardTest.java`

- [x] Assert the old transport source files are absent and the new `EventTransport` and exception files exist.
- [x] Assert old FQNs are absent from active Java/POM sources, excluding the guard and the explicitly retained
      deprecated compatibility declarations.
- [x] Assert `EventTransport` exposes exactly `transportTarget` and `send` for the transport contract.
- [x] Assert `EventBus`, `EventBusConfig.eventBus`, and both `EventPublisherListener` EventBus constructors
      carry `@Deprecated(forRemoval = true)`.
- [x] Run the guard before production edits and record the expected failures.

Run:
`mvn -q -pl orion-integration-test -am -Dtest=EventBusRetirementGuardTest -Dsurefire.failIfNoSpecifiedTests=false test`

Expected: RED because the old transport types and active EventBus references still exist.

## Task 2: Migrate the transport seam

**Files:**
- Create: `orion-event-core/src/main/java/com/orion/event/transport/EventTransport.java`
- Create: `orion-event-core/src/main/java/com/orion/event/transport/TransportTargetMismatchException.java`
- Delete: `orion-event-core/src/main/java/com/orion/event/bus/EventBusImplementation.java`
- Delete: `orion-event-core/src/main/java/com/orion/event/bus/TransportTargetMismatchException.java`
- Modify: Kafka/Redis adapters, Outbox channel publisher, Spring starter wiring, tests, and architecture guards.

- [x] Move imports and type references to `EventTransport`.
- [x] Rename `type()` to `transportTarget()` and `publish(OutboxDelivery)` to `send(OutboxDelivery)`.
- [x] Preserve target mismatch fail-loud/park behavior and snapshot-only routing.
- [x] Run transport, Outbox, Kafka, Redis, and architecture tests.

## Task 3: Retire active EventBus usage and migrate test support

**Files:**
- Modify: `orion-spring-boot-starter-core/.../EventBusConfig.java`
- Modify: `orion-spring/.../EventPublisherListener.java`
- Delete: `orion-test-support-core/.../FakeEventBus.java`
- Create: `orion-test-support-core/.../FakeDurableEventPublisher.java`
- Modify: tests and `DomainEventDataSnapshot` comments.

- [x] Mark the compatibility interface, bean method, and two constructors with `@Deprecated(forRemoval = true)`.
- [x] Remove all active `EventBus` injection and usage; retain only the four explicit compatibility declarations.
- [x] Make the fake implement `DurableEventPublisher.publishAll` and record event data batches.
- [x] Update tests to call `DurableEventPublisher` directly.

## Task 4: Update U5/U6 compatibility records

**Files:**
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`
- Modify: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u5-integration-bus-retirement.md`
- Modify: `document/project-refactor-plan/acceptance/README.md` if the index needs a follow-up entry.

- [x] Record this as the U5 compatibility-window closure batch.
- [x] State that deprecated declarations are temporary and must be deleted with U6/U5 window closure.
- [x] Remove contradictory claims that this batch has already reached zero deprecated declarations.

## Task 5: Verify and close

- [x] Run the focused guard and affected module tests.
- [x] Run full reactor test-compile and tests with the repository’s configured Java/agent settings.
- [x] Run `git diff --check` and a final `rg` for old transport FQNs and active EventBus references.
- [x] Append verification evidence to the U5 acceptance record.

# U4 Neutral Consumption and Receipt Design

> Status: **Approved** (owner confirmed option A on 2026-08-01)
>
> Parent decisions: [ADR-0008](../../../document/project-refactor-plan/adr/0008-unified-event-model-and-bus.md),
> [unified event bus kickoff design](./2026-07-30-unified-event-bus-merge-kickoff-design.md), and
> [2.x unified bus execution plan](../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md) §U4.

## 1. Goal

U4 builds the neutral receive half that matches U3's neutral send half. A canonical wire message carrying a pure
`DomainEvent` must complete this path on both Redis and Kafka:

```text
canonical wire envelope
  -> strict neutral decode and upgrade
  -> adapter broker position attachment
  -> shared DomainEventHandler dispatch
  -> broker-only envelope handlers (projection/checkpoint)
  -> receipt transaction commit
  -> ACK / offset commit
```

U4 keeps distributed routing closed. It adds capability only; U2 activates `DISTRIBUTED`, U5 removes the Integration
family, and U6 activates `LOCAL_FIRST` after its receipt constraints are satisfied.

## 2. Chosen architecture

The approved option is a **strict canonical neutral receive kernel with a shared payload registry, a broker envelope
plane, and a temporary legacy dual-read path**.

Rejected alternatives:

- Widening the old `IntegrationEventData` hierarchy to `DomainEvent` would leave misleading public contracts and force a
  second public break in U5.
- Combining U4 and U5 would remove the bounded legacy-read window and violate the fixed `U4 -> U2 -> U5` sequence.

## 3. Neutral receive contracts

Neutral receive contracts live under `com.orion.event.core.receive`; no new type is added under an `integration`
package.

### 3.1 `ReceivedEventEnvelope`

`ReceivedEventEnvelope<T extends DomainEvent>` is an immutable record implementing `EventData<T>` with these fields:

| Field | Required | Source | Meaning |
| --- | --- | --- | --- |
| `eventId` | yes | wire root | Envelope identity |
| `timestamp` | yes | wire root | Publication timestamp |
| `eventType` | yes | wire root | Logical registry type, never a Java `Class` |
| `schemaVersion` | positive | wire root | Source schema version |
| `topic` | yes | wire root | Logical broker topic, without adapter prefix |
| `partitionKey` | yes | wire root | Ordering key |
| `originConsumerId` | nullable | wire root | U6 diagnostic metadata only |
| `payload` | yes | upgraded decode | Typed `DomainEvent` |
| `brokerPosition` | conditionally | receive adapter | Required for adapter canonical input and projections; nullable only for legacy direct invocation; never serialized into the wire envelope |

The structural constructor rejects null payload/timestamp, blank required strings, and non-positive versions. The
canonical factory additionally requires a non-null position and `eventId.equals(payload.getId())`. A legacy factory
may preserve a historical envelope/payload ID mismatch and may carry a null position when the old invoker is called
directly rather than by a broker listener. Receipt identity remains `payload.getId()` until the legacy path is deleted
in U5. `ProjectionReceivedEventHandler` always rejects a null position before any side effect.

### 3.2 `BrokerPosition`

The neutral `BrokerPosition` value contains `shard`, `position`, and `Kind` (`KAFKA_OFFSET` or `REDIS_RECORD_ID`). It
provides Redis and Kafka factories equivalent to today's `SimpleBrokerPosition` semantics. The adapter derives it from
the Redis stream record or Kafka `ConsumerRecord`; it is not trusted from JSON.

### 3.3 Ports

- `ReceivedEventConsumer.consume(ReceivedEventEnvelope<? extends DomainEvent>)` is the Redis/Kafka listener port.
- `ReceivedEventHandler<E extends DomainEvent>` receives the full envelope. It is reserved for broker-only concerns
  that need transport metadata, primarily asynchronous projections and checkpoints.
- `EventTopicProvider.getTopics()` exposes neutral subscription topics to Redis/Kafka configuration.

These ports depend only on `orion-api` contracts and neutral `orion-event-core` values.

## 4. Canonical and legacy decoding

### 4.1 Format discrimination

U3 canonical JSON always contains a non-blank root `partitionKey`; the historical Integration envelope does not.
Historical `GenericIntegrationEventData` may contain a root `topic`, so topic is not a safe discriminator. U4 therefore
uses root `partitionKey` as the only canonical marker:

- root `partitionKey` is present: canonical branch, where all canonical fields are required;
- root `partitionKey` is absent: legacy branch, retained only through U4 and removed in U5.

Once a message selects the canonical branch, any failure is terminal for that attempt and **must not fall back to
legacy. A canonical-shaped body with its sole format marker removed is intentionally indistinguishable from legacy and
is treated as legacy; the fail-closed guarantee applies after the canonical marker is present. U5 removes that ambiguity
by deleting the legacy branch. Introducing an explicit wire-format marker is deferred because U3's already accepted
wire contract does not contain one.

### 4.2 Canonical branch

Both adapters read `eventId`, `timestamp`, `eventType`, `schemaVersion`, `topic`, `partitionKey`,
`originConsumerId`, and `payload` from the JSON root. Kafka headers are not required; U3's neutral Kafka publisher puts
metadata in the body.

The payload JSON is passed to `EventJsonCodec.decodeToLatest`. The result must implement `DomainEvent`. The decoder then
validates the canonical envelope and attaches the adapter-derived `BrokerPosition`.

Body and broker metadata must agree. Redis requires the actual stream key to equal the configured prefix plus body
`topic`. Kafka requires the logical record topic to equal body `topic` and the record key to equal body `partitionKey`.
Any mismatch fails closed; the body cannot redirect an already-routed record and broker metadata cannot silently
override the immutable snapshot.

Missing/invalid metadata, a failed upgrade, a non-`DomainEvent` result, or an ID mismatch fails closed:

- Redis leaves the record unacknowledged for PEL recovery and eventual DLQ handling.
- Kafka throws so the existing error handler and DLT policy apply.

### 4.3 Legacy branch

The current Redis topic-to-type and Kafka header/topic fallback behavior remains available for already in-flight
Integration messages. A successfully decoded legacy payload is normalized into a neutral envelope before dispatch
using this exact derivation:

- `eventId`: legacy envelope ID;
- `timestamp`: legacy envelope timestamp;
- `eventType`: root `eventType` when non-blank, otherwise decoded payload class FQCN;
- `schemaVersion`: positive root `schemaVersion` when present, otherwise `1`;
- `topic`: non-blank legacy root topic, otherwise the legacy payload topic;
- `partitionKey`: non-blank Kafka record key, otherwise non-blank payload `arId`, otherwise payload ID;
- `originConsumerId`: `null`;
- `brokerPosition`: adapter-derived for broker listeners, nullable only for direct old-invoker calls.

These derived values must satisfy the neutral envelope's structural validation. Legacy normalization deliberately does
not require envelope ID to equal payload ID, preserving current receipt behavior. Legacy decode failures retain today's
PEL/DLT behavior. U4 adds no legacy feature and no new bridge SPI; U5 deletes the entire branch and its Integration
contracts.

Redis and Kafka share a conformance test suite proving equivalent canonical fields, upgrade behavior, strict failure,
and position fidelity.

## 5. Topic discovery

The subscription catalog must discover pure event contracts, not only `IntegrationEvent` subclasses.

During U4 the existing Spring `TopicRegistry` also implements `EventTopicProvider` and scans concrete `DomainEvent`
classes. A class contributes a canonical subscription topic only when it declares
`@Published(delivery = DISTRIBUTED|LOCAL_FIRST)` with a non-blank topic. Manual topics remain supported. The old
Integration topic-to-class mapping stays only for the legacy decoder and is removed in U5.

This closes the false-green case where a decoder can handle a pure `DomainEvent` but no listener subscribes to its
topic.

## 6. Shared payload handler registry

`DomainEventHandler<E>` is the single business payload-handler contract. `DomainEvent#getArId()` and `getVersion()`
default to `null`; neutral receipt, dispatch, topic discovery, and projection registration must not require aggregate
metadata. The receive-side partition key comes from the canonical wire snapshot, not from recomputing `arId`.

`EventHandlerRegistry` in `orion-event-core` owns the exact-class handler map, generic type resolution, ordering, and
dispatch. Both invokers delegate to the same registry instance:

- local `EventHandlerInvoker` unwraps an `EventData<? extends DomainEvent>` and dispatches its payload;
- Spring `ReceivedEventHandlerInvoker` dispatches the received payload inside the receipt transaction.

The P3-era registration guard that rejects `IntegrationEvent` subtypes is removed. The starter registers each
`DomainEventHandler` exactly once into the shared registry. During U4, the existing Integration invoker adapts its
existing handler registrations into this registry and delegates consumption to the neutral invoker. It does not add a
new compatibility interface and is physically deleted in U5.

Broker-only `ReceivedEventHandler` registrations are held separately by `ReceivedEventHandlerInvoker`. They are not
business payload handlers and are not silently treated as local handlers.

## 7. Receipt and transaction semantics

The repository moves from `orion-core/com.orion.core.event.integration` to
`orion-event-core/com.orion.event.core.receive` and breaks directly to:

```java
void save(EventData<? extends DomainEvent> eventData, String consumerId);
boolean exists(String consumerId, String eventId);
```

No old-signature bridge is provided. The owner has confirmed that there are no external implementations.

`received_event` schema and `(consumer_id, event_id)` uniqueness stay unchanged. Receipt identity remains
`payload.getId()`; canonical input guarantees it equals the envelope ID.

`ReceivedEventHandlerInvoker.consume` is one Spring transaction with this order:

1. Reject a null envelope or payload.
2. If `exists(consumerId, payload.getId())`, return successfully so the listener can ACK.
3. Insert and flush the receipt so the database uniqueness constraint arbitrates before any handler side effect.
4. Dispatch shared payload handlers in order.
5. Dispatch broker-only envelope handlers in order.
6. Commit; only then may the listener ACK/commit its position.

No-handler messages still record a receipt, preserving current behavior. A handler or checkpoint exception rolls back
all same-datasource JPA work, including the receipt. Mongo and other heterogeneous stores retain ADR-0006's idempotent
retry boundary.

`JpaReceivedEventRepository` uses `saveAndFlush` (or an equivalent explicit flush) for step 3. If concurrent inserts
race, the unique-key loser therefore loses before handler dispatch, must not pretend to have committed in a
rollback-only transaction, propagates the failure, and is broker-redelivered. The subsequent `exists` check completes
cleanly and permits ACK.

## 8. Projection migration

U4 adds `ProjectionReceivedEventHandler<E extends DomainEvent>`, which:

- verifies `brokerPosition` before invoking the projection;
- invokes the projection;
- writes the checkpoint from the neutral position;
- runs in the neutral invoker's receipt transaction.

`AsyncProjectionRegistrar` accepts only a concrete `DomainEvent` contract explicitly marked
`@Published(DISTRIBUTED|LOCAL_FIRST)`. Local-only, unannotated, raw, interface, or abstract event bindings fail fast or
are rejected according to the existing registrar contract. Starter-JPA assembles the neutral invoker and registrar
without changing checkpoint persistence semantics.

## 9. `LOCAL_FIRST` safety constraint

The current receipt is per `(consumerId,eventId)` and gates the whole handler set. A broker-only envelope handler is not
present on the local leg. If such a binding were allowed for a `LOCAL_FIRST` event, a local receipt could cause the
broker leg to skip the asynchronous projection permanently.

Therefore U6 must fail startup when a `LOCAL_FIRST` event has a broker-only `ReceivedEventHandler` binding. Supporting
that combination later requires a separate ADR for per-binding receipt identities (or another model that proves equal
handler sets); it must not be approximated with origin headers or ordering assumptions.

This owner-approved rule supersedes ADR-0006 §2.6's earlier statement that the Redis leg of a `LOCAL_FIRST` event may
directly drive a C3a asynchronous projection. ADR-0006, ADR-0008, the umbrella design, and the execution plan must be
reconciled in U4 documentation so no effective document simultaneously requires and forbids the binding.

This restriction does not affect `DISTRIBUTED` asynchronous projections or shared `DomainEventHandler` registrations.

## 10. Module and task boundaries

U4 must:

- add neutral receive contracts and implementations;
- switch Redis/Kafka listeners, recovery, topic provisioning, decode, position, and ACK entry points to them;
- remove Redis/Kafka adapters' Maven and source dependency on `orion-core`;
- migrate repository production implementations and callers to the neutral SPI;
- make pure canonical `DomainEvent` receipt and projection paths executable;
- preserve route isolation: no U2 writer activation, no V062, no LOCAL_FIRST receipt sharing;
- preserve legacy Integration fidelity until U5;
- add no `@Deprecated` or new shim.

U5 still owns physical deletion of `IntegrationEvent`, `IntegrationEventData`, Integration handlers/consumers/invokers,
the dual buses, legacy codec/fallback paths, and old fixtures.

U6 still owns shared LOCAL/broker receipts, exact consumer identity validation, the missing-repository startup guard,
and activation of `LOCAL_FIRST`, including the broker-only-handler fail-fast in §9.

## 11. Verification gates

U4 is accepted only when all of the following are proven:

1. The same headerless U3 canonical JSON decodes on Redis and Kafka to equivalent neutral envelopes containing a pure
   `DomainEvent`, with correct upgrade and exact adapter position.
2. Any message carrying the canonical root `partitionKey` marker but missing/invalid/unknown/non-domain metadata fails closed and
   never enters legacy decode.
3. Raw Redis/Kafka canonical messages execute typed `DomainEventHandler`, save the same envelope through the neutral
   repository, and ACK only after commit.
4. Same-consumer replay is skipped; different consumers each process once; concurrent first-arrival wins through the
   database uniqueness constraint and loser redelivery.
5. Neutral Redis/Kafka projection paths preserve pre-side-effect position validation, checkpoint fidelity, and rollback;
   legacy direct invocation without a position remains valid for non-projection payload handlers.
6. Existing legacy Integration Redis/Kafka fidelity remains green until U5.
7. Redis/Kafka production source and POMs have no `orion-core` dependency.
8. No distributed route activation, V062 migration, new compatibility bridge, or `@Deprecated` is introduced.
9. The 2.3 migration guide records the repository SPI break and new event/handler/receive contracts.
10. Redis stream/body topic, Kafka record/body topic, and Kafka key/body partition-key mismatches fail closed.

## 12. Deferred work

- U4 may leave the current Gson tree plus codec double parse and duplicated Redis/Kafka canonical root validation in
  place. Parity guards cover success, malformed fields, upgrade, and no-legacy-fallback behavior. After U5 removes the
  legacy decoder family, U7 owns extraction of a shared Gson receive-codec module; `orion-event-core` remains
  JSON-library-free and adapters retain only broker-specific checks/positions. U7 also removes double parsing if the
  measured budget fails.
- Per-binding receipt identities and strict local-then-distributed sequencing require separate ADRs.

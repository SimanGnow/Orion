# U6-S4a Pre-commit Review Remediation Closure Ledger

## Scope

- Review baseline: local `main` at `7da6252`; final code commit `9b2d96b` on `refactor/2x-u6-s4a-local-first-activation`.
- Remediation range: five initial findings plus four final-audit evidence/ordering findings; no U6-S4b compatibility retirement, schema, or Flyway work.
- Original review source: 2026-08-17 read-only S4a scope/spec audit.
- Applicable standards/specs: approved LOCAL_FIRST design, U6 master execution plan S4a, Orion refactor workflow.
- Verification commands: focused unit/context tests, real MySQL/Redis/Kafka Testcontainers matrix, architecture guards, JDK 21 full Reactor.
- Bounded assumptions: findings are implementation/test-proof gaps inside the approved fail-closed topology; no new public port or receipt identity model is introduced.
- Canonical source for changed decisions: `docs/superpowers/specs/2026-08-12-u6-local-first-safe-activation-design.md` and master plan S4a.
- Repository acceptance rules: code and acceptance documentation are separate commits; final evidence is persisted in the S4a acceptance record and index.

## Finding Ledger

| ID | Priority | Observation | Required invariant | Root cause | Change class | Decision | Direct surface | Propagated surface | Proof | Exception | Disposition owner/approval | Status |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| S4A-P1-01 | P1 | Capability can enable while a custom `OutboxChannelPublisher` bypasses the shared receipt executor. | Enabled capability proves the actual LOCAL Outbox path uses the canonical local dispatcher, unique shared receipt executor and canonical transport. | Capability inspected component presence, not the assembled publisher path. | Implementation / topology | Require one default publisher with matching opaque dispatcher/executor/transport identities. | capability auto-config; default publisher | topology matrix and acceptance | Missing/custom/mismatched publisher contexts plus happy-path identity proof. | None | Approved S4a fail-closed topology | CLOSED |
| S4A-P1-02 | P1 | A custom planner can keep eventId/channel/origin but replace envelope data between LOCAL_FIRST rows. | Both planned rows preserve the exact input envelope snapshot and cannot diverge in payload, type, timestamp or aggregate identity. | Runtime validation checked only routing fields. | Implementation / contract validation | Compare each planned `eventData` with the input envelope before writer I/O. | durable publisher | planner adversarial tests | Substituted-envelope rejection with zero writer calls. | None | Approved S4a exact-pair rule | CLOSED |
| S4A-P1-03 | P1 | Multiple repository/executor candidates use `findAny()` and can still enable capability. | Repository and receipt executor cardinality are exactly one; ambiguity disables capability without breaking ordinary applications. | Presence checks were used where fail-closed cardinality was required. | Implementation / topology | Materialize candidate lists and require size one; avoid eager single-bean resolution in ordinary paths. | capability auto-config; default publisher assembly | context matrix | Two-repository and two-executor contexts plus ordinary-startup regression. | None | Approved S4a fail-closed topology | CLOSED |
| S4A-P1-04 | P1 | The real JPA dynamic disabled-gate zero-write test was replaced by an enabled happy path. | An unscanned LOCAL_FIRST event with disabled capability fails before planner/writer SQL and leaves zero rows. | Happy-path activation displaced the pre-write negative fixture. | Test evidence | Restore a distinct disabled-capability JPA integration scenario while retaining enabled E2E. | integration test fixture/application | master-plan acceptance and S4a acceptance | Real MySQL cause assertion and zero LOCAL/DISTRIBUTED/total rows. | None | Approved S4a dynamic gate | CLOSED |
| S4A-P2-01 | P2 | Kafka test checks outbound JSON but not the production deserialized envelope origin. | Kafka production receive path preserves `originConsumerId` in `ReceivedEventEnvelope`. | Handler observed only payload and probe observed only wire JSON. | Test evidence / fidelity | Capture the envelope at the production broker invoker seam and assert origin. | Kafka fidelity IT | acceptance fidelity evidence | Real Kafka database, wire JSON and deserialized envelope assertions. | None | Approved S4a wire-fidelity rule | CLOSED |
| S4A-AUDIT-P1-01 | P1 | Dispatcher/executor/transport mismatch contexts changed multiple dependencies, so an earlier guard could mask later identity checks. | Each identity guard has isolated evidence and a precise disabled reason. | Negative test variables were not independent. | Test evidence | Replace exactly one publisher dependency per context. | capability context matrix | acceptance | Three isolated mismatch contexts. | No new behavior; evidence strengthening. | Final spec-axis audit | CLOSED |
| S4A-AUDIT-P1-02 | P1 | Payload/type substitution also changed timestamp, so timestamp validation could mask payload validation. | Each envelope identity field has single-variable rejection evidence. | Adversarial fixture changed multiple fields. | Test evidence | Separate payload/type, timestamp and aggregate identity substitutions. | durable publisher tests | acceptance | Three isolated substitutions, each with zero writer calls. | No new behavior; evidence strengthening. | Final spec-axis audit | CLOSED |
| S4A-AUDIT-P1-03 | P1 | `ReceivedEventHandlerInvoker` depended on a bean defined conditionally in the same auto-configuration, creating registration-order risk. | Receipt executor exists before invoker conditions are evaluated. | Same-auto-configuration bean-presence assumptions are not reliable. | Implementation / ordering | Move invoker to a dedicated auto-configuration ordered after starter-JPA. | starter-JPA imports | projection and broker consumers | Imports RED then production-context GREEN. | None | Orion auto-config ordering rule | CLOSED |
| S4A-AUDIT-P1-04 | P1 | Projection, Redis and Kafka consumers still referenced the old invoker ordering anchor. | Every downstream conditional consumer is ordered after the new receipt-invoker configuration. | Ordering-anchor propagation was incomplete. | Implementation / propagation | Update three anchors and freeze them in architecture tests. | projection/Redis/Kafka auto-config | imports and production contexts | Architecture RED then 5/5 GREEN; projection 7/7 GREEN. | None | Final standards audit | CLOSED |

## Per-Finding Proof

### Finding `S4A-P1-01`

- Proof defined before fix: capability context is disabled when publisher is absent, custom, or wired to a different dispatcher/executor; enabled only when all opaque identities match.
- Would proof fail without the key fix?: Yes; current capability enables without inspecting any Outbox publisher.
- Production entry point exercised: starter-JPA capability auto-configuration.
- Failure semantics checked: disabled reason is deterministic and ordinary applications still start.

### Finding `S4A-P1-02`

- Proof defined before fix: custom planner returns an exact channel/origin pair with a substituted envelope; publisher rejects it before writer invocation.
- Would proof fail without the key fix?: Yes; current validation accepts matching eventId/channel/origin.
- Production entry point exercised: `DefaultDurableEventPublisher.publish`.
- Failure semantics checked: writer invocation remains zero.

### Finding `S4A-P1-03`

- Proof defined before fix: two repository or executor beans yield a disabled canonical capability instead of arbitrary selection or context failure.
- Would proof fail without the key fix?: Yes; current `findAny()` treats both cases as satisfied.
- Production entry point exercised: starter-JPA capability auto-configuration.
- Failure semantics checked: disabled reason records exact cardinality.

### Finding `S4A-P1-04`

- Proof defined before fix: a real-MySQL application with disabled capability dynamically publishes an unscanned LOCAL_FIRST event and observes the capability exception as the cause plus zero rows for both channels.
- Would proof fail without the key fix?: The restored scenario protects the gate from future regression; the current production gate should make it green once correctly assembled.
- Production entry point exercised: transaction-bound `DurableEventPublisher` with JPA writer available.
- Production adapter exercised: MySQL 8.4 through the real Outbox repository.
- Failure semantics checked: rejection occurs before durable writes.

### Finding `S4A-P2-01`

- Proof defined before fix: the Kafka fidelity handler path captures the production `ReceivedEventEnvelope` and asserts its origin equals the canonical consumerId.
- Would proof fail without the key fix?: Yes, if Kafka deserialization or invoker propagation drops the field.
- Production entry point exercised: real Kafka listener and `KafkaReceivedEventDeserializer`.
- Production adapter exercised: Kafka Testcontainers broker.

### Final audit evidence and ordering findings

- `S4A-AUDIT-P1-01`: `LocalFirstCapabilityAutoConfigIT` independently substitutes dispatcher,
  receipt executor and transport; each context reaches its own disabled reason.
- `S4A-AUDIT-P1-02`: `DefaultDurableEventPublisherTest` changes payload/type, timestamp and
  aggregate identity one at a time; all three paths reject before writer invocation.
- `S4A-AUDIT-P1-03`: `JpaAutoConfigurationImportsTest` observed RED because the independent
  receipt-invoker auto-configuration did not exist, then passed 2/2 after the split.
- `S4A-AUDIT-P1-04`: `StarterModulesBoundaryTest` observed RED while downstream configurations
  referenced the old anchor, then passed 5/5 after projection/Redis/Kafka propagation.

## Propagation Topology

| Surface | Authority/Derived | Expected term/role/count | Search/config check | Status | Evidence/reason |
| --- | --- | --- | --- | --- | --- |
| Approved S4a design | Authority | fail-closed complete topology, exact pair, origin fidelity | semantic review | CURRENT | Defines remediation invariants. |
| Master plan U6-S4a | Derived task contract | exact prerequisites, SQL-before-failure, Redis/Kafka fidelity | semantic review | CURRENT | Tasks 6-10 and lifecycle status synchronized. |
| Production capability/publisher | Derived implementation | one matching real path | focused tests | CURRENT | Code commit `9b2d96b`; identity and exact-envelope checks green. |
| Integration evidence | Derived proof | real MySQL/Redis/Kafka negative and fidelity paths | Testcontainers tests | CURRENT | Full JDK 21 Reactor 544 / 0 / 0 / 0. |
| S4a acceptance/index | Derived record | separate docs commit with final hashes/results | post-code verification | CURRENT | S4a record and index reference `9b2d96b`. |

## Decision and Exception Record

- Architecture or compatibility decision: no new port or compatibility change; expose only opaque identity observations needed to prove the existing default path.
- Decision owner/approval evidence: user approved S4a implementation; remediation narrows implementation to its existing fail-closed contract.
- TDD or process exception: none for production remediation. The restored real-JPA negative, Kafka receive-envelope assertion, isolated mismatch contexts and single-variable envelope cases strengthen evidence for already-correct behavior and are not claimed as new REDs. A Mockito self-attach environment failure was excluded from TDD evidence.

## Two-Axis Re-review

- Standards result: **PASS**. Auto-configuration ordering, module boundaries, compatibility scope and separate commit boundaries are satisfied.
- Spec result: **PASS**. Exact pair, fail-closed topology, pre-SQL gate, shared receipt behavior and Redis/Kafka origin fidelity are covered.

## Closure Report

| ID | Status | Evidence | Remaining work or approved exception |
| --- | --- | --- | --- |
| S4A-P1-01 | CLOSED | `LocalFirstCapabilityAutoConfigIT`; canonical publisher and three opaque identities. | None. |
| S4A-P1-02 | CLOSED | `DefaultDurableEventPublisherTest`; exact envelope and zero writer calls. | None. |
| S4A-P1-03 | CLOSED | Ambiguous repository/executor contexts return precise disabled reasons. | None. |
| S4A-P1-04 | CLOSED | `LocalFirstDisabledCapabilityJpaIT` 1 / 0 / 0 / 0 on MySQL 8.4. | None. |
| S4A-P2-01 | CLOSED | `KafkaLocalFirstFidelityIT` 1 / 0 / 0 / 0 on Kafka 3.8 + MySQL 8.4. | None. |
| S4A-AUDIT-P1-01 | CLOSED | Isolated dispatcher/executor/transport mismatch contexts. | None. |
| S4A-AUDIT-P1-02 | CLOSED | Three single-variable envelope substitutions. | None. |
| S4A-AUDIT-P1-03 | CLOSED | Independent receipt-invoker auto-configuration; imports 2/2 GREEN. | None. |
| S4A-AUDIT-P1-04 | CLOSED | Projection/Redis/Kafka anchors propagated; boundary guard 5/5 GREEN. | None. |

Final closure: **CLOSED**. No P0/P1/P2 finding remains open. U6-S4b compatibility retirement and the
operational V062 production-deployment prerequisite remain explicitly outside this remediation range.

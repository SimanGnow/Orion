# U6 Plan Review Remediation Ledger

## Scope

- Review baseline: `docs/superpowers/plans/2026-08-04-u6-domain-event-model-convergence.md` before remediation.
- Original review source: user review in the current task.
- Applicable standard: every implementation checkpoint must compile; final acceptance requires project JDK 21 and a clean reactor install.
- Verification commands: `git diff --check`; targeted `rg` checks for the rejected Maven path, stale EventBus wording, and inactive Outbox factory path; project JDK 21 `mvn -q clean install`; U6/U5 guard combination.
- Bounded assumption: the plan review was completed before implementation; execution proceeded only after the user approved the corrected plan. The implemented slice is recorded by code commit `2b03c0d` and the U6-S1 acceptance record.

## Finding Ledger

| ID | Priority | Observation | Required invariant | Decision | Proof | Status |
| --- | --- | --- | --- | --- | --- | --- |
| PLAN-001 | P1 | Task 11 used the EAAS Maven repository and an implicit JDK. | Full verification uses Orion's JDK 21 and no external project's local repository. | Replace it with `JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn mvn -q clean install`. | Plan search finds no rejected command; `mvn -q clean install` passed with project JDK 21. | CLOSED |
| PLAN-002 | P1 | Task 2 deleted API types before Projection and other consumers migrated. | No implementation checkpoint has a compile failure caused by an unmigrated consumer. | Retain `Event` and `DomainEventData` bridges through Tasks 2-9; delete both together in Task 10 after the propagation sweep. | Code commit `2b03c0d` deletes both only after consumer migration; full reactor passed. | CLOSED |
| PLAN-003 | P2 | File map named the inactive Outbox factory copy. | The plan names only active production surfaces. | Remove the inactive `orion-outbox-core/.../port/OutboxEventFactory.java` item and document that the active core signature needs no semantic edit. | Plan search finds no file-map entry for the inactive path; code commit leaves the inactive copy untouched. | CLOSED |
| PLAN-004 | P2 | The EventBus compatibility-deletion exclusion was stale after U5. | The plan must distinguish completed U5 retirement from U6 work. | State that U5 active-path retirement is not revisited and only U6-owned compatibility declarations remain out of scope. | Scope guardrail contains the corrected wording; U5 guards remain green. | CLOSED |
| PLAN-005 | P2 | Acceptance did not preserve the rationale for the `arId` choices. | The acceptance record explains frozen snapshot semantics and partition-key symmetry. | Require an abstract `EventData.getArId()`, with `ReceivedEventEnvelope.getArId()` returning `partitionKey`, in Task 12. | U6-S1 acceptance records both design constraints and their rationale; focused and full tests pass. | CLOSED |

## Closure Report

| ID | Status | Evidence | Remaining work |
| --- | --- | --- | --- |
| PLAN-001 | CLOSED | Corrected Task 11 command and static path check; project JDK 21 `mvn -q clean install` exited 0. | None. |
| PLAN-002 | CLOSED | Compatibility bridge staging and final cleanup task were implemented in `2b03c0d`; the full reactor exited 0. | None. |
| PLAN-003 | CLOSED | Inactive file-map entry removed and inactive copy untouched by `2b03c0d`. | None. |
| PLAN-004 | CLOSED | Exclusion wording updated and U5 guards passed in the final guard command. | None. |
| PLAN-005 | CLOSED | Rationale persisted in U6-S1 acceptance and verified by focused snapshot/receipt tests. | None. |

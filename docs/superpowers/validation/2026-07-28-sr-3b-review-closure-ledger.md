# SR-3b Review Remediation Closure Ledger

## Scope

- Review baseline: `main` at `f963d80` (SR-3a merged).
- Remediation range: `refactor/2x-sr3b-lock-application-outbox-shim-retirement`.
- Original review source: ADR-0007 §3.3/§3.4/§3.7 and `09-execution-plan-2.x-shim-retirement.md` §SR-3b, refined by the approved SR-3b design.
- Applicable standards/specs: `docs/superpowers/specs/2026-07-28-sr-3b-shim-retirement-design.md`; `docs/superpowers/plans/2026-07-28-sr-3b-lock-application-outbox-shim-retirement.md`; this repository's Orion refactor workflow.
- Verification commands: focused Maven tests, source-retirement guard, Testcontainers Redis/MySQL regressions, PackageCycleTest/direct rule, and full reactor build.
- Bounded assumption: no separate review comment list was supplied for SR-3b. Each independently verifiable SR-3b acceptance invariant is tracked as an atomic finding below; the user approved the design and instructed execution on 2026-07-28.
- Canonical source for changed decisions: the approved SR-3b design; the execution plan is derived work.
- Repository acceptance/follow-up/index rules: create `document/project-refactor-plan/acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md`, update `acceptance/README.md`, and record exact RED/GREEN and regression evidence.
- Acceptance documentation commit: `13da104` on 2026-07-28.

## Finding Ledger

| ID | Priority | Observation | Required invariant | Root cause | Change class | Decision | Direct surface | Propagated surface | Proof | Exception | Disposition owner/approval | Status |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| SR3B-P0-01 | P0 | Fourteen `core` lock/application/outbox compatibility source shims and their legacy compatibility branches remain. | Every manifest source, active FQN/string reference, same-package simple-name edge, and legacy registry/subscribe branch is gone; redline types remain. | The 2.1 migration intentionally retained source compatibility carriers. | Implementation, contract/API, architecture, test evidence | Delete the exact approved manifest atomically after callers move to retained APIs. | Source manifest, retirement guard, ShimImport guard, module dependency. | Callers, tests, resources/POMs, Javadocs, redline contract tests, architecture rules, acceptance. | Guard initially RED in all four methods; `cea8268` deletes all 14 files and the core→outbox dependency; guard, ShimImport guard, Worker ID port test, and full reactor are GREEN. | None. | User approved design and `execute` instruction, 2026-07-28. | CLOSED |
| SR3B-P1-02 | P1 | Active mediator filters and handler discovery still rely on the old application compatibility contract. | Direct Filter behavior, ordering, exception semantics, event filtering, and API-only handler discovery are preserved. | Deprecated `PipelineBehavior` adapter and annotation fallback were left for compatibility. | Implementation, contract/API, test evidence | Convert the three behaviors to direct filters and remove the deprecated branch/API. | Three behavior classes, registry, event config, handler registry, registrar. | Mediator/starter tests, Javadocs, FilterType documentation. | `c3bed17`; direct public `filter(...)` characterization plus mediator/starter regression is GREEN. | None. | User approved design and `execute` instruction, 2026-07-28. | CLOSED |
| SR3B-P1-03 | P1 | Legacy `core.@Subscribe` is still read by integration topic paths. | Only API `@Subscribe` participates; class-name fallback and Published/custom-resolver semantics remain unchanged. | SR-1 deliberately retained legacy reflective fallbacks. | Contract/API, implementation, test evidence | Retire legacy annotation and preserve the frozen resolver predicate `resolved != null && !resolved.isEmpty()`. | IntegrationEvent, TopicRegistry, default resolver, Redis/Kafka adapters. | Topic unit tests, Redis/Kafka Testcontainers tests, Javadocs, legacy fixture removal. | `ebd0775`; API/class fallback and custom resolver/Published priority tests, including null/empty and whitespace paths, are GREEN. | None. | User approved design and `execute` instruction, 2026-07-28. | CLOSED |
| SR3B-P1-04 | P1 | The core→outbox→core cycle remains hidden by a frozen ArchUnit entry. | Deleting the shim-only dependency removes the cycle; PackageCycleTest is a direct non-frozen rule. | Core's temporary outbox dependency existed only to expose WorkerId compatibility shims. | Architecture, implementation, test evidence | Use sanctioned ArchUnit refreeze once, then enforce the direct rule. | WorkerId shim removal, core POM, PackageCycleTest, ArchUnit store/configuration. | Architecture allow-list/enforcer and README, full reactor. | Official refreeze produced the empty mapped UUID file; `freeze.refreeze=false` was restored; direct `PackageCycleTest` and architecture regression are GREEN. | None. | User approved design and `execute` instruction, 2026-07-28. | CLOSED |
| SR3B-P2-05 | P2 | The release boundary needs durable evidence across design, plan, acceptance, and index. | All derived docs and persisted evidence agree with the authoritative decision. | The source-breaking retirement spans cross-module contracts and architecture proof. | Architecture, test evidence, process | Update acceptance, index, status, and closure evidence after implementation is verified. | Acceptance record and index. | Plan status, consistency sweep, historical references. | Acceptance/index/r18 and this ledger record the source commits, exact commands, RED→GREEN evidence, and the final two-axis re-review. | None. | User approved design and `execute` instruction, 2026-07-28. | CLOSED |

## Proof Definition

- SR3B-P0-01: The retirement guard failed while the 14 files and active branches existed, then passed only after all were removed. The first run failed in all four guard methods with the expected manifest/reference/edge/legacy-branch evidence.
- SR3B-P1-02: Direct `filter(...)` characterization protects downstream propagation, short-circuiting, lock-close behavior, ordering, and API-only handler discovery. Focused behavior and mediator/starter regression are GREEN.
- SR3B-P1-03: Resolver tests prove a value wins for blank `@Published.topic`, while `null`/empty reaches the existing failure boundary; whitespace remains non-empty. Redis and Kafka adapter coverage is GREEN.
- SR3B-P1-04: The sanctioned refreeze wrote the obsolete cycle UUID file empty, `freeze.refreeze=false` was restored, and the final direct `beFreeOfCycles()` rule is GREEN.

## Propagation Topology

| Surface | Authority/Derived | Expected term/role/count | Search/config check | Status | Evidence/reason |
| --- | --- | --- | --- | --- | --- |
| SR-3b design | Authority | Fixed deletion, redline, filter, topic, and cycle decisions | Reviewed before implementation | CURRENT | User-approved 2026-07-28. |
| SR-3b implementation plan | Derived | Tracks exact execution and verification work | No open steps; reconcile against acceptance | CURRENT | All 42 steps are marked complete; the impossible API handler-annotation `value` test note was corrected because those annotations have no `value` member. |
| Production source and module POMs | Derived | Retained APIs only; no core→outbox shim dependency | Retirement guard, Maven compilation | CURRENT | `cea8268`: 14 shims and the sole core→outbox dependency are gone; retained redlines remain. |
| Focused/unit and integration tests | Derived | Direct behavior plus real adapter proof | Maven focused/IT commands | CURRENT | Filter/handler/topic/guard/architecture focused suites and real Redis/MySQL Testcontainers suites are GREEN. |
| ArchUnit store/configuration | Derived | Only official refreeze output; final direct cycle rule | PackageCycleTest and file inspection | CURRENT | `freeze.refreeze=false`; mapped UUID file is empty from ArchUnit's official refreeze; PackageCycleTest is direct. |
| Acceptance record/index | Derived | Exact commands, results, commits, status | Acceptance/index review | CURRENT | SR-3b acceptance record, index row, r18 execution update, and this closure ledger agree. |

## Two-Axis Re-review

- Standards result: **PASS** — exact deletion manifest, retained redlines, API-only handler discovery, direct Filter/event routing, direct package-cycle invariant, and architecture records match the approved design.
- Spec result: **PASS** — topic resolver predicate, blank/null/empty/whitespace behavior, class-name fallback, real Redis/MySQL adapter regressions, and full reactor results match the approved design.

## Closure Verification

- Focused direct Filter / handler / starter suite, post-deletion guard and architecture suite, and API-topic/Kafka/Redis suite all completed with exit `0`.
- Real Redis/MySQL Testcontainers suite (topic, stream recovery/replay/fidelity, lock release, and Outbox state/concurrency/lease/startup) completed with exit `0`.
- Full clean reactor command `mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -Dskip.testcontainers=false clean install` completed with exit `0`.
- `python3 .claude/skills/review-followup-closure/scripts/consistency_sweep.py --root /Users/simanone/Developer/Java/Orion --config /private/tmp/sr3b-consistency-sweep.json` completed with `SUMMARY pass=25 fail=0`.
- No exception, waiver, manual ArchUnit store edit, or unresolved finding was used to close SR-3b.

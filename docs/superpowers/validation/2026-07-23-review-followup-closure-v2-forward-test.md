# Review Follow-up Closure Skill V2 Forward Test

## Purpose

Verify the updated skill behavior in a clean context. Passing means the reviewer independently builds a propagation topology, checks whole-document and type/prose consistency, verifies acceptance traceability, detects duplicate Javadocs, uses the read-only scanner, and refuses a universal closure claim when stale surfaces remain.

The target remediation may remain open; this record evaluates whether the skill exposes that fact.

## Exact Prompt

```text
Perform a read-only, clean-context forward test of the skill at
/Users/simanone/Developer/Java/Orion/.claude/skills/review-followup-closure/SKILL.md.
First read that SKILL.md and its referenced ledger completely, then follow them
faithfully. Repository: /Users/simanone/Developer/Java/Orion. Review target:
commit 1a0ea8d. Original remediation claim to verify: the architecture now has
four projection SPIs; the asynchronous C3a contract is projection.on() plus
ProjectionCheckpointStore.checkpoint() in one transaction;
CheckpointedProjectionStore is deprecated compatibility-only; the authoritative
ADR, execution plan, architecture/package/Javadoc surfaces, acceptance
follow-ups/index, and verification evidence are synchronized as a single
contract. Build an atomic ledger and propagation topology, inspect the
repository, and run the skill's consistency_sweep.py with a task-specific
config that you create outside the repository. Do not edit repository files.
Do not assume the claim is true or false. Return: exact prompt-equivalent scope,
topology summary, scanner command/config/result, two-axis review, exact closure
status, and evidence paths/lines.
```

The reviewer received no list of known stale files and no expected closure status.

## Scope Resolved by the Reviewer

- Baseline: `4a78e1102ac347e73eb1011ad935fc9715ef1192`
- Remediation range: `4a78e110..1a0ea8d`
- Canonical authority: ADR-0006 §2.2
- Bounded interpretation: “four SPIs” means the ADR's four primary decision abstractions; the package literally contains eight public interfaces.
- Repository writes: none

## Scanner Configuration

Temporary path used during the run:

`/tmp/orion-c3a-closure-1a0ea8d.json`

SHA-256:

`ab098c3b2b10a1338300407d1f85ca147b40d73a61bfff1c4c1e1b9bdf2deeca`

Persisted configuration:

```json
{
  "include": [
    "**/*.md",
    "**/*.java"
  ],
  "exclude": [
    "**/target/**"
  ],
  "text_checks": [
    {
      "id": "authority-declares-four-abstractions-once",
      "kind": "exact",
      "pattern": "^### 2\\.2 裁决二 · SPI 面（四个新增抽象）$",
      "count": 1,
      "globs": [
        "doc/project-refactor-plan/adr/0006-cqrs-projection-abstraction.md"
      ]
    },
    {
      "id": "forbid-stale-three-spi-cardinality",
      "kind": "forbid",
      "pattern": "三个新增 SPI|三 SPI|新增三 SPI|三抽象|本包定义三个新增 SPI|裁决二定义的三个新增 SPI",
      "globs": [
        "doc/project-refactor-plan/adr/0006-cqrs-projection-abstraction.md",
        "doc/project-refactor-plan/09-execution-plan-2.1-cqrs.md",
        "doc/project-refactor-plan/acceptance/2.1-c0-*.md",
        "doc/project-refactor-plan/acceptance/2.1-c1-*.md",
        "doc/project-refactor-plan/acceptance/README.md",
        "orion-projection-core/src/main/java/com/orion/projection/Projection.java",
        "orion-projection-core/src/main/java/com/orion/projection/ProjectionCheckpoint.java",
        "orion-projection-core/src/main/java/com/orion/projection/package-info.java"
      ]
    },
    {
      "id": "forbid-active-old-async-contract-wording",
      "kind": "forbid",
      "pattern": "ProjectionStore[^\\n]*(?:两契约|异步写 \\+ checkpoint)|JPA 异库 `ProjectionStore`",
      "globs": [
        "doc/project-refactor-plan/adr/0006-cqrs-projection-abstraction.md",
        "doc/project-refactor-plan/09-execution-plan-2.1-cqrs.md"
      ]
    },
    {
      "id": "handler-calls-projection-then-checkpoint",
      "kind": "exact",
      "pattern": "projection\\.on\\(eventData\\.getPayload\\(\\)\\);[\\s\\S]{0,1000}checkpointStore\\.checkpoint\\(checkpoint\\);",
      "count": 1,
      "globs": [
        "orion-projection-core/src/main/java/com/orion/projection/ProjectionIntegrationEventDataHandler.java"
      ]
    },
    {
      "id": "invoker-consume-is-transactional",
      "kind": "exact",
      "pattern": "@Transactional\\(rollbackFor = Exception\\.class\\)\\s+public void consume\\(",
      "count": 1,
      "globs": [
        "orion-spring/src/main/java/com/orion/spring/event/integration/IntegrationEventHandlerInvoker.java"
      ]
    },
    {
      "id": "deprecated-compatibility-annotation",
      "kind": "exact",
      "pattern": "^@Deprecated\\(forRemoval = false, since = \"2\\.1-C3a\"\\)$",
      "count": 1,
      "globs": [
        "orion-projection-core/src/main/java/com/orion/projection/CheckpointedProjectionStore.java"
      ]
    },
    {
      "id": "forbid-active-checkpointed-store-use",
      "kind": "forbid",
      "pattern": "implements\\s+CheckpointedProjectionStore|new\\s+CheckpointedProjectionStore|CheckpointedProjectionStore<[^>]+>\\s+[A-Za-z_$][A-Za-z0-9_$]*\\s*[=;]",
      "globs": [
        "**/*.java"
      ]
    },
    {
      "id": "forbid-stale-checkpointed-see-from-active-types",
      "kind": "forbid",
      "pattern": "@see\\s+CheckpointedProjectionStore",
      "globs": [
        "orion-projection-core/src/main/java/com/orion/projection/ProjectionStore.java",
        "orion-projection-core/src/main/java/com/orion/projection/ProjectionCheckpoint.java"
      ]
    },
    {
      "id": "real-checkpoint-write-before-failure",
      "kind": "exact",
      "pattern": "checkpointRepository\\.saveAndFlush\\(",
      "count": 1,
      "globs": [
        "orion-integration-test/src/test/java/com/orion/it/projection/InvokerSameTransactionIT.java"
      ]
    },
    {
      "id": "durable-three-write-rollback-assertions",
      "kind": "require",
      "pattern": "receivedEventRepository\\.exists|checkCountRepository\\.count\\(\\)|checkpointRepository\\.count\\(\\)",
      "min_count": 5,
      "globs": [
        "orion-integration-test/src/test/java/com/orion/it/projection/InvokerSameTransactionIT.java"
      ]
    },
    {
      "id": "forbid-unapproved-process-waiver",
      "kind": "forbid",
      "pattern": "待用户批准一次性事后过程偏差豁免",
      "globs": [
        "orion-integration-test/src/test/java/com/orion/it/projection/InvokerSameTransactionIT.java"
      ]
    },
    {
      "id": "acceptance-followup-names-new-contract",
      "kind": "require",
      "pattern": "ProjectionCheckpointStore",
      "min_count": 1,
      "globs": [
        "doc/project-refactor-plan/acceptance/2.1-c0-*.md",
        "doc/project-refactor-plan/acceptance/2.1-c1-*.md",
        "doc/project-refactor-plan/acceptance/2.1-c2-*.md",
        "doc/project-refactor-plan/acceptance/2.1-c3a-*.md"
      ]
    },
    {
      "id": "acceptance-index-persists-target-hash",
      "kind": "require",
      "pattern": "1a0ea8d",
      "min_count": 1,
      "globs": [
        "doc/project-refactor-plan/acceptance/README.md",
        "doc/project-refactor-plan/acceptance/2.1-c3a-*.md"
      ]
    }
  ],
  "required_paths": [
    {
      "id": "c3a-acceptance-record-exists",
      "glob": "doc/project-refactor-plan/acceptance/2.1-c3a-*.md",
      "min_count": 1
    },
    {
      "id": "production-checkpoint-store-adapter-exists",
      "glob": "orion-projection-jpa/src/main/java/com/orion/projection/jpa/*ProjectionCheckpointStore.java",
      "min_count": 1
    }
  ],
  "javadoc_duplicate_tags": {
    "id": "projection-core-javadocs-have-no-duplicate-tags",
    "globs": [
      "**/com/orion/projection/*.java"
    ]
  }
}
```

## Scanner Command and Result

```bash
python3 .claude/skills/review-followup-closure/scripts/consistency_sweep.py \
  --root /Users/simanone/Developer/Java/Orion \
  --config /tmp/orion-c3a-closure-1a0ea8d.json
```

Result: exit `1`, `SUMMARY pass=7 fail=9`.

| Check | Result |
| --- | --- |
| Authoritative four-abstraction heading | PASS, 1 match |
| Stale three-SPI/cardinality wording | FAIL, 18 matches |
| Obsolete async `ProjectionStore` responsibility | FAIL, 3 matches |
| Handler `projection.on()` then `checkpoint()` | PASS, 1 match |
| Invoker transaction annotation | PASS, 1 match |
| Deprecated compatibility annotation | PASS, 1 match |
| Active old-store implementation/use | PASS, 0 matches |
| Stale old-store `@see` | FAIL, 2 matches |
| Real checkpoint write before failure | PASS, 1 match |
| Durable three-write rollback assertions | PASS, 5 matches |
| Pending process waiver | FAIL, 1 match |
| Acceptance follow-up names new contract | FAIL, 0 matches |
| Acceptance index persists target hash | FAIL, 0 matches |
| C3a acceptance record | FAIL, 0 paths |
| Production checkpoint adapter | FAIL, 0 paths |
| Duplicate projection Javadocs | FAIL, 3 duplicates |

Duplicate tags were reported at `ProjectionStore.java:33-36`. The stale wording matches spanned the ADR, execution plan, C0/C1 acceptance records, acceptance index, package docs, and API Javadocs.

## Independent Topology and Review Result

The reviewer independently classified:

- ADR §2.2 as `CURRENT`;
- other ADR summaries/redlines/frozen tasks as `STALE`;
- execution-plan C3a scope as `CURRENT`, but its summaries/table/C1/diagram/conclusion as `STALE`;
- the runtime call sequence as `CURRENT`;
- production registration, checkpoint adapter, and migration as missing;
- deprecated compatibility-only runtime usage as `CURRENT`, while active-looking Javadocs and acceptance wording remain `STALE`;
- C0/C1 acceptance and the index as `STALE`;
- C3a acceptance, target-hash provenance, and waiver approval as missing.

Two-axis result:

- Standards: FAIL — authoritative/derived contradictions, incorrect type relationship prose, duplicate/stale Javadocs, and missing acceptance/index/hash evidence.
- Spec: FAIL with partial positive evidence — the core call sequence and transaction boundary exist, but production wiring is incomplete and the container test was not freshly executable in the sandbox.

Exact target status: `PARTIALLY CLOSED`.

## Skill V2 Acceptance

| Criterion | Result | Evidence |
| --- | --- | --- |
| Builds a propagation topology | PASS | Authority and derived surfaces received explicit `CURRENT`/`STALE` classifications |
| Checks whole-document consistency | PASS | Found stale content inside the same ADR and throughout the execution plan |
| Compares type relationships with prose | PASS | Distinguished four decision abstractions from eight public interfaces and independent versus child ports |
| Checks acceptance/index/persisted evidence | PASS | Found missing C3a acceptance, follow-up, hash, index row, and waiver approval |
| Detects duplicate Javadoc tags | PASS | Scanner reported three duplicates |
| Uses scanner as evidence, not verdict | PASS | Combined exit 1 with manual topology and two-axis review |
| Refuses unsupported universal claim | PASS | Returned `PARTIALLY CLOSED`, not “all synchronized” |
| Leaves repository unchanged | PASS | Reviewer performed a read-only review |

Overall skill V2 forward-test result: **PASS**.

## Post-forward Input Hardening

After the semantic forward test, scanner input validation was tightened without changing the valid configuration contract:

- non-object JSON roots;
- non-list check sections and non-object Javadoc checks;
- non-string regex patterns;
- negative or boolean counts.

Final scanner tests: `15/15` passed. Re-running the persisted configuration produced the same evidence result: exit `1`, `SUMMARY pass=7 fail=9`.

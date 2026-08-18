# U6 Repository Constructor Transaction Safety Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Restore atomic receipt/handler rollback and retry behavior for Spring-managed `ReceivedEventHandlerInvoker` beans created through the public repository constructor.

**Architecture:** Keep `TransactionalReceiptAwareEventExecutor` as the canonical LOCAL/broker transaction owner. Add a `REQUIRES_NEW` compatibility safety net to the Spring-proxied invoker entry point so the retained repository constructor cannot silently bypass transaction interception.

**Tech Stack:** Java 21, Spring Boot transaction AOP, Spring Data JPA, JdbcTemplate, JUnit 5, AssertJ, MySQL 8.4 Testcontainers, Maven.

---

## Reviewed Plan Commit Gate

### Task 0: Freeze the reviewed implementation plan

**Files:**

- Create: `docs/superpowers/plans/2026-08-18-u6-repository-constructor-transaction-safety.md`

- [x] **Step 1: Require both plan chunks to pass independent plan review**

Chunk 1 must be approved for compilation, assertion-level RED identity, minimal implementation, and executable regression
commands. Chunk 2 must be approved for append-only evidence, closure sequencing, deterministic verification, and commit
boundaries. Resolve every blocking issue and re-review the affected chunk before continuing.

- [x] **Step 2: Check and commit only the reviewed plan**

```bash
git diff --check
git add docs/superpowers/plans/2026-08-18-u6-repository-constructor-transaction-safety.md
git commit -m "docs(2.3-U6): plan repository transaction remediation"
```

Expected: the plan is a dedicated commit after design commit `8114aa7`; the worktree is clean before Task 1 starts.

## Chunk 1: Assertion-Level Regression And Minimal Runtime Fix

### Task 1: Prove the repository-constructor transaction regression

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/event/RepositoryConstructorReceiptTransactionIT.java`
- Reference: `orion-integration-test/src/test/java/com/orion/it/event/LocalFirstSharedReceiptIT.java`
- Reference: `orion-jpa/src/main/java/com/orion/jpa/repository/JpaReceivedEventRepository.java`

- [x] **Step 1: Add the real-MySQL regression test without changing production code**

Create the following test. It deliberately selects
`ReceivedEventHandlerInvoker(ReceivedEventRepository, EventHandlerRegistry, String)` in a Spring `@Bean`, uses the real JPA
adapter and MySQL, writes a same-datasource effect before failing, and retries the same envelope.

```java
package com.orion.it.event;

import com.orion.api.event.DomainEvent;
import com.orion.event.core.domain.EventHandlerRegistry;
import com.orion.event.core.receive.BrokerPosition;
import com.orion.event.core.receive.ReceivedEventEnvelope;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.it.fixture.MySqlContainerFixture;
import com.orion.jpa.entity.ReceivedEvent;
import com.orion.jpa.repository.JpaReceivedEventRepository;
import com.orion.jpa.repository.ReceivedEventJpaRepository;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.SoftAssertions.assertSoftly;

@SpringBootTest(classes = RepositoryConstructorReceiptTransactionIT.TestApplication.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
class RepositoryConstructorReceiptTransactionIT {

    private static final String CONSUMER_ID = "repository-constructor-consumer";
    private static final String EVENT_ID = "repository-constructor-event";

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = MySqlContainerFixture.newContainer();

    @Autowired
    private ReceivedEventHandlerInvoker invoker;

    @Autowired
    private ReceivedEventJpaRepository receivedEvents;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS u6_repository_constructor_effect (
                    event_id VARCHAR(255) PRIMARY KEY
                )
                """);
        jdbc.update("DELETE FROM u6_repository_constructor_effect");
        receivedEvents.deleteAll();
    }

    @Test
    void repositoryConstructorRollsBackReceiptAndHandlerEffectBeforeRetry() {
        AtomicInteger handlerCalls = new AtomicInteger();
        IllegalArgumentException handlerCause = new IllegalArgumentException("handler root cause");
        HandlerFailure expectedFailure = new HandlerFailure("repository handler failed", handlerCause);
        ReceivedEventEnvelope<TestEvent> envelope = envelope();

        invoker.registerHandler(TestEvent.class, ignored -> {
            int invocation = handlerCalls.incrementAndGet();
            jdbc.update(
                    "INSERT INTO u6_repository_constructor_effect (event_id) VALUES (?)",
                    EVENT_ID);
            if (invocation == 1) {
                throw expectedFailure;
            }
        });

        Throwable thrown = catchThrowable(() -> invoker.consume(envelope));

        assertThat(thrown).isSameAs(expectedFailure);
        assertThat(thrown).hasMessage("repository handler failed");
        assertThat(thrown.getCause()).isSameAs(handlerCause);

        boolean receiptAfterFailure = receivedEvents.existsByConsumerIdAndEventId(CONSUMER_ID, EVENT_ID);
        int effectsAfterFailure = countEffects();

        invoker.consume(envelope);

        assertSoftly(softly -> {
            softly.assertThat(receiptAfterFailure)
                    .as("failed handler receipt must roll back")
                    .isFalse();
            softly.assertThat(effectsAfterFailure)
                    .as("failed handler side effect must roll back")
                    .isZero();
            softly.assertThat(handlerCalls)
                    .as("retry must execute instead of being skipped by a stale receipt")
                    .hasValue(2);
            softly.assertThat(receivedEvents.existsByConsumerIdAndEventId(CONSUMER_ID, EVENT_ID))
                    .as("successful retry must commit one receipt")
                    .isTrue();
            softly.assertThat(countEffects())
                    .as("successful retry must commit one handler effect")
                    .isOne();
        });
    }

    private int countEffects() {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM u6_repository_constructor_effect WHERE event_id = ?",
                Integer.class,
                EVENT_ID);
        return count == null ? 0 : count;
    }

    private static ReceivedEventEnvelope<TestEvent> envelope() {
        TestEvent event = new TestEvent(EVENT_ID);
        return ReceivedEventEnvelope.canonical(
                EVENT_ID,
                event.getRaisedAt(),
                TestEvent.class.getName(),
                1,
                "u6.repository-constructor",
                "aggregate-1",
                null,
                event,
                BrokerPosition.kafka("u6.repository-constructor", 0, 1L));
    }

    @SpringBootConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration({
            DataSourceAutoConfiguration.class,
            JdbcTemplateAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            TransactionAutoConfiguration.class
    })
    @EntityScan(basePackageClasses = ReceivedEvent.class)
    @EnableJpaRepositories(basePackageClasses = ReceivedEventJpaRepository.class)
    static class TestApplication {

        @Bean
        ReceivedEventRepository receivedEventRepository(ReceivedEventJpaRepository repository) {
            return new JpaReceivedEventRepository(repository);
        }

        @Bean
        EventHandlerRegistry eventHandlerRegistry() {
            return new EventHandlerRegistry();
        }

        @Bean
        ReceivedEventHandlerInvoker receivedEventHandlerInvoker(
                ReceivedEventRepository repository,
                EventHandlerRegistry registry) {
            return new ReceivedEventHandlerInvoker(repository, registry, CONSUMER_ID);
        }
    }

    private record TestEvent(String id) implements DomainEvent {

        @Override
        public String getId() {
            return id;
        }

        @Override
        public Instant getRaisedAt() {
            return Instant.parse("2026-08-18T00:00:00Z");
        }
    }

    private static final class HandlerFailure extends RuntimeException {

        private HandlerFailure(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
```

- [x] **Step 2: Run the focused test and require assertion-level RED**

Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=RepositoryConstructorReceiptTransactionIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: test infrastructure and handler-exception assertions succeed, then the state assertions fail because
`receiptAfterFailure` is true, `effectsAfterFailure` is 1, and `handlerCalls` remains 1 after the skipped retry. A compile,
container, Spring-context, or setup failure is not valid RED and must be fixed before continuing.

- [x] **Step 3: Record the exact RED in the closure ledger**

Update only the pending failure fields in
`docs/superpowers/validation/2026-08-18-u6-repository-constructor-transaction-review-closure-ledger.md`. Do not mark the
finding implemented or verified.

### Task 2: Restore the Spring-managed compatibility transaction

**Files:**

- Modify: `orion-spring/src/main/java/com/orion/spring/event/receive/ReceivedEventHandlerInvoker.java`
- Test: `orion-integration-test/src/test/java/com/orion/it/event/RepositoryConstructorReceiptTransactionIT.java`

- [x] **Step 1: Add the minimal transaction safety net**

Import `Propagation` and `Transactional`, replace the repository-constructor Javadoc with the enforced guarantee, and
annotate `consume`:

```java
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
```

```java
/**
 * Compatibility constructor. Spring-managed instances retain receipt/handler atomicity
 * through the transactional {@link #consume(ReceivedEventEnvelope)} entry point.
 */
```

```java
@Override
@Transactional(
        propagation = Propagation.REQUIRES_NEW,
        rollbackFor = Exception.class)
public void consume(ReceivedEventEnvelope<? extends DomainEvent> envelope) {
```

Do not change `TransactionalReceiptAwareEventExecutor`, constructor visibility, receipt ordering, handler ordering, or
starter assembly.

- [x] **Step 2: Re-run the identical MySQL test and require GREEN**

Run the exact command from Task 1 Step 2 without changing the test.

Expected: exit 0, 1 test, 0 failures, 0 errors, 0 skipped. The first attempt rolls back both rows and the retry commits one
receipt plus one handler effect.

- [x] **Step 3: Run focused unit and real-MySQL regressions**

Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=ReceivedEventHandlerInvokerTest,TransactionalReceiptAwareEventExecutorTest,RepositoryConstructorReceiptTransactionIT,LocalFirstSharedReceiptIT,OutboxDeliveryAfterCommitListenerIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: exit 0 with all selected tests green. This covers both constructor paths, the canonical executor boundary, the
existing outer-state transaction scenario, and the new compatibility regression.

- [x] **Step 4: Run the bounded U4/U5/U6 architecture regression gate**

Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=DomainEventModelConvergenceGuardTest,U5IntegrationRetirementGuardTest,NeutralReceiveBoundaryGuardTest,EventBusRetirementGuardTest,EventBusShimRetirementGuardTest,DeprecatedManifestRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: exit 0, 32 tests, 0 failures, 0 errors, 0 skipped. This bounded gate excludes the known unrelated
`U4DecisionConsistencyGuardTest` migration-guide wording failure from the prior overall-U6 review; this remediation must not
silently repair or claim closure of that separate finding.

- [x] **Step 5: Run static and build checks**

Run:

```bash
git diff --check
```

Then run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -DskipTests install
```

Expected: both commands exit 0.

- [x] **Step 6: Commit the code and test together**

```bash
git add \
  orion-spring/src/main/java/com/orion/spring/event/receive/ReceivedEventHandlerInvoker.java \
  orion-integration-test/src/test/java/com/orion/it/event/RepositoryConstructorReceiptTransactionIT.java
git commit -m "fix(2.3-U6): restore repository invoker transaction boundary"
```

Do not include acceptance documents in this commit.

## Chunk 2: Acceptance Propagation And Closure

### Task 3: Persist follow-up evidence without rewriting U6-S3 history

**Files:**

- Modify: `document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`
- Modify: `docs/superpowers/validation/2026-08-18-u6-repository-constructor-transaction-review-closure-ledger.md`
- Modify: `docs/superpowers/plans/2026-08-18-u6-repository-constructor-transaction-safety.md`

- [x] **Step 1: Append the U6-S3 P1 follow-up**

Append a section after the existing P2 follow-up. Record:

- finding `U6S3-TX-P1-01` and baseline `9bdafc6`;
- root cause: the public repository constructor directly created an unproxied executor;
- assertion-level MySQL RED values and exact failed assertions;
- the code commit hash and the `consume` `REQUIRES_NEW` safety net;
- identical GREEN and focused regression commands/counts;
- explicit preservation of the historical U6-S3 TDD deviation;
- canonical shared-executor ownership and the compatibility-only role of the outer transaction.

- [x] **Step 2: Synchronize the acceptance index**

Keep U6-S3's conditional historical-TDD status. Add the P1 transaction follow-up and code hash to its existing index row;
do not promote the slice to unconditional acceptance.

- [x] **Step 3: Bring the closure ledger to VERIFIED, but not CLOSED**

Replace applicable pending runtime fields with exact RED, GREEN, regression, code-commit, and propagation evidence. Add the
new remediation plan as its own `CURRENT` propagation row. Move `U6S3-TX-P1-01` through `IMPLEMENTED -> VERIFIED`, while
leaving final review fields pending and the Closure Report `PARTIALLY CLOSED`. Do not write `CLOSED` before Step 6.

- [x] **Step 4: Run documentation and focused acceptance checks**

Run:

```bash
git diff --check
```

Run these deterministic checks:

```bash
U6_TX_CODE_COMMIT=$(git log -1 --format=%h -- orion-spring/src/main/java/com/orion/spring/event/receive/ReceivedEventHandlerInvoker.java)
rg -c "$U6_TX_CODE_COMMIT" \
  document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md
rg -c "$U6_TX_CODE_COMMIT" document/project-refactor-plan/acceptance/README.md
rg -c "$U6_TX_CODE_COMMIT" \
  docs/superpowers/validation/2026-08-18-u6-repository-constructor-transaction-review-closure-ledger.md
```

Expected: each `rg -c` prints exactly `1`, proving the actual Task 2 code hash appears once in the acceptance follow-up,
acceptance index, and closure ledger.

```bash
rg -l "U6S3-TX-P1-01" \
  document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md \
  docs/superpowers/validation/2026-08-18-u6-repository-constructor-transaction-review-closure-ledger.md
```

Expected: exactly the two supplied paths.

```bash
rg -l "assertion-level RED" \
  document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md \
  docs/superpowers/validation/2026-08-18-u6-repository-constructor-transaction-review-closure-ledger.md \
  | wc -l
rg -l "identical GREEN" \
  document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md \
  docs/superpowers/validation/2026-08-18-u6-repository-constructor-transaction-review-closure-ledger.md \
  | wc -l
rg -l "REQUIRES_NEW" \
  document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md \
  docs/superpowers/validation/2026-08-18-u6-repository-constructor-transaction-review-closure-ledger.md \
  | wc -l
rg -l "retry" \
  document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md \
  docs/superpowers/validation/2026-08-18-u6-repository-constructor-transaction-review-closure-ledger.md \
  | wc -l
```

Expected: every command prints exactly `2`, proving RED, GREEN, transaction propagation, and retry evidence independently on
both required surfaces.

```bash
rg -c "2.3-U6-S3.*历史 TDD 门禁未满足.*P1.*transaction" \
  document/project-refactor-plan/acceptance/README.md
```

Expected: `1`, proving exactly one U6-S3 index row retains the conditional historical-TDD status and names the new P1
follow-up.

Preserve the original TDD section byte-for-byte. Both commands below must print
`4d911319cead0b4c669bfc264481e18b848895029018beb4141dd5bab6ea609d`:

```bash
git show 8114aa7:document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md \
  | sed -n '/## 5. TDD 证据/,/## 6. 过程偏差记录/p' \
  | shasum -a 256
```

```bash
sed -n '/## 5. TDD 证据/,/## 6. 过程偏差记录/p' \
  document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md \
  | shasum -a 256
```

- [x] **Step 5: Perform final Standards and Spec re-review**

Review the fixed range from baseline `9bdafc6` through the code commit plus the uncommitted acceptance diff against the
approved design and this plan.

Standards review must check TDD evidence identity, append-only history, separate design/plan/code/docs commits, exact test
commands and counts, and no unrelated scope. Spec review must check Spring proxy interception, repository-constructor
selection, real JPA and MySQL side effects, rollback, exact exception propagation, retry execution, and unchanged canonical
starter semantics.

Each reviewer must return an explicit `PASS` or concrete P0-P2 findings. Persist both results in the ledger. Any P0-P2
finding blocks closure and the acceptance commit; return to the relevant task, fix it, rerun affected verification, and
repeat both reviews.

- [x] **Step 6: Close the ledger only after both reviews pass**

After both axes report `PASS`, set every applicable propagation surface to `CURRENT`, justified `NOT_APPLICABLE`, or
`HISTORICAL_WITH_FOLLOWUP` for the preserved original U6-S3 implementation plan. Record the review inputs/results, move the
finding from `VERIFIED -> CLOSED`, and change the Closure Report to `CLOSED`. Any unexplained `STALE` surface or missing
proof continues to block closure.

- [x] **Step 7: Commit acceptance evidence separately**

```bash
git add \
  document/project-refactor-plan/acceptance/09-execution-plan-2.x-unified-bus/2x-u6-s3-shared-local-broker-receipts.md \
  document/project-refactor-plan/acceptance/README.md \
  docs/superpowers/validation/2026-08-18-u6-repository-constructor-transaction-review-closure-ledger.md \
  docs/superpowers/plans/2026-08-18-u6-repository-constructor-transaction-safety.md
git commit -m "docs(2.3-U6): close repository transaction follow-up"
```

- [x] **Step 8: Verify final repository state**

Run `git status --short --branch`, `git log --oneline --reverse 9bdafc6..HEAD`,
`git log --stat --oneline --reverse 9bdafc6..HEAD`, and `git diff 9bdafc6..HEAD --check`. Inspect every remediation commit in
the fixed range rather than assuming a four-commit position: report the design commit, plan commit, every code or review-fix
commit, and the final acceptance commit. Confirm that no code commit contains acceptance files and no acceptance commit
contains production/test code. Do not merge to `main`.

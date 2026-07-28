# SR-3b Lock/Application/Outbox Shim Retirement Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Retire the approved 14 lock/application/outbox compatibility shims while preserving the remaining public contracts, mediator behavior, topic-resolution semantics, and direct package-cycle invariant.

**Architecture:** Treat SR-3b as one source-breaking release boundary. First create a source-level retirement guard and characterization tests; migrate active filters, handler scanning, and topic paths to their retained APIs; then delete the complete manifest atomically. The core→outbox cycle is removed through the sanctioned ArchUnit refreeze flow before the cycle rule becomes a direct, non-frozen invariant.

**Tech Stack:** Java 21, Maven multi-module reactor, JUnit 5, AssertJ, Mockito, Logback test appender, Spring Boot, ArchUnit, Testcontainers (Redis/MySQL).

> **Execution status (2026-07-28):** Completed. The retained-port Worker ID test is named `DefaultWorkerIdGeneratorTest` after relocation to `orion-integration-test`; it replaces the planned shim-test name, not a second shim test.

---

## Scope and fixed decisions

- Design authority: `docs/superpowers/specs/2026-07-28-sr-3b-shim-retirement-design.md`, ADR-0007 §3.3/§3.4/§3.7, and `document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md` §SR-3b.
- Delete exactly these 14 sources, and no redline type:
  1. `orion-core/src/main/java/com/orion/core/lock/DistributedLock.java`
  2. `orion-core/src/main/java/com/orion/core/lock/LockAdapter.java`
  3. `orion-core/src/main/java/com/orion/core/exception/OrionLockException.java`
  4. `orion-core/src/main/java/com/orion/core/application/Command.java`
  5. `orion-core/src/main/java/com/orion/core/application/Query.java`
  6. `orion-core/src/main/java/com/orion/core/application/Request.java`
  7. `orion-core/src/main/java/com/orion/core/application/annotation/CommandHandler.java`
  8. `orion-core/src/main/java/com/orion/core/application/annotation/QueryHandler.java`
  9. `orion-core/src/main/java/com/orion/core/application/annotation/Subscribe.java`
  10. `orion-core/src/main/java/com/orion/core/application/mediator/PipelineBehavior.java`
  11. `orion-core/src/main/java/com/orion/core/domain/EntityId.java`
  12. `orion-core/src/main/java/com/orion/core/outbox/WorkerIdGenerator.java`
  13. `orion-core/src/main/java/com/orion/core/outbox/DefaultWorkerIdGenerator.java`
  14. `orion-core/src/main/java/com/orion/core/outbox/OutboxRepository.java`
- Keep: `core.event.integration.IntegrationEvent`, `ReceivedEventRepository`, all event-data wrappers, `core.outbox.OutboxEventEntity`, `core.outbox.OutboxEventFactory`, `OutboxEventEntity#getEventType()`, `RequestHandler`, `IMediator`, `CommandLock`, `LockConfig`, `PipelineBehaviorRegistry`, and all real query-JPA types.
- Filter contract is fixed: direct filters preserve the old adapter's `next.next(...)` rule—runtime exceptions pass through; checked downstream exceptions are wrapped in `RuntimeException`. `CommandLockBehavior` must *not* wrap checked exceptions from `tryAcquire` or `LockAdapter.close`; those remain declared exceptions until an outer filter or `Mediator` handles them.
- Topic contract is fixed: the selected resolver wins when it returns a value satisfying `resolved != null && !resolved.isEmpty()`. Thus a custom resolver may supply a topic for a blank `@Published.topic`; a custom whitespace-only value remains accepted unchanged. Only `null` or `""` falls into the `@Published` fail-fast/LOCAL fallback branch. SR-3b must not alter this predicate.
- Do not delete a subset of the manifest in an intermediate commit. The source guard is intentionally RED until all active references have migrated and the full deletion is ready.

## File map

| Responsibility | Files |
| --- | --- |
| Retirement proof | Create `orion-integration-test/src/test/java/com/orion/it/arch/LockApplicationOutboxShimRetirementGuardTest.java`; modify `ShimImportMigrationGuardTest.java` |
| Direct filter behavior | Modify `orion-core/src/main/java/com/orion/core/mediator/behavior/{LoggingBehavior,CommandLockBehavior}.java`, `orion-spring/src/main/java/com/orion/spring/mediator/behavior/ValidationBehavior.java`; create their focused unit tests; manage test Logback in `orion-bom/pom.xml` and `orion-core/pom.xml` |
| Mediator and handlers | Modify `PipelineBehaviorRegistry.java`, `HandlerRegistry.java`, `MediatorFilterChainTest.java`, `EventBusConfig.java`, `StarterCoreAutoConfigurationTest.java`, `OrionHandlerBeanDefinitionRegistrar.java`, and stale mediator Javadocs |
| Topic and annotation cutover | Modify `IntegrationEvent.java`, `TopicRegistry.java`, `TopicResolver.java`, `DefaultTopicResolver.java`, Redis/Kafka Javadocs, and their topic tests; delete `LegacyCoreSubscribeEvent.java` |
| Manifest and dependency cleanup | Delete all 14 manifest files; remove the `orion-outbox-core` dependency from `orion-core/pom.xml`; relocate/delete the shim-only `DefaultWorkerIdGeneratorTest` while retaining port behavior coverage |
| Architecture proof | Modify `PackageCycleTest.java`, `ArchitectureRules.java`, `archunit.properties`, and only ArchUnit-generated changes below `arch-violations-store/`; update its README after the sanctioned refreeze |
| Final evidence | Create `document/project-refactor-plan/acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md`; update `acceptance/README.md` and factual SR-3b status in `09-execution-plan-2.x-shim-retirement.md` |

## Chunk 1: Guard, direct Filter migration, and API-only handler discovery

### Task 1: Add the exact SR-3b retirement guard and capture the required RED

**Files:**
- Create: `orion-integration-test/src/test/java/com/orion/it/arch/LockApplicationOutboxShimRetirementGuardTest.java`
- Read/reference: `orion-integration-test/src/test/java/com/orion/it/arch/EventBusShimRetirementGuardTest.java`

- [x] **Step 1: Write the manifest and source-absence test.**

Use the SR-3a guard's repository-root discovery and comment stripping, but give this test its own 14-item source manifest and type manifest:

```java
private static final Set<String> RETIRED_TYPES = Set.of(
        "com.orion.core.lock.DistributedLock",
        "com.orion.core.lock.LockAdapter",
        "com.orion.core.exception.OrionLockException",
        "com.orion.core.application.Command",
        "com.orion.core.application.Query",
        "com.orion.core.application.Request",
        "com.orion.core.application.annotation.CommandHandler",
        "com.orion.core.application.annotation.QueryHandler",
        "com.orion.core.application.annotation.Subscribe",
        "com.orion.core.application.mediator.PipelineBehavior",
        "com.orion.core.domain.EntityId",
        "com.orion.core.outbox.WorkerIdGenerator",
        "com.orion.core.outbox.DefaultWorkerIdGenerator",
        "com.orion.core.outbox.OutboxRepository");
```

`RETIRED_SOURCE_FILES` must contain the fourteen exact paths listed in **Scope and fixed decisions**. `manifestSourceFilesAreGone()` resolves each path against the discovered repository root and fails with the sorted list of remaining files.

- [x] **Step 2: Add token-safe reference and simple-name-edge scans.**

Scan every `src/main/java` and `src/test/java` Java file, every `src/main/resources` and `src/test/resources` file, and every module/root `pom.xml`. Strip comments only for Java source. Exclude only this guard's own file; do not exclude production or test callers. Use lexical FQN boundaries:

```java
private static Pattern exactTypePattern(String type) {
    return Pattern.compile("(?<![\\w$])" + Pattern.quote(type) + "(?![\\w$])");
}
```

Keep string literals in the scan so reflective/configuration references are caught. For each retired type, scan Java files in its former package for `extends`, `implements`, and generic `extends` simple-name edges, following the `findSimpleNameEdges(...)` implementation in `EventBusShimRetirementGuardTest`.

- [x] **Step 3: Add explicit runtime-compatibility branch assertions to the guard.**

After manifest deletion the following source conditions must all be false; express them as `assertNoMatch(...)` checks over comment-stripped code so a later reintroduction fails even if it avoids an import:

```java
assertNoMatch(repoRoot,
        "orion-core/src/main/java/com/orion/core/application/mediator/impl/PipelineBehaviorRegistry.java",
        Pattern.compile("\\b(addBehavior|getBehaviors|PipelineBehavior)\\b"), violations);
assertNoMatch(repoRoot,
        "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java",
        Pattern.compile("core\\.application\\.annotation\\.Subscribe"), violations);
assertNoMatch(repoRoot,
        "orion-spring/src/main/java/com/orion/spring/event/integration/TopicRegistry.java",
        Pattern.compile("core\\.application\\.annotation\\.Subscribe"), violations);
```

Do not make `IntegrationEvent`, `OutboxEventEntity`, `OutboxEventFactory`, `RequestHandler`, `IMediator`, `CommandLock`, or `LockConfig` part of the manifest or these absence assertions.

- [x] **Step 4: Run the guard before changing production code and record the RED evidence.**

Run:

```bash
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=LockApplicationOutboxShimRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: RED, listing the present manifest sources and/or active references. Save the command and the relevant failure excerpt for the final acceptance record; do not commit a failing test by itself.

### Task 2: Characterize the direct Filter contracts before changing their declarations

**Files:**
- Modify: `orion-bom/pom.xml`
- Modify: `orion-core/pom.xml`
- Create: `orion-core/src/test/java/com/orion/core/mediator/behavior/LoggingBehaviorTest.java`
- Create: `orion-core/src/test/java/com/orion/core/mediator/behavior/CommandLockBehaviorTest.java`
- Create: `orion-spring/src/test/java/com/orion/spring/mediator/behavior/ValidationBehaviorTest.java`

- [x] **Step 1: Add a test-only Logback binding managed by the repository BOM.**

Add a `logback.version` property set to `1.5.12` and a managed `ch.qos.logback:logback-classic` dependency in `orion-bom/pom.xml`. Add that artifact with `<scope>test</scope>` in `orion-core/pom.xml`; leave all production dependency scopes unchanged. This gives the logging characterization a real `ListAppender` without adding a production logging implementation.

- [x] **Step 2: Write `LoggingBehaviorTest` against `filter(...)`, not `handle(...)`.**

Attach a `ListAppender<ILoggingEvent>` to the Logback logger for `LoggingBehavior`, invoke `filter(...)` with a minimal `Exchange<Request>` and a next-chain lambda, and detach/stop the appender in `finally`. Cover both paths:

```java
assertThrows(RuntimeException.class,
        () -> behavior.filter(exchange, ignored -> { throw failure; }));
assertThat(appender.list)
        .extracting(ILoggingEvent::getFormattedMessage)
        .anyMatch(message -> message.contains("failed after"));
```

For a checked `IOException` from `next.next(exchange)`, assert the thrown value is `RuntimeException` with that `IOException` as its direct cause and that the error log is present. For success, assert `next` is called exactly once and the completed log is present.

- [x] **Step 3: Write the Validation direct-filter tests.**

Use Mockito's existing `Validator` test dependency in `orion-spring`. A `@Validated` request with one mocked `ConstraintViolation<Request>` must throw `IllegalArgumentException` and leave a next-call counter at zero. A valid `@Validated` request calls the next chain once. A checked exception from next must become a `RuntimeException` whose direct cause is the checked exception:

```java
RuntimeException thrown = assertThrows(RuntimeException.class,
        () -> behavior.filter(exchange, ignored -> { throw new IOException("next"); }));
assertInstanceOf(IOException.class, thrown.getCause());
```

- [x] **Step 4: Write the CommandLock direct-filter tests with a local fake lock.**

Create a local `RecordingDistributedLock implements com.orion.lock.DistributedLock` and construct its successful adapter as `new LockAdapter("token", recordingLock)`. Cover all five cases:

1. a plain `Command` calls the next chain once and does not acquire a lock;
2. a `Command & CommandLock` whose `tryAcquire` returns `null` throws `CommandLockedException` and does not call next;
3. a successful locked command calls next once and causes exactly one `release` via `LockAdapter.close()`;
4. a checked exception from next becomes `RuntimeException` with the checked exception as its direct cause;
5. checked exceptions from `tryAcquire` and from `release` each escape `filter(...)` as the *same* declared exception instance, rather than gaining a new `RuntimeException` wrapper.

Use a nested request type such as:

```java
record LockedCommand(LockConfig config) implements Command<String>, CommandLock { }
```

The final two cases are a compatibility assertion for the old `@SneakyThrows` path, not a new error policy.

- [x] **Step 5: Run the focused characterization tests.**

Run:

```bash
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-core,orion-spring -am \
  -Dtest=LoggingBehaviorTest,CommandLockBehaviorTest,ValidationBehaviorTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: GREEN on the pre-migration behavior. The deliberately RED condition for this structural migration is Task 1's source-retirement guard; these tests lock the behavior that must remain green after the declaration change.

### Task 3: Replace `PipelineBehavior` with direct filters and remove legacy handler discovery

**Files:**
- Modify: `orion-core/src/main/java/com/orion/core/mediator/behavior/LoggingBehavior.java`
- Modify: `orion-core/src/main/java/com/orion/core/mediator/behavior/CommandLockBehavior.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/mediator/behavior/ValidationBehavior.java`
- Modify: `orion-core/src/main/java/com/orion/core/application/mediator/impl/PipelineBehaviorRegistry.java`
- Modify: `orion-core/src/test/java/com/orion/core/application/mediator/impl/MediatorFilterChainTest.java`
- Modify: `orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/EventBusConfig.java`
- Modify: `orion-spring-boot-starter-core/src/test/java/com/orion/starter/autoconfigure/StarterCoreAutoConfigurationTest.java`
- Modify: `orion-core/src/main/java/com/orion/core/application/mediator/impl/HandlerRegistry.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/scan/OrionHandlerBeanDefinitionRegistrar.java`
- Modify: `orion-core/src/main/java/com/orion/core/application/{RequestHandler.java,mediator/IMediator.java}`
- Modify: `orion-api/src/main/java/com/orion/api/filter/FilterType.java`

- [x] **Step 1: Convert and verify `LoggingBehavior` alone.**

Replace `PipelineBehavior<Request, Object>` with `Filter<Exchange<Request>>`, retain `@FilterType({COMMAND, QUERY})` and `order() == 100`, and read the request from `exchange.request()`. Preserve the start/completion/error timing messages around this direct chain:

```java
@Override
public void filter(Exchange<Request> exchange, FilterChain<Exchange<Request>> next) {
    String requestName = exchange.request().getClass().getSimpleName();
    long start = System.currentTimeMillis();
    log.info("Processing request: {}", requestName);
    try {
        next.next(exchange);
        log.info("Request {} completed in {} ms", requestName, System.currentTimeMillis() - start);
    } catch (RuntimeException exception) {
        log.error("Request {} failed after {} ms", requestName, System.currentTimeMillis() - start, exception);
        throw exception;
    } catch (Exception exception) {
        log.error("Request {} failed after {} ms", requestName, System.currentTimeMillis() - start, exception);
        throw new RuntimeException(exception);
    }
}
```

Run:

```bash
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-core -am -Dtest=LoggingBehaviorTest -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: GREEN, including ListAppender assertions for success and failure logs.

- [x] **Step 2: Convert and verify `ValidationBehavior` alone.**

Replace `PipelineBehavior<Request, Object>` with `Filter<Exchange<Request>>`, retain `@FilterType({COMMAND, QUERY})` and order `150`, execute validation before continuing, then use the same runtime-pass-through / checked-wrap pattern only around `next.next(exchange)`. Do not invoke the next chain after `IllegalArgumentException` from validation.

Run:

```bash
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-spring -am -Dtest=ValidationBehaviorTest -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: GREEN: invalid requests remain short-circuited and checked downstream exceptions remain wrapped once.

- [x] **Step 3: Convert and verify `CommandLockBehavior` alone.**

Replace `PipelineBehavior<Request, Object>` with `Filter<Exchange<Request>>`, retain `@FilterType(COMMAND)` and order `200`, and remove Lombok `@SneakyThrows`. Keep lock acquisition and the try-with-resources *outside* the next-chain exception adapter:

```java
@Override
public void filter(Exchange<Request> exchange, FilterChain<Exchange<Request>> next) throws Exception {
    Request request = exchange.request();
    if (!(request instanceof CommandLock lockAware)) {
        nextOrWrapChecked(exchange, next);
        return;
    }
    LockConfig config = lockAware.config();
    try (LockAdapter lock = distributedLock.tryAcquire(config.getLockKey(), config.getTimeout(), config.getUnit())) {
        if (lock == null) {
            throw new CommandLockedException(config.getLockKey());
        }
        nextOrWrapChecked(exchange, next);
    }
}
```

`nextOrWrapChecked(...)` catches only exceptions from `next.next(exchange)`. It rethrows runtime exceptions and wraps checked downstream exceptions; acquisition/close checked exceptions pass through the `throws Exception` signature untouched.

Run:

```bash
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-core -am -Dtest=CommandLockBehaviorTest -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: GREEN, including the exact direct-cause assertions for downstream vs. acquisition/release checked exceptions.

- [x] **Step 4: Reduce `PipelineBehaviorRegistry` to a Filter registry.**

Remove the `PipelineBehavior` import, `addBehavior`, `getBehaviors`, and the `instanceof PipelineBehavior` command-only branch. Retain `addFilter`, `getFilters`, cache invalidation, `@FilterType` filtering, ordering, `size`, and `isEmpty`. Its fallback support rule becomes:

```java
private boolean supports(Filter<? extends Exchange<?>> filter, ExchangeType type) {
    FilterType annotation = filter.getClass().getAnnotation(FilterType.class);
    return annotation == null || Stream.of(annotation.value()).anyMatch(type::equals);
}
```

Rename only stale comments/log text; do not rename the class or alter `MediatorAutoConfig`'s bean wiring.

- [x] **Step 5: Update mediator/starter regression tests for real Filters.**

Remove `LegacyBehavior`, `legacyPipelineBehaviorDefaultsToCommandOnly`, and all old imports from `MediatorFilterChainTest`. Retain order, query-selection, cache invalidation, and short-circuit assertions.

In `StarterCoreAutoConfigurationTest`, replace the legacy-behavior configuration with a named runtime class so the annotation is on the class inspected by routing:

```java
@FilterType(ExchangeType.COMMAND)
static final class CommandOnlyStarterFilter implements Filter<Exchange<Request>> {
    private final AtomicInteger invoked = new AtomicInteger();
    @Override public void filter(Exchange<Request> exchange, FilterChain<Exchange<Request>> next) throws Exception {
        invoked.incrementAndGet();
        next.next(exchange);
    }
}
```

Expose that exact type from a `@Bean` method. Assert it is registered for COMMAND but absent from EVENT; publish a domain event and assert `invoked` remains zero. This proves `EventBusConfig` now passes all Filter beans through and `InMemoryEventBus` itself enforces the `@FilterType(EVENT)` boundary.

- [x] **Step 6: Remove the legacy `instanceof` exclusion from `EventBusConfig`.**

Delete the `PipelineBehavior` import and private `eventFilters(...)` method. Pass the injected `filters` list directly to `new InMemoryEventBus(...)`. Do not add a replacement type check; the event bus's existing `supportsEvent(...)` is the sole authority.

- [x] **Step 7: Make handler recognition API-only and retain API handler discovery.**

In `HandlerRegistry`, make `isCommandHandler` and `isQueryHandler` test only `com.orion.api.annotation.*`; change the warning to omit “old or new path”. In `OrionHandlerBeanDefinitionRegistrar`, remove `OLD_*` constants, their scanner filters, and their bean-name metadata fallbacks. Keep API annotation discovery, explicit scan packages, environment property scanning, and Spring Boot package inference unchanged.

The API `CommandHandler` and `QueryHandler` annotations intentionally have no `value` member. Keep their default Spring bean-name behavior and exercise an API-only handler through `IMediator`; do not add an unsupported custom bean-name member merely to test the legacy-path removal. This prevents the old-metadata cleanup from regressing the retained API annotation path.

Update the stale old-path Javadocs in `RequestHandler`, `IMediator`, and `FilterType`; do not remove those retained interfaces/classes.

- [x] **Step 8: Run the mediator and starter slice, then commit the green migration.**

Run:

```bash
mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-core,orion-spring,orion-spring-boot-starter-core -am \
  -Dtest=LoggingBehaviorTest,CommandLockBehaviorTest,ValidationBehaviorTest,MediatorFilterChainTest,StarterCoreAutoConfigurationTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: GREEN. Then commit only these filter/handler source, test, and managed-test-dependency changes:

```bash
git add orion-bom/pom.xml orion-core/pom.xml \
  orion-core/src/main/java/com/orion/core/mediator/behavior/LoggingBehavior.java \
  orion-core/src/main/java/com/orion/core/mediator/behavior/CommandLockBehavior.java \
  orion-core/src/main/java/com/orion/core/application/mediator/impl/PipelineBehaviorRegistry.java \
  orion-core/src/main/java/com/orion/core/application/mediator/impl/HandlerRegistry.java \
  orion-core/src/main/java/com/orion/core/application/RequestHandler.java \
  orion-core/src/main/java/com/orion/core/application/mediator/IMediator.java \
  orion-core/src/test/java/com/orion/core/application/mediator/impl/MediatorFilterChainTest.java \
  orion-core/src/test/java/com/orion/core/mediator/behavior/LoggingBehaviorTest.java \
  orion-core/src/test/java/com/orion/core/mediator/behavior/CommandLockBehaviorTest.java \
  orion-spring/src/main/java/com/orion/spring/mediator/behavior/ValidationBehavior.java \
  orion-spring/src/main/java/com/orion/spring/scan/OrionHandlerBeanDefinitionRegistrar.java \
  orion-spring/src/test/java/com/orion/spring/mediator/behavior/ValidationBehaviorTest.java \
  orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/EventBusConfig.java \
  orion-spring-boot-starter-core/src/test/java/com/orion/starter/autoconfigure/StarterCoreAutoConfigurationTest.java \
  orion-api/src/main/java/com/orion/api/filter/FilterType.java
git diff --cached --name-only
git diff --cached --check
git commit -m "refactor(2x-SR-3b): migrate mediator filters and handler annotations"
```

The name-only output must exactly match the explicit Task-3 add list above. If it has any additional path, do not commit or unstage another person's work; unstage only Task-3 paths if a retry is needed.

## Chunk 2: API-only topic resolution and atomic source retirement

### Task 4: Remove legacy `@Subscribe` reads while preserving adapter-level topic semantics

**Files:**
- Modify: `orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java`
- Modify: `orion-spring/src/main/java/com/orion/spring/event/integration/TopicRegistry.java`
- Modify: `orion-event-core/src/main/java/com/orion/event/core/integration/{TopicResolver,DefaultTopicResolver}.java`
- Modify: `orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/RedisEventBus.java`
- Modify: `orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/KafkaEventBus.java`
- Modify: `orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/CoreEventConfig.java`
- Modify: `orion-api/src/main/java/com/orion/api/annotation/Published.java`
- Delete: `orion-integration-test/src/test/java/com/orion/it/event/LegacyCoreSubscribeEvent.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/event/{TopicResolverTest,RedisEventBusTopicResolverStandaloneIT,RedisEventBusTopicResolverStarterCoreIT,RedisEventBusTopicResolverStubIT}.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/kafka/KafkaEventBusPublishTest.java`

- [x] **Step 1: Make `IntegrationEvent` construct its fallback topic from API `@Subscribe` or class name only.**

Replace `generateTopic()` / `resolveCustomTopic()` with a non-deprecated private helper such as `resolveInitialTopic()`:

```java
private String resolveInitialTopic() {
    Subscribe annotation = getClass().getAnnotation(Subscribe.class);
    if (annotation != null && StringUtils.isNotBlank(annotation.value())) {
        return annotation.value();
    }
    return generateDefaultTopic();
}
```

Set `this.topic = resolveInitialTopic()` in the constructor. Delete the `core.application.annotation.Subscribe` reflection and the deprecated method/comment; retain `generateDefaultTopic()`, `IntegrationEvent` itself, and the existing API annotation behavior.

- [x] **Step 2: Make `TopicRegistry` and documentation API-only.**

For non-`@Published` events, keep `DEFAULT_API_RESOLVER.resolveTopic(eventClass)` and return that value (or `null`). Delete the subsequent core-annotation lookup. Do not implement class-name resolution in `TopicRegistry`; Redis/Kafka continue to fall back to `payload.getTopic()`.

Update the Javadocs in `TopicRegistry`, `TopicResolver`, `DefaultTopicResolver`, `CoreEventConfig`, `Published`, `RedisEventBus`, and `KafkaEventBus` to remove all core-`@Subscribe` claims. State the actual selected-resolver rule in both bus docs:

```text
resolver result != null && !resolver result.isEmpty() -> final topic;
otherwise, @Published uses the existing fail-fast/LOCAL branch;
otherwise, payload.getTopic() fallback.
```

Do not change either adapter's `!isEmpty()` condition to `!isBlank()`.

- [x] **Step 3: Replace legacy-only topic tests with retained API/class-name cases.**

Delete `LegacyCoreSubscribeEvent`. Remove its unit assertion from `TopicResolverTest`; retain API `@Subscribe`, blank API annotation, `@Published`, and null-class cases.

In `RedisEventBusTopicResolverStandaloneIT`, replace the legacy event test with `DefaultTopicEvent`: publish it, then assert the real Redis stream key equals `properties.buildStreamKey(event.getTopic())`. This proves the retained no-annotation class-name fallback after the constructor cutover.

In `RedisEventBusTopicResolverStarterCoreIT`, replace the legacy scenario with `ApiSubscribeEvent`. Keep the assertion that the injected resolver is not a `TopicRegistry`, assert `topicResolver.resolveTopic(ApiSubscribeEvent.class)` equals `"api.subscribe.topic"`, and verify the corresponding real Redis stream key after publish. This preserves the adapter wiring proof without asserting deleted behavior.

- [x] **Step 4: Add explicit custom-resolver precedence coverage for both adapters.**

In `RedisEventBusTopicResolverStubIT`, make the registered resolver return `STUB_TOPIC` for ordinary classes and `""` for `PublishedDistributedBlankTopicEvent.class`. Add two cases:

1. publish `PublishedDistributedNoTopicWithSubscribeEvent` and assert the `STUB_TOPIC` stream exists—an empty `@Published.topic` is intentionally overridden by a non-empty custom resolver;
2. publish `PublishedDistributedBlankTopicEvent` and assert the returned `CompletableFuture` is exceptional with `IllegalStateException`, with no blank stream key—custom `""` follows the fail-fast branch.

Keep the existing `ApiSubscribeEvent` override proof. Do not use a whitespace custom result in a test that expects fail-fast; the adapter intentionally treats it as non-empty.

In `KafkaEventBusPublishTest`, generalize the helper to accept a supplied `TopicResolver`. Add the same two assertions using `PublishedDistributedNoTopicWithSubscribeEvent` and `PublishedDistributedBlankTopicEvent`: a non-empty custom resolver produces `STUB_TOPIC`; a resolver returning `""` makes `publish(...)` return an exceptionally completed future whose `join()` cause is `IllegalStateException`. Existing default-resolver tests continue to cover `null` from the default resolver.

- [x] **Step 5: Run the API-topic and adapter suite with real Redis.**

Run:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test,orion-event-bus-redis,orion-event-bus-kafka,orion-spring,orion-spring-boot-starter-core -am \
  -Dskip.testcontainers=false \
  -Dtest=TopicResolverTest,TopicResolverWiringTest,RedisEventBusTopicResolverStandaloneIT,RedisEventBusTopicResolverStarterCoreIT,RedisEventBusTopicResolverStubIT,PublishedMissingTopicFailFastIT,KafkaEventBusPublishTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: GREEN. Redis cases run through Testcontainers; Kafka's publish path remains a unit-level producer-record test, which is appropriate because no broker fidelity behavior changes in SR-3b.

- [x] **Step 6: Commit the green topic cutover before deleting the manifest.**

```bash
git add orion-core/src/main/java/com/orion/core/event/integration/IntegrationEvent.java \
  orion-spring/src/main/java/com/orion/spring/event/integration/TopicRegistry.java \
  orion-event-core/src/main/java/com/orion/event/core/integration/TopicResolver.java \
  orion-event-core/src/main/java/com/orion/event/core/integration/DefaultTopicResolver.java \
  orion-event-bus-redis/src/main/java/com/orion/eventbus/redis/RedisEventBus.java \
  orion-event-bus-kafka/src/main/java/com/orion/eventbus/kafka/KafkaEventBus.java \
  orion-spring-boot-starter-core/src/main/java/com/orion/starter/autoconfigure/CoreEventConfig.java \
  orion-api/src/main/java/com/orion/api/annotation/Published.java \
  orion-integration-test/src/test/java/com/orion/it/event/TopicResolverTest.java \
  orion-integration-test/src/test/java/com/orion/it/event/RedisEventBusTopicResolverStandaloneIT.java \
  orion-integration-test/src/test/java/com/orion/it/event/RedisEventBusTopicResolverStarterCoreIT.java \
  orion-integration-test/src/test/java/com/orion/it/event/RedisEventBusTopicResolverStubIT.java \
  orion-integration-test/src/test/java/com/orion/it/kafka/KafkaEventBusPublishTest.java \
  orion-integration-test/src/test/java/com/orion/it/event/LegacyCoreSubscribeEvent.java
git diff --cached --name-only
git diff --cached --check
git commit -m "refactor(2x-SR-3b): retire legacy subscribe resolution"
```

The name-only output must exactly match the explicit Task-4 add list above. If it has any additional path, do not commit or unstage another person's work; unstage only Task-4 paths if a retry is needed.

### Task 5: Delete the full manifest atomically and turn both source guards GREEN

**Files:**
- Delete: the fourteen exact files enumerated in **Scope and fixed decisions**
- Delete: `orion-core/src/test/java/com/orion/core/outbox/DefaultWorkerIdGeneratorTest.java`
- Create: `orion-integration-test/src/test/java/com/orion/it/outbox/DefaultWorkerIdGeneratorTest.java`
- Modify: `orion-core/pom.xml`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/ShimImportMigrationGuardTest.java`
- Modify: `orion-core/src/main/java/com/orion/core/outbox/{OutboxEventFactory,OutboxEventEntity}.java`
- Modify: `orion-lock-core/src/main/java/com/orion/lock/core/exception/OrionLockException.java`
- Modify: `orion-lock-redis/src/main/java/com/orion/lock/redis/{RedisDistributedLock,config/OrionLockRedisAutoConfig}.java`

- [x] **Step 1: Move the WorkerId behavioral test to the retained port, then remove only the shim test.**

Move the existing shape/stability assertions into `DefaultWorkerIdGeneratorTest`, importing `com.orion.outbox.core.port.DefaultWorkerIdGenerator`. Keep the hostname/UUID and same-instance/unique-instance behavior assertions. Delete the old core-package test; it tested a forwarding shim that no longer exists.

- [x] **Step 2: Delete all 14 source shims in one edit and remove their sole core dependency.**

Delete exactly the fourteen paths from the manifest—do not include `OutboxEventFactory`, `OutboxEventEntity`, `IntegrationEvent`, or any event-data wrapper. Remove only the `orion-outbox-core` dependency block from `orion-core/pom.xml`; retain `orion-lock-core` because `CommandLockBehavior` still uses the real lock port.

Update `OutboxEventFactory` and `OutboxEventEntity` Javadocs to say they are deliberate redline compatibility types retained through 3.0; preserve `OutboxEventEntity#getEventType()` and all enums/default methods. Remove obsolete injection/old-shim claims and unnecessary deprecation suppressions from the lock implementation/autoconfiguration and move `OrionLockException` Javadoc to its final `lock-core` ownership statement.

- [x] **Step 3: Close the SR-1 carrier exception.**

In `ShimImportMigrationGuardTest`, remove `LegacyCoreSubscribeEvent` from `CARRIER_WHITELIST`. Since SR-3b leaves no carrier, remove the whitelist constant and its skip branch entirely, then revise the class Javadoc/display name to say all SR-1 aliases must now be absent. Do not weaken any regex or add a replacement exception.

- [x] **Step 4: Compile the full reactor and run the exact guards that were RED.**

First compile all modules without running their tests:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -DskipTests package
```

Then run the source guards and retained WorkerId port test:

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=LockApplicationOutboxShimRetirementGuardTest,ShimImportMigrationGuardTest,DefaultWorkerIdGeneratorTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

Expected: both guards are GREEN; `LockApplicationOutboxShimRetirementGuardTest` finds no source file, exact FQN/reference, simple-name edge, old registry member, or old `@Subscribe` reflection. A compilation failure at this point is an in-scope call site to migrate, not a reason to restore a shim.

- [x] **Step 5: Record the four-route zero-reference check before the deletion commit.**

Use the guard as the comment-stripped, machine-enforced proof. Then run the following four raw, human-auditable routes. The explicit guard exclusion prevents its intentional FQN manifest from masking an active reference. Routes 1–3 are discovery output: a `0` exit is allowed only while every hit is classified as a comment/Javadoc/history record; any non-comment Java, resource, or POM hit is a blocking active reference. Do not add `|| true` or suppress an `rg` error.

```bash
sr3b_retired_fqn_pattern='(?<![\w$])(?:com\.orion\.core\.lock\.DistributedLock|com\.orion\.core\.lock\.LockAdapter|com\.orion\.core\.exception\.OrionLockException|com\.orion\.core\.application\.Command|com\.orion\.core\.application\.Query|com\.orion\.core\.application\.Request|com\.orion\.core\.application\.annotation\.CommandHandler|com\.orion\.core\.application\.annotation\.QueryHandler|com\.orion\.core\.application\.annotation\.Subscribe|com\.orion\.core\.application\.mediator\.PipelineBehavior|com\.orion\.core\.domain\.EntityId|com\.orion\.core\.outbox\.WorkerIdGenerator|com\.orion\.core\.outbox\.DefaultWorkerIdGenerator|com\.orion\.core\.outbox\.OutboxRepository)(?![\w$])'

# Route 1 — exact FQNs in main/test Java, including reflection strings.
rg -n --pcre2 "$sr3b_retired_fqn_pattern" . \
  --glob '**/src/main/java/**/*.java' --glob '**/src/test/java/**/*.java' \
  --glob '!orion-integration-test/src/test/java/com/orion/it/arch/LockApplicationOutboxShimRetirementGuardTest.java'

# Route 2 — exact FQNs in configuration/resources.
rg -n --pcre2 "$sr3b_retired_fqn_pattern" . \
  --glob '**/src/main/resources/**' --glob '**/src/test/resources/**'

# Route 3 — exact FQNs in every module/root Maven descriptor.
rg -n --pcre2 "$sr3b_retired_fqn_pattern" . --glob 'pom.xml'
```

For route 4, inspect only the former core packages for same-package simple-name `extends`, `implements`, and generic-bound edges. The source guard is the final resolver for these edges; no match may resolve to a retired type. A raw match that has an explicit retained API import must be recorded as such rather than ignored.

```bash
# Route 4 — candidate same-package edges; inspect every result and retain no edge to a retired type.
rg -n -U --pcre2 \
  '\b(?:extends|implements)\b[^;{]*\b(?:DistributedLock|LockAdapter|OrionLockException|Command|Query|Request|CommandHandler|QueryHandler|Subscribe|PipelineBehavior|EntityId|WorkerIdGenerator|DefaultWorkerIdGenerator|OutboxRepository)\b' \
  orion-core/src/main/java orion-core/src/test/java
```

Finally, separately capture raw comment/Javadoc/documentation hits for the fourteen FQNs (including intentional historical design/plan records), classify each as historical or stale, and remove/update every stale source Javadoc before this commit **except** `PackageCycleTest`'s frozen-cycle explanation. That one deferred source hit is intentionally updated and staged with the direct-invariant change in Task 6, where the final refreeze result is known; it must not be left after Task 6. The acceptance record must list the route-1 guard exclusion, every raw hit, this one explicit deferral, and its final classification; the required active-reference result remains zero, and comments never count as an exception.


- [x] **Step 6: Commit only the atomic source retirement.**

Use `git status --short` to verify no user-owned file is staged. Stage deletions only through an explicit path list—never a repository-wide `git add -u`:

```bash
git add -u -- \
  orion-core/src/main/java/com/orion/core/lock/DistributedLock.java \
  orion-core/src/main/java/com/orion/core/lock/LockAdapter.java \
  orion-core/src/main/java/com/orion/core/exception/OrionLockException.java \
  orion-core/src/main/java/com/orion/core/application/Command.java \
  orion-core/src/main/java/com/orion/core/application/Query.java \
  orion-core/src/main/java/com/orion/core/application/Request.java \
  orion-core/src/main/java/com/orion/core/application/annotation/CommandHandler.java \
  orion-core/src/main/java/com/orion/core/application/annotation/QueryHandler.java \
  orion-core/src/main/java/com/orion/core/application/annotation/Subscribe.java \
  orion-core/src/main/java/com/orion/core/application/mediator/PipelineBehavior.java \
  orion-core/src/main/java/com/orion/core/domain/EntityId.java \
  orion-core/src/main/java/com/orion/core/outbox/WorkerIdGenerator.java \
  orion-core/src/main/java/com/orion/core/outbox/DefaultWorkerIdGenerator.java \
  orion-core/src/main/java/com/orion/core/outbox/OutboxRepository.java \
  orion-core/src/test/java/com/orion/core/outbox/DefaultWorkerIdGeneratorTest.java
git add orion-core/pom.xml \
  orion-integration-test/src/test/java/com/orion/it/arch/ShimImportMigrationGuardTest.java \
  orion-integration-test/src/test/java/com/orion/it/arch/LockApplicationOutboxShimRetirementGuardTest.java \
  orion-integration-test/src/test/java/com/orion/it/outbox/DefaultWorkerIdGeneratorTest.java \
  orion-core/src/main/java/com/orion/core/outbox/OutboxEventFactory.java \
  orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java \
  orion-lock-core/src/main/java/com/orion/lock/core/exception/OrionLockException.java \
  orion-lock-redis/src/main/java/com/orion/lock/redis/RedisDistributedLock.java \
  orion-lock-redis/src/main/java/com/orion/lock/redis/config/OrionLockRedisAutoConfig.java
git diff --cached --name-only
git diff --cached --check
git commit -m "refactor(2x-SR-3b): retire lock application outbox shims"
```

Expected: the name-only output contains exactly the explicit Task-5 paths, including every manifest deletion, and no unrelated docs/superpowers/specs or document/design change. If it includes another person's staged path, do not commit or unstage their work; unstage only Task-5 paths if a retry is needed.

## Chunk 3: Direct cycle invariant, architecture review, and final evidence

### Task 6: Refreeze the eliminated cycle through ArchUnit, then make the rule direct

**Files:**
- Modify: orion-integration-test/src/test/java/com/orion/it/arch/PackageCycleTest.java
- Modify temporarily then restore: orion-integration-test/src/test/resources/archunit.properties
- Modify only if generated by ArchUnit: orion-integration-test/src/test/resources/arch-violations-store/{stored.rules,512495d3-3e61-4b9c-9baa-2dd4fbc2e5b4}
- Modify: orion-integration-test/src/test/resources/arch-violations-store/README.md

- [x] **Step 1: Establish the no-manual-store precondition.**

Complete Task 5 first: the entire WorkerId shim pair must be gone and its guard must be green. Before changing the freeze setting, inspect the store diff and retain the exact current property values:

~~~bash
git diff --name-status -- orion-integration-test/src/test/resources/arch-violations-store
git diff -- orion-integration-test/src/test/resources/archunit.properties
~~~

freeze.store.default.allowStoreCreation remains false. Do not delete, truncate, rename, or hand-edit either freeze-store file; only ArchUnit may change them.

- [x] **Step 2: Perform the sanctioned refreeze while the rule is still frozen.**

With apply_patch, temporarily change only freeze.refreeze=false to freeze.refreeze=true in archunit.properties. Leave the freeze wrapper in PackageCycleTest for this run. Then execute:

~~~bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=PackageCycleTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
~~~

Expected: GREEN. ArchUnit retains the rule mapping in stored.rules and rewrites the mapped UUID violation file to an empty set when the core → outbox → core violation is gone. That inert mapping is intentionally retained; it is not an authorization to hand-delete the entry. If the UUID violation file remains non-empty or a new unexpected violation record appears, stop and diagnose the actual remaining dependency.

- [x] **Step 3: Restore normal freeze configuration and verify the generated baseline.**

Use apply_patch to restore freeze.refreeze=false, then immediately repeat the exact PackageCycleTest command from Step 2. Inspect the generated diff:

~~~bash
git diff --check -- orion-integration-test/src/test/java/com/orion/it/arch/PackageCycleTest.java \
  orion-integration-test/src/test/resources/archunit.properties \
  orion-integration-test/src/test/resources/arch-violations-store
git diff --name-status -- orion-integration-test/src/test/resources/arch-violations-store
test -f orion-integration-test/src/test/resources/arch-violations-store/512495d3-3e61-4b9c-9baa-2dd4fbc2e5b4
test ! -s orion-integration-test/src/test/resources/arch-violations-store/512495d3-3e61-4b9c-9baa-2dd4fbc2e5b4
~~~

Expected: the second frozen run is GREEN, the committed configuration ends at freeze.refreeze=false, the mapped UUID file is empty, and every store change is attributable to the prior ArchUnit run. Do not use rm, git rm, or a direct text edit on the store.

- [x] **Step 4: Convert PackageCycleTest from a frozen baseline to a hard rule.**

Remove the static freeze import and change the rule to:

~~~java
ArchRule rule = slices()
        .matching("com.orion.(*)..")
        .should().beFreeOfCycles();
~~~

Rewrite the class Javadoc and test display name to say the top-level package-cycle rule is now direct because SR-3b removed the last compatibility cycle. Do not claim Maven-module cycles are covered by this rule; retain the existing explanation that MavenReactorCycleTest is the primary module-cycle proof.

Run:

~~~bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=PackageCycleTest,MavenReactorCycleTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
~~~

Expected: GREEN with no freeze call in PackageCycleTest; a future package cycle must fail directly.

- [x] **Step 5: Update the store audit README and commit the architecture closure.**

In the store README, preserve the general ModuleBoundaryTest refreeze procedure, but add a factual SR-3b note: the core → outbox → core package-cycle violation set was cleared by the sanctioned refreeze, the retained stored.rules mapping/empty UUID file are inert after PackageCycleTest became direct, and PackageCycleTest is no longer a frozen baseline. This completes the one source-Javadoc deferral declared in Task 5.

Verify that only explicit architecture paths are staged, including only any ArchUnit-generated store changes:

~~~bash
git add orion-integration-test/src/test/java/com/orion/it/arch/PackageCycleTest.java \
  orion-integration-test/src/test/resources/archunit.properties \
  orion-integration-test/src/test/resources/arch-violations-store/README.md
git add -A -- orion-integration-test/src/test/resources/arch-violations-store/stored.rules \
  orion-integration-test/src/test/resources/arch-violations-store/512495d3-3e61-4b9c-9baa-2dd4fbc2e5b4
git diff --cached --name-only
git diff --cached --check -- orion-integration-test/src/test/java/com/orion/it/arch/PackageCycleTest.java \
  orion-integration-test/src/test/resources/archunit.properties \
  orion-integration-test/src/test/resources/arch-violations-store
git commit -m "test(2x-SR-3b): make package cycles a direct invariant"
~~~

The name-only output must be a subset of exactly these five paths and must include PackageCycleTest.java and the store README: PackageCycleTest.java, archunit.properties, the store README, stored.rules, and UUID file 512495d3-3e61-4b9c-9baa-2dd4fbc2e5b4. Because the freeze property is restored to its original false value, archunit.properties is normally absent from the final staged diff; verify that content separately before committing. If the name-only output contains anything else, do not commit or unstage another person's work; unstage only this task's listed paths if a retry is needed.

### Task 7: Revalidate architecture allow-lists without removing retained core contracts

**Files:**
- Modify only if wording is stale: orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java
- Verify: orion-integration-test/src/test/java/com/orion/it/arch/StarterModulesBoundaryTest.java
- Verify: orion-integration-test/src/test/java/com/orion/it/arch/ExampleModulesBoundaryTest.java
- Verify: orion-integration-test/src/test/java/com/orion/it/arch/MavenReactorCycleTest.java

- [x] **Step 1: Audit the actual allow-list usage after source deletion.**

Search ArchitectureRules.java, the root/module POM files, and the boundary tests for every retired FQN/package plus PipelineBehavior. Treat an exact retired FQN allowance or a dependency entry for removed orion-outbox-core from orion-core as a defect. Do not remove the broad com.orion.core.application.. entries from STARTER_CORE_ALLOWED_PACKAGES or EXAMPLE_APPLICATION_ALLOWED_PACKAGES: retained RequestHandler, IMediator, Mediator implementations, and handler scanning still require that namespace.

- [x] **Step 2: Make only factual documentation/allow-list changes.**

Update the STARTER_CORE_ALLOWED_PACKAGES explanatory comment from Pipeline/Behavior language to retained mediator/handler/filter-routing language. Remove an allow-list item only if the Step-1 scan proves it names a retired type/package and no retained production import needs it. Do not broaden an array, weaken an ArchRule, or alter Maven enforcer configuration merely to accommodate a deletion.

- [x] **Step 3: Run the architecture slices and commit any resulting factual cleanup.**

~~~bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=StarterModulesBoundaryTest,ExampleModulesBoundaryTest,MavenReactorCycleTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
~~~

Expected: GREEN. If ArchitectureRules.java changed, stage that one explicit path and commit it separately:

~~~bash
git add orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java
git diff --cached --name-only
git diff --cached --check
git commit -m "docs(2x-SR-3b): align architecture rule rationale"
~~~

The name-only output must be exactly ArchitectureRules.java. If it is not, do not commit or unstage another person's work; unstage only ArchitectureRules.java if this task needs to be retried.

If the Step-1 audit finds no executable allow-list change and only the comment changes, the comment-only commit is still appropriate; if it finds no change at all, do not create an empty commit.

### Task 8: Produce factual acceptance evidence and run the complete regression gate

**Files:**
- Create: document/project-refactor-plan/acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md
- Modify: document/project-refactor-plan/acceptance/README.md
- Modify: document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md

- [x] **Step 1: Run the final source/architecture regression suite.**

~~~bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=LockApplicationOutboxShimRetirementGuardTest,ShimImportMigrationGuardTest,DefaultWorkerIdGeneratorTest,LoggingBehaviorTest,CommandLockBehaviorTest,ValidationBehaviorTest,MediatorFilterChainTest,StarterCoreAutoConfigurationTest,TopicResolverTest,TopicResolverWiringTest,PackageCycleTest,MavenReactorCycleTest,StarterModulesBoundaryTest,ExampleModulesBoundaryTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
~~~

Expected: GREEN. Preserve the Task-1 guard RED excerpt and this final GREEN command/result for the acceptance record.

- [x] **Step 2: Run the Redis/MySQL Testcontainers regression set against real adapters.**

~~~bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dskip.testcontainers=false \
  -Dtest=RedisEventBusTopicResolverStandaloneIT,RedisEventBusTopicResolverStarterCoreIT,RedisEventBusTopicResolverStubIT,PublishedMissingTopicFailFastIT,RedisStreamRecoveryIT,RedisReplayIdempotencyIT,RedisStreamFidelityIT,RedisLockReleaseIT,OutboxStateMachineIT,OutboxConcurrencyIT,OutboxLeaseRecoveryIT,OutboxStartupAutoConfigIT \
  -Dsurefire.failIfNoSpecifiedTests=false test
~~~

Expected: GREEN using real Redis and MySQL containers. Do not replace these with mocks or silently skip them; record any infrastructure prerequisite/failure distinctly from a code failure.

- [x] **Step 3: Run the complete reactor from a clean lifecycle.**

~~~bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -Dskip.testcontainers=false clean install
~~~

Expected: exit 0. This is the only final all-module compilation/test claim permitted in the acceptance record.

- [x] **Step 4: Write only factual completion documentation.**

Create the SR-3b acceptance record using SR-3a as the structural template. It must record:

1. the exact 14-file manifest and redlines retained through 3.0;
2. direct Filter behavior, API-only handler discovery, and the resolver predicate resolved != null && !resolved.isEmpty(), including blank Published.topic, custom empty string, and whitespace preservation;
3. deletion of the final SR-1 carrier exception and the guard's zero active references;
4. the ArchUnit-generated empty UUID violation set with retained inert stored.rules mapping, restored freeze.refreeze=false, and direct PackageCycleTest;
5. the exact commands/results from Steps 1–3, including real Redis/MySQL Testcontainers and the preserved RED→GREEN evidence; and
6. actual commit hashes/dates only after they exist.

Add an SR-3b row to the acceptance README immediately after SR-3a. Update the SR-3b row in the 2.x execution plan from pending wording to completed facts only after every command above is green. Do not alter SR-4a/SR-4b scope or claim their migration/baseline work is complete.

- [x] **Step 5: Stage only the three acceptance documents and commit them.**

~~~bash
git status --short
git add document/project-refactor-plan/acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md \
  document/project-refactor-plan/acceptance/README.md \
  document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md
git diff --cached --name-only
git diff --cached --check
git commit -m "docs(2x-SR-3b): record shim retirement acceptance"
~~~

Expected: the name-only output and staged diff contain exactly the three acceptance paths; they must not include user-owned specs or document/design. If any other path is staged, do not commit or unstage another person's work; unstage only these three task paths if a retry is needed.

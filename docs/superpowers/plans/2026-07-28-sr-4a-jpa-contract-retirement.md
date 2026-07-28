# SR-4a JPA Shim and Deprecated Contract Retirement Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Retire the approved JPA forwarding shims, unused query-JPA APIs, old received-event constructor, and `OutboxEventEntity#getEventType()` contract without changing persistence semantics.

**Architecture:** Add one source-and-reflection retirement guard in `orion-integration-test` before deleting anything; its initial failure records the pre-retirement state and its later success proves the same manifest is gone. Update ADR-0007 and immediate task/migration facts before production deletion, then perform an atomic API, test-support, and Maven-edge removal. Keep `QuerydslWrapper`, the `orion-query-jpa` module, `ReceivedEventRepository`, schema/Flyway assets, and SR-4b closure work out of scope.

**Tech Stack:** Java 21, JUnit Jupiter, AssertJ, Maven reactor, Spring Data JPA, QueryDSL, Lombok, Testcontainers.

---

## File Structure and Scope Lock

| File | Action | Responsibility |
| --- | --- | --- |
| `orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java` | Create | Persistent proof that the SR-4a source manifest, old constructor, obsolete contract methods, active FQN routes, and obsolete POM edges are gone. |
| `document/project-refactor-plan/adr/0007-shim-retirement.md` | Modify | Record the user-approved lack of external consumers and replace the former retain-to-3.0 decision. |
| `document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md` | Modify | Replace SR-4a’s old narrow scope and acceptance criteria with the approved expanded removal set. |
| `document/project-refactor-plan/migration/2.0-ga-upgrade.md` | Modify | Correct immediate facts for `getEventType()` and both query-JPA APIs without adding SR-4b’s final migration chapter. |
| `orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java` | Modify | Make `getEventKind()` the sole abstract event-kind contract. |
| `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java` | Modify | Mirror the same sole abstract contract in the port copy. |
| `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java` | Modify | Remove the obsolete manual `getEventType()` override; Lombok retains `getEventKind()`. |
| `orion-jpa/src/main/java/com/orion/jpa/entity/ReceivedEvent.java` | Modify | Remove only the deprecated one-argument constructor. |
| `orion-test-support-jpa/src/test/java/com/orion/test/jpa/outbox/OutboxRowFixturesTest.java` | Modify | Assert the surviving `getEventKind()` API. |
| `orion-jpa/pom.xml` | Modify | Remove the shim-only direct `orion-query-jpa` dependency; retain its H2 test dependency. |
| `orion-query-jpa/pom.xml` | Modify | Remove ReadDb-only H2 test dependency and Enforcer allow-list entry; retain QueryDSL/JPA/JUnit/AssertJ support. |
| `orion-jpa/src/main/java/com/orion/jpa/extension/{ReadDb,QueryDslHelper}.java` | Delete | Remove old-package forwarding shims. |
| `orion-query-jpa/src/main/java/com/orion/query/jpa/{ReadDb,QueryDslHelper}.java` | Delete | Remove user-confirmed unused real deprecated APIs. |
| `orion-query-jpa/src/test/java/com/orion/query/jpa/{ReadDbJpaTest,Sample}.java` | Delete | Remove the deleted `ReadDb` API test and its private fixture. |
| `orion-query-jpa/src/test/resources/META-INF/persistence.xml` | Delete | Remove the deleted test’s private H2 persistence unit. |
| `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/entity/OutboxEventEntityCompatTest.java` | Delete | Remove the test that exists solely to prove old external-implementation compatibility. |
| `document/project-refactor-plan/acceptance/2x-sr4a-jpa-contract-retirement.md` | Create | Record actual RED/GREEN, delete manifest, test evidence, and explicit SR-4b boundaries. |
| `document/project-refactor-plan/acceptance/{README.md,2x-sr3b-lock-application-outbox-shim-retirement.md}` | Modify | Index SR-4a and mark the old SR-3b residual statement as superseded by the later SR-4a decision without rewriting SR-3b’s historical implementation evidence. |

### Invariants

- Do not alter `core.event.integration.ReceivedEventRepository`, either one-argument default method, `QuerydslWrapper`, the root `orion-query-jpa` module entry, database columns, Flyway migrations, or `event_kind` / `event_type` / `schema_version` data behavior.
- The only remaining event-kind method on both `OutboxEventEntity` interfaces is the non-default `EventType getEventKind()` declaration. `getEventTypeName()`, `getSchemaVersion()`, `getStreamId()`, and `getSequenceNo()` retain their existing defaults.
- `orion-jpa` keeps H2 because `OrionJpaAutoConfigTest` uses it. Only query-JPA’s H2 support is deleted because it exclusively supported `ReadDbJpaTest`.
- Do not claim SR-4b’s final migration guide, test-count reset, or five-run flaky gate is complete.

## Chunk 1: Decision Record and RED Retirement Guard

### Task 1: Add the final-form retirement guard and capture its expected RED

**Files:**

- Create: `orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java`
- Reference: `orion-integration-test/src/test/java/com/orion/it/arch/LockApplicationOutboxShimRetirementGuardTest.java`
- Reference: `orion-jpa/src/main/java/com/orion/jpa/entity/ReceivedEvent.java`
- Reference: `orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java`
- Reference: `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java`

- [ ] **Step 1: Write the final-form failing guard, without touching production code.**

  Create the class in package `com.orion.it.arch`, use JUnit Jupiter + AssertJ, and copy only the repository-root/file-walk helpers from `LockApplicationOutboxShimRetirementGuardTest`. Use these exact constants so the deletion manifest is auditable:

  ```java
  private static final Set<String> RETIRED_TYPES = Set.of(
          "com.orion.jpa.extension.ReadDb",
          "com.orion.jpa.extension.QueryDslHelper",
          "com.orion.query.jpa.ReadDb",
          "com.orion.query.jpa.QueryDslHelper"
  );

  private static final Set<String> RETIRED_FILES = Set.of(
          "orion-jpa/src/main/java/com/orion/jpa/extension/ReadDb.java",
          "orion-jpa/src/main/java/com/orion/jpa/extension/QueryDslHelper.java",
          "orion-query-jpa/src/main/java/com/orion/query/jpa/ReadDb.java",
          "orion-query-jpa/src/main/java/com/orion/query/jpa/QueryDslHelper.java",
          "orion-query-jpa/src/test/java/com/orion/query/jpa/ReadDbJpaTest.java",
          "orion-query-jpa/src/test/java/com/orion/query/jpa/Sample.java",
          "orion-query-jpa/src/test/resources/META-INF/persistence.xml",
          "orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/entity/OutboxEventEntityCompatTest.java"
  );

  private static final Set<String> EVENT_TYPE_CALL_SITES = Set.of(
          "orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java",
          "orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java",
          "orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java",
          "orion-test-support-jpa/src/test/java/com/orion/test/jpa/outbox/OutboxRowFixturesTest.java"
  );

  private static final Pattern LEGACY_EVENT_TYPE_METHOD =
          Pattern.compile("\\bgetEventType\\s*\\(");
  ```

  Implement these seven tests: six retirement checks and one positive check that the explicitly retained query-JPA module and `QuerydslWrapper` surface remain. The guard itself is excluded from its FQN scan so its string constants do not self-match:

  ```java
  @Test
  void manifestFilesAreGone() {
      Path root = findRepoRoot();
      List<String> remaining = RETIRED_FILES.stream()
              .filter(path -> Files.exists(root.resolve(path)))
              .sorted()
              .toList();
      assertThat(remaining).isEmpty();
  }

  @Test
  void activeJavaResourcesAndPomsContainNoRetiredFqn() throws IOException {
      assertThat(findRetiredFqnReferences(findRepoRoot())).isEmpty();
  }

  @Test
  void oldReceivedEventConstructorIsGoneAndConsumerAwareOneRemains() throws Exception {
      assertThatThrownBy(() -> ReceivedEvent.class.getDeclaredConstructor(IntegrationEventData.class))
              .isInstanceOf(NoSuchMethodException.class);
      assertThat(ReceivedEvent.class.getDeclaredConstructor(IntegrationEventData.class, String.class))
              .isNotNull();
      String repository = stripComments(Files.readString(findRepoRoot().resolve(
              "orion-jpa/src/main/java/com/orion/jpa/repository/JpaReceivedEventRepository.java")));
      assertThat(Pattern.compile("new\\s+ReceivedEvent\\s*\\(\\s*eventData\\s*,\\s*consumerId\\s*\\)")
              .matcher(repository).find()).isTrue();
      assertThat(Pattern.compile("new\\s+ReceivedEvent\\s*\\(\\s*eventData\\s*\\)")
              .matcher(repository).find()).isFalse();
  }

  @Test
  void outboxContractsExposeOnlyAbstractGetEventKind() throws Exception {
      assertNoDeclaredMethod(com.orion.core.outbox.OutboxEventEntity.class, "getEventType");
      assertNoDeclaredMethod(com.orion.outbox.core.port.OutboxEventEntity.class, "getEventType");
      assertThat(com.orion.core.outbox.OutboxEventEntity.class
              .getDeclaredMethod("getEventKind").isDefault()).isFalse();
      assertThat(Modifier.isAbstract(com.orion.core.outbox.OutboxEventEntity.class
              .getDeclaredMethod("getEventKind").getModifiers())).isTrue();
      assertThat(com.orion.core.outbox.OutboxEventEntity.class
              .getDeclaredMethod("getEventKind").getReturnType())
              .isEqualTo(com.orion.core.outbox.OutboxEventEntity.EventType.class);
      assertThat(com.orion.outbox.core.port.OutboxEventEntity.class
              .getDeclaredMethod("getEventKind").isDefault()).isFalse();
      assertThat(Modifier.isAbstract(com.orion.outbox.core.port.OutboxEventEntity.class
              .getDeclaredMethod("getEventKind").getModifiers())).isTrue();
      assertThat(com.orion.outbox.core.port.OutboxEventEntity.class
              .getDeclaredMethod("getEventKind").getReturnType())
              .isEqualTo(com.orion.outbox.core.port.OutboxEventEntity.EventType.class);
      assertNoDeclaredMethod(OutboxEvent.class, "getEventType");
      assertThat(OutboxEvent.class.getMethod("getEventKind").getReturnType())
              .isEqualTo(com.orion.core.outbox.OutboxEventEntity.EventType.class);
  }

  @Test
  void activeOutboxSourcesNoLongerMentionGetEventType() throws IOException {
      Path root = findRepoRoot();
      List<String> offenders = new ArrayList<>();
      for (String path : EVENT_TYPE_CALL_SITES) {
          if (LEGACY_EVENT_TYPE_METHOD.matcher(stripComments(Files.readString(root.resolve(path)))).find()) {
              offenders.add(path);
          }
      }
      offenders.sort(String::compareTo);
      assertThat(offenders).isEmpty();
  }

  @Test
  void obsoleteMavenEdgesAreGone() throws IOException {
      Path root = findRepoRoot();
      String jpaPom = Files.readString(root.resolve("orion-jpa/pom.xml"));
      String queryJpaPom = Files.readString(root.resolve("orion-query-jpa/pom.xml"));
      assertThat(jpaPom).doesNotContain("<artifactId>orion-query-jpa</artifactId>");
      assertThat(queryJpaPom).doesNotContain("<artifactId>h2</artifactId>");
      assertThat(queryJpaPom).doesNotContain("<include>com.h2database:h2</include>");
  }

  @Test
  void retainedQueryJpaSurfaceRemains() throws IOException {
      Path root = findRepoRoot();
      assertThat(Files.readString(root.resolve("pom.xml")))
              .contains("<module>orion-query-jpa</module>");
      assertThat(Files.isRegularFile(root.resolve(
              "orion-query-jpa/src/main/java/com/orion/query/jpa/QuerydslWrapper.java")))
              .isTrue();
      assertThat(Files.isRegularFile(root.resolve(
              "orion-query-jpa/src/test/java/com/orion/query/jpa/QuerydslWrapperTest.java")))
              .isTrue();
  }
  ```

  Add these exact helper behaviors; they intentionally match the established SR-3b guard’s audit route rather than using a broad repository grep:

  ```java
  private static List<String> findRetiredFqnReferences(Path root) throws IOException {
      List<String> violations = new ArrayList<>();
      Files.walkFileTree(root, Set.of(), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
          @Override
          public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
              return SKIP_DIRECTORIES.contains(dir.getFileName().toString())
                      ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
              String relative = root.relativize(file).toString().replace('\\', '/');
              if (SELF.equals(relative) || !isAuditedFile(relative)) {
                  return FileVisitResult.CONTINUE;
              }
              String raw = Files.readString(file);
              String scanned = isJavaSource(relative) ? stripComments(raw) : raw;
              RETIRED_TYPES.stream()
                      .filter(type -> exactTypePattern(type).matcher(scanned).find())
                      .forEach(type -> violations.add(relative + " <- " + type));
              return FileVisitResult.CONTINUE;
          }
      });
      violations.sort(String::compareTo);
      return violations;
  }

  private static void assertNoDeclaredMethod(Class<?> type, String methodName) {
      assertThatThrownBy(() -> type.getDeclaredMethod(methodName))
              .isInstanceOf(NoSuchMethodException.class);
  }

  private static boolean isAuditedFile(String relative) {
      return isJavaSource(relative)
              || relative.contains("/src/main/resources/")
              || relative.contains("/src/test/resources/")
              || relative.equals("pom.xml")
              || relative.endsWith("/pom.xml");
  }

  private static boolean isJavaSource(String relative) {
      return relative.endsWith(".java")
              && (relative.contains("/src/main/java/") || relative.contains("/src/test/java/"));
  }

  private static Pattern exactTypePattern(String type) {
      return Pattern.compile("(?<![\\w$])" + Pattern.quote(type) + "(?![\\w$])");
  }

  private static String stripComments(String source) {
      return source.replaceAll("(?s)/\\*.*?\\*/", "")
              .replaceAll("(?m)//.*$", "");
  }

  private static Path findRepoRoot() {
      Path directory = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
      while (directory != null && Files.isDirectory(directory)) {
          if (Files.isDirectory(directory.resolve("orion-core"))
                  && Files.isDirectory(directory.resolve("orion-api"))) {
              return directory;
          }
          directory = directory.getParent();
      }
      throw new IllegalStateException("Repository root not found");
  }
  ```

  Declare `SKIP_DIRECTORIES` as `Set.of("target", ".git", ".idea", "graphify-out", "node_modules")` and set `SELF` to the new test’s repository-relative path. Import `java.lang.reflect.Modifier`; `java.nio.file.FileVisitResult`, `Files`, `Path`, `Paths`, `SimpleFileVisitor`, and `attribute.BasicFileAttributes`; plus `ArrayList`, `List`, `Set`, and `Pattern`. Do not use a broad `getEventType` repository scan: the fixed `EVENT_TYPE_CALL_SITES` list prevents unrelated event-record getters becoming false positives.

- [ ] **Step 2: Run the guard and record the expected RED.**

  Run:

  ```bash
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=JpaShimAndContractRetirementGuardTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Expected: FAIL. At minimum the manifest test reports the eight still-present files, constructor test finds the single-argument overload, contract test finds `getEventType()` / default `getEventKind()`, event-kind source test finds the old token, and POM-edge test finds both stale dependency declarations. Preserve this terminal evidence for the SR-4a acceptance record.

- [ ] **Step 3: Commit the red guard only.**

  ```bash
  git add orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java
  git commit -m "test(2x-SR-4a): add jpa retirement guard"
  ```

  Verify `git status --short` before staging and stage no pre-existing user changes.

### Task 2: Record the superseding ADR decision before source removal

**Files:**

- Modify: `document/project-refactor-plan/adr/0007-shim-retirement.md:57-114`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md:3-119,161-167`
- Modify: `document/project-refactor-plan/migration/2.0-ga-upgrade.md:218-239`

- [ ] **Step 1: Amend ADR-0007 without changing its permanent redline.**

  Replace §3.4’s retain-to-3.0 wording with the 2026-07-28 user-confirmed decision: no external `OutboxEventEntity` implementations exist, so SR-4a removes both `getEventType()` declarations and makes `getEventKind()` abstract. In §3.6 rows ② and ③, change the verdict and task to **delete in SR-4a**; record that there are no external consumers of `com.orion.query.jpa.ReadDb` or `QueryDslHelper`. Update §3.7 / §3.8 manifest rows, §5 consequences, and §6 risk wording consistently. Preserve §3.3’s `ReceivedEventRepository` permanent redline exactly.

- [ ] **Step 2: Update only SR-4a’s immediate planning and migration facts.**

  In the 09 execution plan, first amend every **current manifest** statement: remove the standalone `getEventType()` retain row from §0.1 while retaining the broader `OutboxEventEntity` redline; add the two real query-JPA classes to §0.2’s SR-4a deletion set; change §0.2 ②③ and §0.4’s `getEventType()` / query-JPA rows from retain to delete; and append a dated r19 supersession note so r10/r11 remain truthful historical revisions rather than the current decision. Then replace SR-4a’s former “real query implementation unchanged / retained items registered” scope with all four class deletions, the one constructor deletion, the dual-interface contract change, the `ReadDb` test-only artifact/H2 cleanup, and `orion-jpa` dependency removal. Replace its acceptance criteria with guard RED→GREEN, no active FQN/POM edge, retained `QuerydslWrapper` regression, and full reactor zero-red.

  In migration §3.6, describe `getEventKind()` as the sole abstract contract and state that external implementations using the old method must migrate at the 2.2 breaking window. In §3.7, change the JPA/query-JPA entry to state all four retired classes are gone; do not append SR-4b’s final migration chapter or claim a test baseline/5x result.

- [ ] **Step 3: Validate the documentation delta.**

  Run:

  ```bash
  if awk '/^### 3\.4/{emit=1} /^## 7\./{emit=0} emit' \
      document/project-refactor-plan/adr/0007-shim-retirement.md | \
      rg -n '留至 3\.0|真实实现（留）'; then
    echo 'stale ADR-0007 current decision' >&2
    exit 1
  fi

  if awk '/^### 0\.1/{emit=1} /^### 0\.5/{emit=0} emit' \
      document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md | \
      rg -n '留至 3\.0|真实实现（留）'; then
    echo 'stale current 2.x manifest' >&2
    exit 1
  fi

  if awk '/^## SR-4a /{emit=1} /^## SR-4b /{emit=0} emit' \
      document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md | \
      rg -n '留至 3\.0|真实实现（留）'; then
    echo 'stale SR-4a execution scope' >&2
    exit 1
  fi

  if awk '/^### 3\.6/{emit=1} /^### 退役动作清单/{emit=0} emit' \
      document/project-refactor-plan/migration/2.0-ga-upgrade.md | \
      rg -n '留至 3\.0|真实实现（留）'; then
    echo 'stale immediate migration fact' >&2
    exit 1
  fi
  ```

  Expected: all four guards exit 0 and produce no stale current-decision text. Dated r10/r11 history remains intact, with r19 explicitly recording that the SR-4a decision superseded it; historical acceptance evidence is intentionally handled only after the deletion is real.

- [ ] **Step 4: Commit the decision-document update.**

  ```bash
  git add document/project-refactor-plan/adr/0007-shim-retirement.md \
    document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md \
    document/project-refactor-plan/migration/2.0-ga-upgrade.md
  git commit -m "docs(2x-SR-4a): amend jpa retirement decision"
  ```

## Chunk 2: Atomic Source, Contract, Test, and Dependency Retirement

### Task 3: Delete the obsolete APIs and their dedicated test surface

**Files:**

- Delete: `orion-jpa/src/main/java/com/orion/jpa/extension/ReadDb.java`
- Delete: `orion-jpa/src/main/java/com/orion/jpa/extension/QueryDslHelper.java`
- Delete: `orion-query-jpa/src/main/java/com/orion/query/jpa/ReadDb.java`
- Delete: `orion-query-jpa/src/main/java/com/orion/query/jpa/QueryDslHelper.java`
- Delete: `orion-query-jpa/src/test/java/com/orion/query/jpa/ReadDbJpaTest.java`
- Delete: `orion-query-jpa/src/test/java/com/orion/query/jpa/Sample.java`
- Delete: `orion-query-jpa/src/test/resources/META-INF/persistence.xml`
- Delete: `orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/entity/OutboxEventEntityCompatTest.java`

- [ ] **Step 1: Delete exactly the eight obsolete source/test/resource files.**

  Use the file list above as the deletion manifest. Do not delete `orion-query-jpa/src/main/java/com/orion/query/jpa/QuerydslWrapper.java` or `QuerydslWrapperTest.java`; the first remains the active query helper and the second is its regression suite.

- [ ] **Step 2: Verify source disappearance before changing any unrelated code.**

  Run:

  ```bash
  set -e
  test ! -e orion-jpa/src/main/java/com/orion/jpa/extension/ReadDb.java
  test ! -e orion-jpa/src/main/java/com/orion/jpa/extension/QueryDslHelper.java
  test ! -e orion-query-jpa/src/main/java/com/orion/query/jpa/ReadDb.java
  test ! -e orion-query-jpa/src/main/java/com/orion/query/jpa/QueryDslHelper.java
  test -e orion-query-jpa/src/main/java/com/orion/query/jpa/QuerydslWrapper.java
  test -e orion-query-jpa/src/test/java/com/orion/query/jpa/QuerydslWrapperTest.java
  ```

  Expected: all four negative checks and both retention checks succeed.

### Task 4: Close the surviving contracts and remove obsolete Maven edges

**Files:**

- Modify: `orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java:23-42`
- Modify: `orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java:22-41`
- Modify: `orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java:161-177`
- Modify: `orion-jpa/src/main/java/com/orion/jpa/entity/ReceivedEvent.java:51-62`
- Modify: `orion-test-support-jpa/src/test/java/com/orion/test/jpa/outbox/OutboxRowFixturesTest.java:19`
- Modify: `orion-jpa/pom.xml:33-37`
- Modify: `orion-query-jpa/pom.xml:47-52,80`

- [ ] **Step 1: Replace both legacy event-kind blocks with the final contract.**

  In each `OutboxEventEntity` interface, delete the deprecated `getEventType()` declaration and its delegating `default getEventKind()` body, including JavaDoc that claims binary compatibility. Insert this exact sole declaration in their place:

  ```java
  /**
   * 获取事件种类（DOMAIN / INTEGRATION，列 {@code event_kind}）。
   */
  EventType getEventKind();
  ```

  Leave the defaults for event-type-name, schema-version, stream-id, and sequence-number untouched.

- [ ] **Step 2: Remove the old implementation and use the surviving accessor.**

  Delete `OutboxEvent#getEventType()` and its compatibility JavaDoc/annotations. Do not add a handwritten `getEventKind()` method: class-level Lombok `@Getter` already emits the correct accessor for the `eventKind` field. Change the `OutboxRowFixturesTest` assertion from:

  ```java
  row.getEventType()
  ```

  to:

  ```java
  row.getEventKind()
  ```

- [ ] **Step 3: Remove only the obsolete `ReceivedEvent` constructor.**

  Keep this production constructor unchanged:

  ```java
  public ReceivedEvent(IntegrationEventData<?> eventData, String consumerId) {
      this.eventData = GsonKit.toJson(eventData.getPayload());
      this.eventClass = eventData.getPayload().getClass().getName();
      this.eventId = eventData.getPayload().getId();
      this.consumerId = (consumerId == null || consumerId.isBlank()) ? "__default__" : consumerId;
  }
  ```

  Delete only the deprecated `ReceivedEvent(IntegrationEventData<?>)` overload. Do not change `JpaReceivedEventRepository#save`, which must retain `new ReceivedEvent(eventData, consumerId)`.

- [ ] **Step 4: Remove only the dependency edges made dead by this deletion.**

  Remove the complete direct `com.orion:orion-query-jpa` dependency block from `orion-jpa/pom.xml`. Retain the existing `com.h2database:h2` test block there because `OrionJpaAutoConfigTest` still uses H2.

  Remove the complete H2 test dependency from `orion-query-jpa/pom.xml` and exactly this Enforcer allow-list line:

  ```xml
  <include>com.h2database:h2</include>
  ```

  Retain JUnit Jupiter and AssertJ because `QuerydslWrapperTest` still requires them. Retain QueryDSL, Spring Data JPA, and `commons-lang3`; do not prune further dependencies in SR-4a.

- [ ] **Step 5: Run focused module regressions and make the guard GREEN.**

  Run:

  ```bash
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-query-jpa -am -Dtest=QuerydslWrapperTest \
    -Dsurefire.failIfNoSpecifiedTests=false test

  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-outbox/orion-outbox-jpa -am -Dtest=JpaOutboxEventMapperTest \
    -Dsurefire.failIfNoSpecifiedTests=false test

  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-test-support-jpa -am -Dtest=OutboxRowFixturesTest \
    -Dsurefire.failIfNoSpecifiedTests=false test

  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=JpaShimAndContractRetirementGuardTest,AdapterModulesBoundaryTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Expected: all commands are GREEN. The guard’s six retirement methods prove the exact same removed conditions that produced its recorded RED, while its seventh method proves the retained query-JPA module and `QuerydslWrapper` surface still exist. `JpaOutboxEventMapperTest` proves DOMAIN/INTEGRATION kind behavior, `OutboxRowFixturesTest` proves fixture use of the canonical accessor, and `QuerydslWrapperTest` proves the retained active helper.

- [ ] **Step 6: Commit the atomic source/contract/dependency removal.**

  ```bash
  git add orion-core/src/main/java/com/orion/core/outbox/OutboxEventEntity.java \
    orion-outbox-core/src/main/java/com/orion/outbox/core/port/OutboxEventEntity.java \
    orion-outbox/orion-outbox-jpa/src/main/java/com/orion/outbox/jpa/entity/OutboxEvent.java \
    orion-jpa/src/main/java/com/orion/jpa/entity/ReceivedEvent.java \
    orion-test-support-jpa/src/test/java/com/orion/test/jpa/outbox/OutboxRowFixturesTest.java \
    orion-jpa/pom.xml orion-query-jpa/pom.xml \
    orion-jpa/src/main/java/com/orion/jpa/extension/ReadDb.java \
    orion-jpa/src/main/java/com/orion/jpa/extension/QueryDslHelper.java \
    orion-query-jpa/src/main/java/com/orion/query/jpa/ReadDb.java \
    orion-query-jpa/src/main/java/com/orion/query/jpa/QueryDslHelper.java \
    orion-query-jpa/src/test/java/com/orion/query/jpa/ReadDbJpaTest.java \
    orion-query-jpa/src/test/java/com/orion/query/jpa/Sample.java \
    orion-query-jpa/src/test/resources/META-INF/persistence.xml \
    orion-outbox/orion-outbox-jpa/src/test/java/com/orion/outbox/jpa/entity/OutboxEventEntityCompatTest.java
  git commit -m "refactor(2x-SR-4a): retire jpa shims and contracts"
  ```

## Chunk 3: Full Verification and Factual Acceptance Record

### Task 5: Run independent scans and real persistence regressions

**Files:**

- Test: `orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java`
- Test: `orion-integration-test/src/test/java/com/orion/it/event/ReceivedEventIdempotencyIT.java`
- Test: `orion-integration-test/src/test/java/com/orion/it/outbox/ReceivedEventConsumerIdempotencyMigrationIT.java`
- Test: `orion-jpa/src/test/java/com/orion/jpa/config/OrionJpaAutoConfigTest.java`

- [ ] **Step 1: Prove the four retired FQNs have no active-route references outside the guard.**

  Run each command and require empty output:

  ```bash
  ! rg -n -w -F \
    --glob '**/src/main/java/**' --glob '**/src/test/java/**' \
    --glob '**/src/main/resources/**' --glob '**/src/test/resources/**' \
    --glob 'pom.xml' --glob '!**/JpaShimAndContractRetirementGuardTest.java' \
    'com.orion.jpa.extension.ReadDb' .
  ! rg -n -w -F \
    --glob '**/src/main/java/**' --glob '**/src/test/java/**' \
    --glob '**/src/main/resources/**' --glob '**/src/test/resources/**' \
    --glob 'pom.xml' --glob '!**/JpaShimAndContractRetirementGuardTest.java' \
    'com.orion.jpa.extension.QueryDslHelper' .
  ! rg -n -w -F \
    --glob '**/src/main/java/**' --glob '**/src/test/java/**' \
    --glob '**/src/main/resources/**' --glob '**/src/test/resources/**' \
    --glob 'pom.xml' --glob '!**/JpaShimAndContractRetirementGuardTest.java' \
    'com.orion.query.jpa.ReadDb' .
  ! rg -n -w -F \
    --glob '**/src/main/java/**' --glob '**/src/test/java/**' \
    --glob '**/src/main/resources/**' --glob '**/src/test/resources/**' \
    --glob 'pom.xml' --glob '!**/JpaShimAndContractRetirementGuardTest.java' \
    'com.orion.query.jpa.QueryDslHelper' .
  ```

  Historical Markdown is excluded from this active-route proof; it is checked for factual accuracy in Task 6.

- [ ] **Step 2: Run JPA and real received-event persistence regressions.**

  Run:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-jpa,orion-integration-test -am -Dskip.testcontainers=false \
    -Dtest=OrionJpaAutoConfigTest,ReceivedEventIdempotencyIT,ReceivedEventConsumerIdempotencyMigrationIT,JpaShimAndContractRetirementGuardTest,AdapterModulesBoundaryTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Expected: GREEN with real MySQL-backed received-event consumer-idempotency coverage. This confirms removing a constructor did not change the consumer-aware write path and that retaining `orion-jpa`’s H2 test dependency was correct.

- [ ] **Step 3: Run the full reactor with real Testcontainers.**

  Run:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -Dskip.testcontainers=false clean install
  ```

  Expected: exit code 0. Do not convert this into SR-4b’s test-count baseline or five-run gate; record only this one full, green reactor result.

### Task 6: Write factual acceptance evidence and close document consistency

**Files:**

- Create: `document/project-refactor-plan/acceptance/2x-sr4a-jpa-contract-retirement.md`
- Modify: `document/project-refactor-plan/acceptance/README.md:96-103`
- Modify: `document/project-refactor-plan/acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md:20-30,138-142`

- [ ] **Step 1: Create the SR-4a acceptance record using actual command output.**

  Include: the user-approved expanded ADR premise; the complete eight-file deletion manifest; constructor and two-interface contract changes; removed Maven edges; explicit retention of `ReceivedEventRepository`, `QuerydslWrapper`, query-JPA module, and `orion-jpa` H2; the initial guard RED and post-removal GREEN; focused test results; four active-route scans; and the single full Testcontainers reactor result.

  Add an explicit “not completed here” section: SR-4b still owns final migration-guide closure, test baseline reset, and 5x zero-flaky gate.

- [ ] **Step 2: Make historical residual wording non-contradictory without erasing history.**

  Add an SR-4a row to `acceptance/README.md`. In SR-3b’s implementation summary (the former “real query-JPA types / `getEventType()` retained” sentence) and its known-residual list, replace the forward-looking retain assertions with dated notes that they were true at SR-3b acceptance and were superseded by ADR-0007’s 2026-07-28 SR-4a decision. Keep the SR-3b commits and completed-test evidence unchanged.

- [ ] **Step 3: Run the final factual consistency checks.**

  Run:

  ```bash
  if awk '/^### 3\.4/{emit=1} /^## 7\./{emit=0} emit' \
      document/project-refactor-plan/adr/0007-shim-retirement.md | \
      rg -n '留至 3\.0|真实实现（留）'; then
    echo 'stale ADR-0007 current decision' >&2
    exit 1
  fi

  if awk '/^### 0\.1/{emit=1} /^### 0\.5/{emit=0} emit' \
      document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md | \
      rg -n '留至 3\.0|真实实现（留）'; then
    echo 'stale current 2.x manifest' >&2
    exit 1
  fi

  if awk '/^## SR-4a /{emit=1} /^## SR-4b /{emit=0} emit' \
      document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md | \
      rg -n '留至 3\.0|真实实现（留）'; then
    echo 'stale SR-4a execution scope' >&2
    exit 1
  fi

  if awk '/^### 3\.6/{emit=1} /^### 退役动作清单/{emit=0} emit' \
      document/project-refactor-plan/migration/2.0-ga-upgrade.md | \
      rg -n '留至 3\.0|真实实现（留）'; then
    echo 'stale immediate migration fact' >&2
    exit 1
  fi

  rg -n -C 1 'SR-4a.*(取代|supersed)|被.*SR-4a.*(取代|supersed)' \
    document/project-refactor-plan/acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md

  git diff --check
  git status --short
  ```

  Expected: the four current-decision guards exit 0 with no stale text; the acceptance scan shows **two** dated SR-3b supersession notes (implementation summary and known residual). `git diff --check` is clean, and unrelated user changes remain unstaged.

- [ ] **Step 4: Commit acceptance documentation separately.**

  ```bash
  git add document/project-refactor-plan/acceptance/2x-sr4a-jpa-contract-retirement.md \
    document/project-refactor-plan/acceptance/README.md \
    document/project-refactor-plan/acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md
  git commit -m "docs(2x-SR-4a): record jpa retirement acceptance"
  ```

- [ ] **Step 5: Hand off for review.**

  Report the commits, RED/GREEN evidence, exact full-reactor result, and the still-open SR-4b items. Do not push or open a pull request unless separately requested.

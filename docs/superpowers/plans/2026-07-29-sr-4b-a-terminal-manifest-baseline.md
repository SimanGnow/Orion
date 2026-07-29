# SR-4b-a Terminal Manifest and Baseline Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Retire the final two approved deprecated APIs, lock the exact seven-entry production-source deprecation manifest, reconcile terminal 2.2 documentation, and establish one reproducible full-Reactor Testcontainers baseline.

**Architecture:** A repository-source guard owns the executable deprecation manifest so a new production `@Deprecated` cannot silently bypass ADR review. The two removals are isolated before terminal documentation is reconciled. A single full build then produces the baseline that SR-4b-b must repeat unchanged five times; SR-4b-a deliberately does not claim the 5× result.

**Tech Stack:** Java 21, Maven multi-module reactor, JUnit 5, AssertJ, Surefire XML, Testcontainers, Markdown ADR/acceptance documentation.

---

## File Structure

| File | Responsibility |
| --- | --- |
| `orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java` | Source-level, exact seven-entry `@Deprecated` allow-manifest and absence checks for the two deleted APIs. |
| `orion-projection-core/src/main/java/com/orion/projection/CheckpointedProjectionStore.java` | Delete: obsolete combined async store/checkpoint SPI. |
| `orion-test-support-jpa/src/main/java/com/orion/test/jpa/outbox/OutboxRowFixtures.java` | Delete: `preparedRow(String)` compatibility method. |
| `orion-projection-core/src/main/java/com/orion/projection/{ProjectionStore,ProjectionCheckpointStore,package-info}.java` | Remove stale replacement links that claim the deleted SPI is retained. |
| `orion-projection-jpa/src/main/java/com/orion/projection/jpa/JpaProjectionStore.java` | Remove stale deleted-SPI Javadoc reference. |
| `document/project-refactor-plan/adr/{0006-cqrs-projection-abstraction,0007-shim-retirement}.md` | Record the approved 2.2 deletion and final manifest authority without rewriting historical evidence. |
| `document/project-refactor-plan/{09-execution-plan-2.x-shim-retirement,09-execution-plan,02-architecture}.md` | Split SR-4b-a/b status, navigation, and append terminal architecture supplement. |
| `document/project-refactor-plan/migration/{2.0-ga-upgrade,2.0-ga-config-reference}.md` | Supply the terminal migration table and current guard/config facts. |
| `document/project-architecture-review-2.1.md` | Append dated §2–§6 terminal reconciliation while preserving the 2026-07-17 snapshot. |
| `document/project-refactor-plan/acceptance/{2x-sr4b-a-terminal-manifest-baseline,README}.md` | Record RED→GREEN, one exact baseline, test inventory, and SR-4b-b handoff. |

## Chunk 1: Executable retirement contract and source deletion

### Task 1: Add the failing terminal deprecation-manifest guard

**Files:**
- Create: `orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java`
- Test: `orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java`

- [ ] **Step 1: Write the guard with the final seven entries, not the current nine.**

  Define the allow-manifest by repository-relative source path plus an AST declaration signature. The seven expected entries are the three event-data aliases, the converter interface, the conversion manager class, and the two old `ReceivedEventRepository` default methods. Do **not** regex-scan source: a regex can miss qualified, multiline, or same-line annotations and can misread comments/strings.

  Use the JDK compiler parser only (`javax.tools.ToolProvider`, `com.sun.source.tree.*`, `com.sun.source.util.JavacTask`); parse needs no classpath or type attribution. The scanner must recognize both `@Deprecated` and `@java.lang.Deprecated`, on classes, methods/constructors, variables, and package annotations. Any recognized annotation not in the set below fails the test.

  ```java
  private record DeprecatedDeclaration(String path, String declaration) {
  }

  private static final Comparator<DeprecatedDeclaration> DECLARATION_ORDER =
          Comparator.comparing(DeprecatedDeclaration::path)
                  .thenComparing(DeprecatedDeclaration::declaration);

  private static final List<DeprecatedDeclaration> EXPECTED = List.of(
          new DeprecatedDeclaration(
                  "orion-core/src/main/java/com/orion/core/event/data/DomainEventData.java", "DomainEventData"),
          new DeprecatedDeclaration(
                  "orion-core/src/main/java/com/orion/core/event/data/EventData.java", "EventData"),
          new DeprecatedDeclaration(
                  "orion-core/src/main/java/com/orion/core/event/data/IntegrationEventData.java", "IntegrationEventData"),
          new DeprecatedDeclaration(
                  "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConversionManager.java",
                  "IntegrationEventConversionManager"),
          new DeprecatedDeclaration(
                  "orion-core/src/main/java/com/orion/core/event/integration/IntegrationEventConverter.java",
                  "IntegrationEventConverter"),
          new DeprecatedDeclaration(
                  "orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java",
                  "ReceivedEventRepository#exists(String)"),
          new DeprecatedDeclaration(
                  "orion-core/src/main/java/com/orion/core/event/integration/ReceivedEventRepository.java",
                  "ReceivedEventRepository#save(IntegrationEventData<?>)"));

  private static boolean isJavaLangDeprecated(AnnotationTree annotation) {
      String type = annotation.getAnnotationType().toString();
      return type.equals("Deprecated") || type.equals("java.lang.Deprecated");
  }

  private static String methodSignature(MethodTree method) {
      return method.getName() + "(" + method.getParameters().stream()
              .map(parameter -> parameter.getType().toString())
              .collect(joining(",")) + ")";
  }
  ```

  Implement generic `scanJavaSources(Path root, List<Path> sources)` using one `JavacTask` with `List.of("--release", "21", "-proc:none")`, a `DiagnosticCollector`, and a `TreePathScanner`. Normalize every AST source URI to a `/`-separated path relative to `root`; sort input files, append every visitor occurrence to an `ArrayList`, sort that list with `DECLARATION_ORDER`, and return `List.copyOf(occurrences)`. The output is therefore deterministic while retaining duplicate occurrences; do not collect scanner output in a `Set`. It must work for arbitrary fixture paths and assert that diagnostics contain no `ERROR` entries. Keep repository-specific `assertExpectedManifestSourcesExist(root)` separate; it verifies all seven expected paths before the production scan only.

  Make every member identity owner-qualified: a nested type uses its enclosing class chain (for example `Outer.First`), a method/constructor uses `Owner#methodSignature`, and a variable uses its current class or executable owner plus `#field:name`. In `visitClass`, add that type identity when its `ModifiersTree` has a Java-lang deprecated annotation. In `visitMethod`, use `Owner#` plus `methodSignature`; in `visitVariable`, use its current owner plus `#field:` and `variable.getName()`; in `visitCompilationUnit`, inspect `getPackageAnnotations()` and use `"<package>"`; in `visitModule(ModuleTree, ...)`, use `"<module>"`. Each visitor must call its `super` implementation after recording annotations. This makes a future deprecated field, constructor, local declaration, parameter, package, or module annotation an unexpected manifest entry rather than an unscanned loophole. Compare the production result with `containsExactlyElementsOf(EXPECTED)` so both ordering and duplicate occurrence cardinality are asserted.

  Implement these five tests:

  ```java
  @Test
  void productionDeprecatedAnnotationsExactlyMatchTheSevenEntryManifest() throws Exception {
      Path root = findRepoRoot();
      assertExpectedManifestSourcesExist(root);
      assertThat(scanJavaSources(root, productionJavaSources(root)))
              .containsExactlyElementsOf(EXPECTED);
  }

  @Test
  void parserRecognizesQualifiedMultilineAndSameLineAnnotations(@TempDir Path tempDir) throws Exception {
      Path packageDir = Files.createDirectories(tempDir.resolve("sample"));
      Path source = packageDir.resolve("Forms.java");
      Path packageInfo = packageDir.resolve("package-info.java");
      Path moduleInfo = tempDir.resolve("module-info.java");
      Files.writeString(source, """
              package sample;

              /* @Deprecated in a comment must not count */
              @java.lang.Deprecated class Qualified {}
              @Deprecated(
                  forRemoval = true
              ) class Multiline {}
              @Deprecated @SuppressWarnings("unused") class SameLine {}
              class Forms {
                  @Deprecated int field;
                  @Deprecated Forms() {}
                  @Deprecated void method(@Deprecated String argument) {
                      @Deprecated String local = "@Deprecated";
                  }
              }
              class Literal { String text = "@Deprecated"; }
              """);
      Files.writeString(packageInfo, "@Deprecated package sample;");
      Files.writeString(moduleInfo, "@Deprecated module sample {}");
      List<DeprecatedDeclaration> actual = new ArrayList<>();
      actual.addAll(scanJavaSources(tempDir, List.of(source, packageInfo)));
      actual.addAll(scanJavaSources(tempDir, List.of(moduleInfo)));
      actual.sort(DECLARATION_ORDER);
      assertThat(actual).containsExactly(
              new DeprecatedDeclaration("module-info.java", "<module>"),
              new DeprecatedDeclaration("sample/Forms.java", "Forms#<init>()"),
              new DeprecatedDeclaration("sample/Forms.java", "Forms#field:field"),
              new DeprecatedDeclaration("sample/Forms.java", "Forms#method(String)"),
              new DeprecatedDeclaration("sample/Forms.java", "Forms#method(String)#field:argument"),
              new DeprecatedDeclaration("sample/Forms.java", "Forms#method(String)#field:local"),
              new DeprecatedDeclaration("sample/Forms.java", "Multiline"),
              new DeprecatedDeclaration("sample/Forms.java", "Qualified"),
              new DeprecatedDeclaration("sample/Forms.java", "SameLine"),
              new DeprecatedDeclaration("sample/package-info.java", "<package>"));
  }

  @Test
  void parserRetainsTwoNestedMethodsWithTheSameSimpleSignature(@TempDir Path tempDir) throws Exception {
      Path packageDir = Files.createDirectories(tempDir.resolve("sample"));
      Path source = packageDir.resolve("Collision.java");
      Files.writeString(source, """
              package sample;

              class Outer {
                  static class First {
                      @Deprecated void repeated() {}
                  }
                  static class Second {
                      @Deprecated void repeated() {}
                  }
              }
              """);
      assertThat(scanJavaSources(tempDir, List.of(source))).containsExactly(
              new DeprecatedDeclaration("sample/Collision.java", "Outer.First#repeated()"),
              new DeprecatedDeclaration("sample/Collision.java", "Outer.Second#repeated()"));
  }

  @Test
  void preparedRowCompatibilityMethodIsAbsent() {
      assertThatThrownBy(() -> OutboxRowFixtures.class.getDeclaredMethod("preparedRow", String.class))
              .isInstanceOf(NoSuchMethodException.class);
  }

  @Test
  void checkpointedProjectionStoreSourceFileIsAbsent() {
      assertThat(findRepoRoot().resolve(
              "orion-projection-core/src/main/java/com/orion/projection/CheckpointedProjectionStore.java"))
              .doesNotExist();
  }
  ```

  `productionJavaSources` must use a closed `Files.walk(root)` stream, keep only regular `.java` files whose normalized relative path starts with `orion-` and contains `/src/main/java/`, then return sorted paths. `findRepoRoot` follows the existing SR-4a/SR-4c guard pattern: walk upward from `user.dir` until both `orion-api` and `orion-core` exist.

- [ ] **Step 2: Run the guard before changing production sources.**

  Run:

  ```bash
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=DeprecatedManifestRetirementGuardTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  The initial five-test RED before the occurrence-preserving collection correction has exactly four assertion failures: the AST scan returns the current nine declarations rather than the final seven, the collision fixture observes its second same-signature method dropped, `preparedRow(String)` exists, and `CheckpointedProjectionStore.java` exists. First run the collision fixture alone against that old collection to prove the cardinality failure. Then make the collision fixture GREEN by owner-qualifying declarations and returning the deterministic occurrence-preserving list; with production APIs still unchanged, rerun the command above and expect exactly five tests / three failures / zero errors: the AST scan still returns the current nine declarations rather than the final seven, `preparedRow(String)` exists, and `CheckpointedProjectionStore.java` exists. Both parser-focused tests are GREEN; no compilation failure or unrelated test failure is acceptable.

- [ ] **Step 3: Commit the independent RED guard.**

  ```bash
  git add orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java
  git commit -m "test(2x-SR-4b): add terminal deprecated manifest guard"
  ```

### Task 2: Delete the two approved APIs and make the guard green

**Files:**
- Delete: `orion-projection-core/src/main/java/com/orion/projection/CheckpointedProjectionStore.java`
- Modify: `orion-test-support-jpa/src/main/java/com/orion/test/jpa/outbox/OutboxRowFixtures.java`
- Modify: `orion-projection-core/src/main/java/com/orion/projection/ProjectionStore.java`
- Modify: `orion-projection-core/src/main/java/com/orion/projection/ProjectionCheckpointStore.java`
- Modify: `orion-projection-core/src/main/java/com/orion/projection/package-info.java`
- Modify: `orion-projection-jpa/src/main/java/com/orion/projection/jpa/JpaProjectionStore.java`
- Modify: `document/project-refactor-plan/adr/0006-cqrs-projection-abstraction.md`
- Test: `DeprecatedManifestRetirementGuardTest`, `OutboxRowFixturesTest`, `ProjectionFidelityIT`

- [ ] **Step 1: Remove `preparedRow(String)` without adding an alias.**

  Delete the complete Javadoc, `@Deprecated(forRemoval = true)`, and forwarding method. Leave `processingRow(String)` unchanged as the only fixture entry point.

- [ ] **Step 2: Delete `CheckpointedProjectionStore.java` and repair only stale narrative links.**

  Remove the interface file. In the four listed Javadoc files, describe the live C3a model directly—`Projection#on(...)` owns read-model writes and `ProjectionCheckpointStore#checkpoint(...)` owns position persistence—without retaining a link or compatibility alias to the deleted type. Do not alter JPA/Mongo transaction behavior, auto-configuration conditions, schemas, or runtime classes.

- [ ] **Step 3: Append the ADR-0006 deletion addendum before declaring GREEN.**

  Add a dated 2.2 addendum that records the user-confirmed absence of external implementations/references, the removal of `CheckpointedProjectionStore`, and the `Projection#on(...)` + `ProjectionCheckpointStore#checkpoint(...)` replacement model. State explicitly that the earlier C1 “compatibility retention” is superseded by this approved 2.2 decision, while the C3a/C3b JPA/Mongo transaction semantics remain unchanged. This document change and the source deletion must land in the same commit so no committed state promises retention of a nonexistent API.

- [ ] **Step 4: Re-run the exact guard command.**

  Run the Task 1 command unchanged.

  Expected: GREEN, five tests / zero failures / zero errors. The AST scan reports exactly the seven approved declarations.

- [ ] **Step 5: Run focused non-flaky regressions.**

  Run:

  ```bash
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-test-support-jpa,orion-projection-core,orion-projection-jpa,orion-integration-test -am \
    -Dskip.testcontainers=false \
    -Dtest=OutboxRowFixturesTest,DeprecatedManifestRetirementGuardTest,ProjectionFidelityIT,AdapterModulesBoundaryTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Expected: exit 0; the fixture regression, all five retirement guard checks, projection Fidelity, and adapter boundary checks pass. Capture individual Surefire counts for later acceptance evidence.

- [ ] **Step 6: Commit the source retirement and contemporaneous ADR decision.**

  ```bash
  git add -u -- orion-projection-core/src/main/java/com/orion/projection/CheckpointedProjectionStore.java \
    orion-test-support-jpa/src/main/java/com/orion/test/jpa/outbox/OutboxRowFixtures.java
  git add -- orion-projection-core/src/main/java/com/orion/projection/ProjectionStore.java \
    orion-projection-core/src/main/java/com/orion/projection/ProjectionCheckpointStore.java \
    orion-projection-core/src/main/java/com/orion/projection/package-info.java \
    orion-projection-jpa/src/main/java/com/orion/projection/jpa/JpaProjectionStore.java \
    document/project-refactor-plan/adr/0006-cqrs-projection-abstraction.md
  git commit -m "refactor(2x-SR-4b): retire terminal deprecated APIs"
  ```

## Chunk 2: Terminal decision and documentation reconciliation

### Task 3: Record the revised ADR and split SR-4b status

**Files:**
- Modify: `document/project-refactor-plan/adr/0007-shim-retirement.md`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md`
- Modify: `document/project-refactor-plan/09-execution-plan.md`

- [ ] **Step 1: Update ADR-0007’s final deprecation authority.**

  Add `CheckpointedProjectionStore` as an SR-4b-a deletion decision, mark `OutboxRowFixtures.preparedRow(String)` complete, and replace the stale `61` historical scan as the terminal acceptance criterion with the exact seven-entry manifest from the approved design. Keep the `ReceivedEventRepository` two-method permanent-redline exception intact.

- [ ] **Step 2: Split the execution plan into SR-4b-a and SR-4b-b.**

  In `09-execution-plan-2.x-shim-retirement.md`, make SR-4b-a own source deletion, docs, and one baseline; make SR-4b-b depend on the frozen SR-4b-a commit and own only the repeated 5× gate. Update the Mermaid edge accordingly. In `09-execution-plan.md`, change the navigation chain from `SR-4a/4b` to `SR-4a → SR-4c → SR-4b-a → SR-4b-b`.

- [ ] **Step 3: Validate scoped Markdown changes and commit.**

  Open `09-execution-plan-2.x-shim-retirement.md` in the repository Markdown preview and verify that the modified SR dependency Mermaid block renders with the new `SR-4b-a → SR-4b-b` edge and no parse error.

  Run:

  ```bash
  git diff --check -- document/project-refactor-plan/adr/0007-shim-retirement.md \
    document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md \
    document/project-refactor-plan/09-execution-plan.md
  ```

  Expected: no output.

  ```bash
  git add document/project-refactor-plan/adr/0007-shim-retirement.md \
    document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md \
    document/project-refactor-plan/09-execution-plan.md
  git commit -m "docs(2x-SR-4b): record terminal retirement decisions"
  ```

### Task 4: Add the business-facing terminal migration and configuration facts

**Files:**
- Modify: `document/project-refactor-plan/migration/2.0-ga-upgrade.md`
- Modify: `document/project-refactor-plan/migration/2.0-ga-config-reference.md`

- [ ] **Step 1: Append a dated `2.2 / 2.x 退役已完成` chapter to the upgrade guide.**

  Include a final old-FQN/artifact-to-current-FQN-or-deleted table covering SR-2, SR-3a, SR-3b, SR-4a, SR-4c, and the two SR-4b-a removals. For deleted `orion-query-jpa`, `QuerydslWrapper`, shell artifacts, and `CheckpointedProjectionStore`, write “无替代，删除” or the explicit split migration rather than inventing a shim. Include these business actions in order:

  1. replace old imports/artifacts using the table;
  2. remove old event/bus injection types—explain that SR-3a makes the old injection types compile-time failures;
  3. replace `getEventType()` with `getEventKind()`;
  4. migrate projection implementations from combined `storeAndCheckpoint` to write-in-`Projection#on` plus `checkpoint()`;
  5. retain the seven explicitly listed deprecations unless their owning ADR changes.

  Do not rewrite the pre-existing 2.0-GA chapters as if they were authored after retirement.

- [ ] **Step 2: Rebuild the configuration reference’s current guard inventory from source.**

  Enumerate the current long-lived ArchUnit/retirement guards under `orion-integration-test/src/test/java/com/orion/it/arch`, including `ShellModuleRetirementGuardTest`, SR-3a/SR-3b/SR-4a/SR-4c guards, and the new deprecation-manifest guard. Count only `*Test.java` as test classes: after Task 1 there must be **17**; list non-test helper `ArchitectureRules.java` separately rather than inflating the table. Remove the deleted `ShellModulesBoundaryTest` and renamed `InfrastructureSplitBoundaryTest` from current rows.

  Rebuild the Maven Enforcer side from module POMs too: the current reactor has **15 enabled module configurations**—14 modules with a direct `maven-enforcer-plugin` declaration plus `orion-api`, which activates the inherited root execution through `enforcer.skip.banned-deps=false`. Exclude the root aggregator POM itself from this inventory. List the 15 module paths in the source evidence and update the configuration reference’s module count to that actual number; do not retain the obsolete “12 modules” claim.

- [ ] **Step 3: Check facts against source and commit.**

  Run:

  ```bash
  find orion-integration-test/src/test/java/com/orion/it/arch -maxdepth 1 -type f -name '*Test.java' | sort
  find orion-integration-test/src/test/java/com/orion/it/arch -maxdepth 1 -type f ! -name '*Test.java' | sort
  { rg -l '<artifactId>maven-enforcer-plugin</artifactId>' --glob 'pom.xml' | rg -v '^pom.xml$'; \
    rg -l '<enforcer.skip.banned-deps>false</enforcer.skip.banned-deps>' orion-api/pom.xml; } | sort
  rg -n 'ShellModulesBoundaryTest|InfrastructureSplitBoundaryTest|orion-query-jpa|CheckpointedProjectionStore' \
    document/project-refactor-plan/migration/2.0-ga-config-reference.md || true
  git diff --check -- document/project-refactor-plan/migration/2.0-ga-upgrade.md \
    document/project-refactor-plan/migration/2.0-ga-config-reference.md
  ```

  Expected: exactly 17 `*Test.java` files, one separately labelled helper, and 15 enabled **module** Enforcer POMs (root excluded, `orion-api` included); source inventories match the table. Any retained old-name hit is clearly historical rather than a current guard assertion; whitespace check is silent.

  ```bash
  git add document/project-refactor-plan/migration/2.0-ga-upgrade.md \
    document/project-refactor-plan/migration/2.0-ga-config-reference.md
  git commit -m "docs(2x-SR-4b): reconcile terminal migration guidance"
  ```

### Task 5: Append the current architecture reconciliation without falsifying snapshots

**Files:**
- Modify: `document/project-architecture-review-2.1.md`
- Modify: `document/project-refactor-plan/02-architecture.md`

- [ ] **Step 1: Append a dated terminal reconciliation to each cited review section.**

  In `project-architecture-review-2.1.md`, leave the 2026-07-17 table/graph untouched and append terminal material to §2 through §6. The new state must remove the retired shell/query-JPA nodes, include `orion-projection-core` and `orion-projection-jpa`, show projection-JPA’s direct `spring-boot-starter-data-jpa` ownership, and name the actual guard classes. Resolve D3 as “`orion-jpa` remains the persistence artifact; query-JPA no longer participates,” without inventing an `orion-persistence-jpa` module.

- [ ] **Step 2: Add the `02-architecture.md` 2.2 terminal supplement.**

  Keep its explicitly historical 2.0 GA target tree and add a separate supplement that marks which planned entries are now retired, which 2.1 projection entries are delivered, and which dependency edges changed. The supplement must link to ADR-0006/0007 and the terminal review, rather than attempting to silently edit the original target graph.

- [ ] **Step 3: Validate Mermaid and factual names, then commit.**

  Open the two changed Markdown files in the repository Markdown preview and render every newly added `mermaid` block. Treat a Mermaid parse error, an unrendered node, or an edge not represented in the adjacent terminal table as a failure; correct the graph before committing. This is a deliberate preview check because the repository does not declare a Mermaid CLI dependency.

  Run:

  ```bash
  rg -n 'orion-query-jpa|orion-infrastructure|orion-redis|ShellModulesBoundaryTest|InfrastructureSplitBoundaryTest' \
    document/project-architecture-review-2.1.md document/project-refactor-plan/02-architecture.md || true
  git diff --check -- document/project-architecture-review-2.1.md document/project-refactor-plan/02-architecture.md
  ```

  Expected: every new diagram renders in preview; old names appear only inside clearly marked historical snapshots; current terminal tables/graphs do not contain them. No whitespace errors.

  ```bash
  git add document/project-architecture-review-2.1.md document/project-refactor-plan/02-architecture.md
  git commit -m "docs(2x-SR-4b): append terminal architecture reconciliation"
  ```

## Chunk 3: Baseline evidence and SR-4b-b handoff

### Task 6: Establish and record the one-run full-Reactor baseline

**Files:**
- Create: `document/project-refactor-plan/acceptance/2x-sr4b-a-terminal-manifest-baseline.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`

- [ ] **Step 1: Freeze the candidate before measurement.**

  Create a repository-external evidence directory and record the pre-existing user-owned porcelain status before touching the build. Do not create an acceptance draft yet: the measured candidate must contain no uncommitted SR-4b-a change. Do not run global `git diff --check`, because known user-owned documentation changes may contain unrelated whitespace violations.

  ```bash
  sr4b_baseline_dir="$(mktemp -d /private/tmp/orion-sr4b-a-baseline.XXXXXX)"
  printf '%s\n' "$sr4b_baseline_dir" > /private/tmp/orion-sr4b-a-baseline-path.txt
  git status --porcelain=v1 > "$sr4b_baseline_dir/status-before.txt"
  git diff --quiet -- \
    orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java \
    orion-projection-core orion-projection-jpa orion-test-support-jpa \
    document/project-refactor-plan document/project-architecture-review-2.1.md
  git diff --cached --quiet -- \
    orion-integration-test/src/test/java/com/orion/it/arch/DeprecatedManifestRetirementGuardTest.java \
    orion-projection-core orion-projection-jpa orion-test-support-jpa \
    document/project-refactor-plan document/project-architecture-review-2.1.md
  git rev-parse HEAD > "$sr4b_baseline_dir/source-sha.txt"
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    java -version > "$sr4b_baseline_dir/java-version.txt" 2>&1
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -version > "$sr4b_baseline_dir/maven-version.txt" 2>&1
  docker info --format '{{.ServerVersion}}' > "$sr4b_baseline_dir/docker-version.txt"
  ```

  Expected: the two scoped `git diff --quiet` commands exit 0; `status-before.txt` contains only pre-existing user-owned paths, `source-sha.txt` is the source candidate, and Java/Maven/Docker are usable with the exact JDK that will run Maven. Never stage, reset, clean, or edit the recorded user-owned paths.

- [ ] **Step 2: Run the exact real-container baseline command once.**

  Rehydrate the temporary evidence directory in this independent shell. The Maven invocation below (JDK, local repository, Testcontainers property, goals, and no `-q`) is the frozen SR-4b-b command. The final redirection is evidence capture only and may use a different per-run path during SR-4b-b; it does not alter Maven arguments or exit status.

  ```bash
  sr4b_baseline_dir="$(cat /private/tmp/orion-sr4b-a-baseline-path.txt)"
  test -d "$sr4b_baseline_dir"
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -Dskip.testcontainers=false clean install \
    > "$sr4b_baseline_dir/reactor.log" 2>&1
  ```

  Expected: exit 0 and a complete Maven log at `$sr4b_baseline_dir/reactor.log`. This is one baseline run only—not a 5× stability claim.

- [ ] **Step 3: Derive the exact per-module and reactor totals from this run.**

  Rehydrate the same evidence directory before creating or reading any temporary artifact:

  ```bash
  sr4b_baseline_dir="$(cat /private/tmp/orion-sr4b-a-baseline-path.txt)"
  test -s "$sr4b_baseline_dir/source-sha.txt"
  ```

  Rehydrate sr4b_baseline_dir from /private/tmp/orion-sr4b-a-baseline-path.txt immediately before invoking apply_patch, and pass that resulting absolute path to create $sr4b_baseline_dir/SurefireTotals.java. The one-off parser recursively follows only direct <modules> children from the root POM and therefore excludes stale/non-reactor target/ directories. It prints every declared child module (including zero-test aggregators) in deterministic relative-path order plus one TOTAL row.

  ```java
  import org.w3c.dom.Document;
  import org.w3c.dom.Element;
  import org.w3c.dom.Node;
  import org.w3c.dom.NodeList;

  import javax.xml.XMLConstants;
  import javax.xml.parsers.DocumentBuilderFactory;
  import java.nio.file.Files;
  import java.nio.file.Path;
  import java.util.Map;
  import java.util.TreeMap;
  import java.util.stream.Stream;

  public final class SurefireTotals {
      private record Counts(long tests, long failures, long errors, long skipped) {
          private Counts plus(Counts other) {
              return new Counts(tests + other.tests, failures + other.failures,
                      errors + other.errors, skipped + other.skipped);
          }
      }

      public static void main(String[] args) throws Exception {
          Path root = Path.of(args[0]).toRealPath();
          Map<String, Path> modules = new TreeMap<>();
          collectModules(root.resolve("pom.xml"), root, modules);
          Counts total = new Counts(0, 0, 0, 0);
          for (Map.Entry<String, Path> module : modules.entrySet()) {
              Counts counts = readReports(module.getValue().resolve("target/surefire-reports"));
              total = total.plus(counts);
              System.out.printf("%s\\t%d\\t%d\\t%d\\t%d%n", module.getKey(),
                      counts.tests(), counts.failures(), counts.errors(), counts.skipped());
          }
          System.out.printf("TOTAL\\t%d\\t%d\\t%d\\t%d%n", total.tests(), total.failures(),
                  total.errors(), total.skipped());
      }

      private static void collectModules(Path pom, Path root, Map<String, Path> modules) throws Exception {
          Element project = parse(pom).getDocumentElement();
          NodeList moduleLists = project.getElementsByTagName("modules");
          for (int i = 0; i < moduleLists.getLength(); i++) {
              Node moduleList = moduleLists.item(i);
              if (moduleList.getParentNode() != project) continue;
              NodeList entries = ((Element) moduleList).getElementsByTagName("module");
              for (int j = 0; j < entries.getLength(); j++) {
                  Path childPom = pom.getParent().resolve(entries.item(j).getTextContent().trim()).resolve("pom.xml");
                  if (!Files.isRegularFile(childPom)) continue;
                  Path moduleDir = childPom.getParent().toRealPath();
                  String relative = root.relativize(moduleDir).toString().replace('\\', '/');
                  modules.put(relative, moduleDir);
                  collectModules(childPom, root, modules);
              }
          }
      }

      private static Counts readReports(Path reports) throws Exception {
          if (!Files.isDirectory(reports)) return new Counts(0, 0, 0, 0);
          Counts total = new Counts(0, 0, 0, 0);
          try (Stream<Path> files = Files.list(reports)) {
              for (Path file : files.filter(path -> {
                  String name = path.getFileName().toString();
                  return name.startsWith("TEST-") && name.endsWith(".xml");
              }).sorted().toList()) {
                  Element suite = parse(file).getDocumentElement();
                  total = total.plus(new Counts(attribute(suite, "tests"), attribute(suite, "failures"),
                          attribute(suite, "errors"), attribute(suite, "skipped")));
              }
          }
          return total;
      }

      private static Document parse(Path file) throws Exception {
          DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
          factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
          factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
          factory.setExpandEntityReferences(false);
          return factory.newDocumentBuilder().parse(file.toFile());
      }

      private static long attribute(Element element, String name) {
          String value = element.getAttribute(name);
          return value.isBlank() ? 0L : Long.parseLong(value);
      }
  }
  ```

  Compile and run it with the same JDK as the build:

  ```bash
  sr4b_baseline_dir="$(cat /private/tmp/orion-sr4b-a-baseline-path.txt)"
  sr4b_reactor_root="$(git rev-parse --show-toplevel)"
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    javac -d "$sr4b_baseline_dir/classes" "$sr4b_baseline_dir/SurefireTotals.java"
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    java -cp "$sr4b_baseline_dir/classes" SurefireTotals "$sr4b_reactor_root" \
    > "$sr4b_baseline_dir/surefire-totals.tsv"
  rg -n 'Tests run:|BUILD SUCCESS' "$sr4b_baseline_dir/reactor.log" \
    > "$sr4b_baseline_dir/maven-test-summary.txt" || true
  ```

  Verify that `surefire-totals.tsv` has one `TOTAL` row, all failures/errors/skipped columns are zero, and that its test total agrees with the sum of Maven’s `Tests run:` lines after excluding non-Surefire informational output. Record the TSV and log paths in the acceptance evidence.

  Build the compatibility-test ledger from exact accepted ranges, then inspect every non-additive test diff with `-U0` so a method deletion is not mistaken for a whole-file deletion:

  ```bash
  sr4b_baseline_dir="$(cat /private/tmp/orion-sr4b-a-baseline-path.txt)"
  git diff --name-status 76379da..57b4568 -- ':(glob)**/src/test/**' > "$sr4b_baseline_dir/sr2-tests.txt"
  git diff --name-status 57b4568..f963d80 -- ':(glob)**/src/test/**' > "$sr4b_baseline_dir/sr3a-tests.txt"
  git diff --name-status f963d80..af63cd4 -- ':(glob)**/src/test/**' > "$sr4b_baseline_dir/sr3b-tests.txt"
  git diff --name-status af63cd4..b116f3d -- ':(glob)**/src/test/**' > "$sr4b_baseline_dir/sr4a-tests.txt"
  git diff --name-status b116f3d..00f0dca -- ':(glob)**/src/test/**' > "$sr4b_baseline_dir/sr4c-tests.txt"
  git diff --name-status 00f0dca.."$(cat "$sr4b_baseline_dir/source-sha.txt")" -- ':(glob)**/src/test/**' \
    > "$sr4b_baseline_dir/sr4b-a-tests.txt"
  ```

  For every `D` or modified compatibility-test line in those files, run the corresponding `git diff -U0 <range> -- <path>` and reconcile it to the named SR acceptance record. Separate removed compatibility tests/methods from added retirement guards; no test delta may be inferred only from the aggregate number.

- [ ] **Step 4: Write the SR-4b-a acceptance record and index entry.**

  The acceptance document must contain: approved design and commit, deleted two-API manifest, RED command/result, GREEN command/result, exact JDK/Maven/local-repository command, tested source SHA, environment/Docker evidence paths, per-module and total XML counts, test deletion/addition ledger, documentation reconciliation evidence, and an explicit “SR-4b-b remains pending 5×” section. Include the exact SR-4b-b preconditions now: checkout/run the measured source SHA, use the same command and environment, record five rows of SHA/total/failures/errors/skipped/duration/result, and invalidate the candidate after any source/POM/test change.

  Add a README table row for completed SR-4b-a and a pending SR-4b-b row. Leave cross-task README items 0 / 0a open but point them at the exact remaining SR-4b-b closure action. Do not change existing SR-2~SR-4c historical acceptance bodies.

- [ ] **Step 5: Validate the record and commit the baseline evidence.**

  Run:

  ```bash
  git diff --check -- document/project-refactor-plan/acceptance/2x-sr4b-a-terminal-manifest-baseline.md \
    document/project-refactor-plan/acceptance/README.md
  git diff -- document/project-refactor-plan/acceptance/2x-sr4b-a-terminal-manifest-baseline.md \
    document/project-refactor-plan/acceptance/README.md
  ```

  Expected: no whitespace errors; every numeric claim is traceable to the Task 6 build reports.

  ```bash
  git add document/project-refactor-plan/acceptance/2x-sr4b-a-terminal-manifest-baseline.md \
    document/project-refactor-plan/acceptance/README.md
  git commit -m "docs(2x-SR-4b): record terminal manifest baseline"
  ```

# SR-4c Query-JPA Module Retirement Implementation Plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (if subagents available) or superpowers:executing-plans to implement this plan. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Remove the unused `QuerydslWrapper` and the entire `orion-query-jpa` artifact while preserving `orion-projection-jpa` through an explicit JPA dependency and without changing persistence semantics.

**Architecture:** Treat this as a standalone SR-4c follow-up to the accepted SR-4a decision. A new filesystem/POM guard records the pre-removal state as RED, then verifies the artifact, coordinates, and active FQNs are absent after deletion; projection-JPA explicitly owns `spring-boot-starter-data-jpa` instead of inheriting it through query-JPA. Current ADR/migration facts move to SR-4c, while historical acceptance evidence receives dated supersession notes rather than being rewritten.

**Tech Stack:** Java 21, JUnit Jupiter, AssertJ, ArchUnit, Maven reactor, Spring Boot Data JPA, Testcontainers.

---

## File structure and boundaries

| File | Action | Responsibility |
| --- | --- | --- |
| `orion-integration-test/src/test/java/com/orion/it/arch/QueryJpaModuleRetirementGuardTest.java` | Create | Long-lived proof that the module directory, POM coordinates, active FQNs, and QueryDSL dependency-management entries remain absent; also proves projection-JPA owns its direct JPA starter. |
| `orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java` | Modify | Keep SR-4a’s Outbox/ReceivedEvent retirement proof, but stop asserting that the later-retired module exists. |
| `pom.xml`, `orion-bom/pom.xml` | Modify | Remove the reactor module, managed artifact, and QueryDSL-only version/dependency management. |
| `orion-query-jpa/{pom.xml,src/main/java/com/orion/query/jpa/QuerydslWrapper.java,src/test/java/com/orion/query/jpa/QuerydslWrapperTest.java}` | Delete | Retire the entire unused artifact. |
| `orion-spring-boot-starter-jpa/pom.xml` | Modify | Remove the accidental starter exposure of query-JPA. |
| `orion-projection-jpa/pom.xml` | Modify | Replace the query-JPA transitive route with direct `spring-boot-starter-data-jpa` ownership and Enforcer allow-list coverage. |
| `orion-integration-test/pom.xml` | Modify | Remove the test-only query-JPA artifact used solely by the deleted ArchUnit rule. |
| `orion-integration-test/src/test/java/com/orion/it/arch/{ArchitectureRules,AdapterModulesBoundaryTest,ModuleBoundaryTest}.java` | Modify | Remove query-JPA-only rule/test and update projection-JPA language; retain preventative API/core QueryDSL bans. |
| `document/project-refactor-plan/{adr/0007-shim-retirement.md,09-execution-plan-2.x-shim-retirement.md,migration/2.0-ga-upgrade.md}` | Modify | Record the SR-4c current decision before code deletion. |
| `document/project-refactor-plan/acceptance/{2x-sr4c-query-jpa-module-retirement.md,README.md,p1-5-extract-query-jpa.md,2x-sr3b-lock-application-outbox-shim-retirement.md,2x-sr4a-jpa-contract-retirement.md}` | Create/Modify | Record actual evidence and append dated historical supersession notes. |

## TDD seam

The approved TDD seam is the artifact boundary, not a substitute implementation of QueryDSL: filesystem manifest, active Java/resource/POM routes, Maven coordinate management, and projection-JPA’s explicit dependency shape. The new guard must fail while the current module and its POM edges still exist, then pass against the same manifest after removal. Projection store/auto-configuration and starter tests cover the retained JPA behavior; a real-container reactor closes the persistence risk.

## Chunk 1: Decision boundary and RED evidence

### Task 1: Add the SR-4c retirement guard before deleting anything

**Files:**
- Create: `orion-integration-test/src/test/java/com/orion/it/arch/QueryJpaModuleRetirementGuardTest.java`

- [ ] **Step 1: Create the filesystem/POM guard with no compile-time dependency on query-JPA.**

  Use a class in `com.orion.it.arch` with these fixed paths and checks. The FQN scan must exclude only this guard and SR-4a’s existing guard, because those two retirement guards intentionally contain historical string constants; it must never scan `docs/`. Do **not** treat `com.querydsl..` in API/core preventive ArchUnit bans as an active module use.

  ```java
  @DisplayName("SR-4c guard: query-JPA module is retired")
  class QueryJpaModuleRetirementGuardTest {
      private static final String SELF =
              "orion-integration-test/src/test/java/com/orion/it/arch/QueryJpaModuleRetirementGuardTest.java";
      private static final String SR4A_GUARD =
              "orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java";
      private static final Pattern DIRECT_JPA_STARTER_DEPENDENCY = Pattern.compile(
              "(?s)<dependency>\\s*<groupId>org\\.springframework\\.boot</groupId>"
                      + "\\s*<artifactId>spring-boot-starter-data-jpa</artifactId>\\s*</dependency>"
      );
      private static final List<String> RETIRED_FILES = List.of(
              "orion-query-jpa/pom.xml",
              "orion-query-jpa/src/main/java/com/orion/query/jpa/QuerydslWrapper.java",
              "orion-query-jpa/src/test/java/com/orion/query/jpa/QuerydslWrapperTest.java"
      );
      private static final List<String> POMS = List.of(
              "pom.xml",
              "orion-bom/pom.xml",
              "orion-spring-boot-starter-jpa/pom.xml",
              "orion-projection-jpa/pom.xml",
              "orion-integration-test/pom.xml"
      );

      @Test
      void moduleDirectoryAndTrackedFilesAreGone() {
          Path root = findRepoRoot();
          assertThat(Files.exists(root.resolve("orion-query-jpa"))).isFalse();
          assertThat(RETIRED_FILES.stream().filter(path -> Files.exists(root.resolve(path))).toList())
                  .isEmpty();
      }

      @Test
      void activePomsContainNoQueryJpaArtifactOrQuerydslManagement() throws IOException {
          Path root = findRepoRoot();
          List<String> violations = new ArrayList<>();
          for (String pom : POMS) {
              String content = Files.readString(root.resolve(pom));
              if (content.contains("orion-query-jpa")
                      || content.contains("com.querydsl")
                      || content.contains("querydsl.version")) {
                  violations.add(pom);
              }
          }
          assertThat(violations).isEmpty();
      }

      @Test
      void activeSourcesResourcesAndPomsContainNoQueryJpaFqn() throws IOException {
          assertThat(findActiveFqnReferences(findRepoRoot())).isEmpty();
      }

      @Test
      void projectionJpaDirectlyOwnsItsJpaStarter() throws IOException {
          String pom = Files.readString(findRepoRoot().resolve("orion-projection-jpa/pom.xml"));
          assertThat(DIRECT_JPA_STARTER_DEPENDENCY.matcher(pom).find()).isTrue();
          assertThat(pom).contains("<include>org.springframework.boot:spring-boot-starter-data-jpa</include>");
      }
  }
  ```

  Implement `findActiveFqnReferences` using `Files.walkFileTree`: audit only Java under `src/main/java` or `src/test/java`, resources under `src/**/resources`, and POM files; skip `target`, `.git`, `.idea`, `graphify-out`, `node_modules`, `docs`, `document`, `SELF`, and `SR4A_GUARD`; strip Java comments before matching exact `com.orion.query.jpa` FQN boundaries. Keep `findRepoRoot()` equivalent to the SR-4a guard.

- [ ] **Step 2: Run the new guard and record the intended RED.**

  Run:

  ```bash
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=QueryJpaModuleRetirementGuardTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Expected: FAIL only because the module directory/files, module/POM coordinates, active query-JPA source route, and missing direct projection-JPA starter still exist. It must not fail due to test compilation, Docker, or a broad documentation match.

- [ ] **Step 3: Commit only the RED guard.**

  ```bash
  git add orion-integration-test/src/test/java/com/orion/it/arch/QueryJpaModuleRetirementGuardTest.java
  git commit -m "test(2x-SR-4c): add query-jpa retirement guard"
  ```

### Task 2: Record the approved SR-4c decision before source removal

**Files:**
- Modify: `document/project-refactor-plan/adr/0007-shim-retirement.md`
- Modify: `document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md`
- Modify: `document/project-refactor-plan/migration/2.0-ga-upgrade.md`

- [ ] **Step 1: Amend ADR-0007’s current manifest, consequences, and risk text.**

  Replace every current-decision statement that `QuerydslWrapper` or the `orion-query-jpa` module is retained with the user-approved SR-4c deletion. Keep `ReceivedEventRepository` and its two one-argument default methods as permanent redlines. Record that no internal or external consumers exist, that `orion-projection-jpa` moves to direct `spring-boot-starter-data-jpa`, and that artifact/FQN removal is intentional 2.2 binary/source breakage.

- [ ] **Step 2: Add SR-4c to the 2.x execution plan without claiming it is already complete.**

  Append a dated r20 supersession note. Change the status line to show SR-4a accepted and SR-4c next; add a dedicated SR-4c section between SR-4a and SR-4b with scope, impact files, acceptance criteria, dependencies, and references. Update §0.2/§0.3 and the Mermaid chain to `SR-3b → SR-4a → SR-4c → SR-4b`; make SR-4b depend on SR-4c. Preserve r19 and SR-4a’s historical scope as dated history.

- [ ] **Step 3: Correct only current migration facts.**

  In the starter table, remove `orion-query-jpa` from starter-JPA composition. In §3.7, state that SR-4a already removed the old APIs and SR-4c will remove `QuerydslWrapper` plus the module/artifact; explain that users must remove the coordinate/FQN rather than migrate to a new query abstraction. Do not append SR-4b’s final migration chapter or claim a new test baseline/5x result.

- [ ] **Step 4: Run the current-decision consistency checks.**

  Run:

  ```bash
  if awk '/^### 3\.4/{emit=1} /^## 7\./{emit=0} emit' \
      document/project-refactor-plan/adr/0007-shim-retirement.md | \
      rg -n 'QuerydslWrapper.*(保留|retain)|orion-query-jpa.*(保留|retain)'; then
    exit 1
  fi

  if awk '/^## SR-4c /{emit=1} /^## SR-4b /{emit=0} emit' \
      document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md | \
      rg -n 'QuerydslWrapper.*(保留|retain)|orion-query-jpa.*(保留|retain)'; then
    exit 1
  fi

  if awk '/^### 3\.7/{emit=1} /^### 退役动作清单/{emit=0} emit' \
      document/project-refactor-plan/migration/2.0-ga-upgrade.md | \
      rg -n 'QuerydslWrapper.*(保留|retain)|orion-query-jpa.*(保留|retain)'; then
    exit 1
  fi
  ```

  Expected: all three checks exit 0; r19/SR-4a historical wording may remain outside the current-decision scopes.

- [ ] **Step 5: Commit the decision documentation.**

  ```bash
  git add document/project-refactor-plan/adr/0007-shim-retirement.md \
    document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md \
    document/project-refactor-plan/migration/2.0-ga-upgrade.md
  git commit -m "docs(2x-SR-4c): approve query-jpa module retirement"
  ```

## Chunk 2: Atomic removal, regression proof, and acceptance

### Task 3: Remove the module and all Maven graph edges atomically

**Files:**
- Modify: `pom.xml`
- Modify: `orion-bom/pom.xml`
- Modify: `orion-spring-boot-starter-jpa/pom.xml`
- Modify: `orion-projection-jpa/pom.xml`
- Modify: `orion-integration-test/pom.xml`
- Delete: `orion-query-jpa/pom.xml`
- Delete: `orion-query-jpa/src/main/java/com/orion/query/jpa/QuerydslWrapper.java`
- Delete: `orion-query-jpa/src/test/java/com/orion/query/jpa/QuerydslWrapperTest.java`

- [ ] **Step 1: Delete the three-file module manifest.**

  Remove exactly the three files listed above. Then remove the now-empty directories with explicit `rmdir` targets, deepest first:

  ```bash
  rmdir orion-query-jpa/src/main/java/com/orion/query/jpa
  rmdir orion-query-jpa/src/main/java/com/orion/query
  rmdir orion-query-jpa/src/main/java/com/orion
  rmdir orion-query-jpa/src/main/java/com
  rmdir orion-query-jpa/src/main/java
  rmdir orion-query-jpa/src/main
  rmdir orion-query-jpa/src/test/java/com/orion/query/jpa
  rmdir orion-query-jpa/src/test/java/com/orion/query
  rmdir orion-query-jpa/src/test/java/com/orion
  rmdir orion-query-jpa/src/test/java/com
  rmdir orion-query-jpa/src/test/java
  rmdir orion-query-jpa/src/test
  rmdir orion-query-jpa/src
  rmdir orion-query-jpa
  ```

  Do not add a replacement `QuerydslWrapper`, compatibility jar, or new query abstraction.

- [ ] **Step 2: Remove reactor/BOM ownership.**

  Remove `<module>orion-query-jpa</module>` from root `pom.xml`. In `orion-bom/pom.xml`, remove only the `querydsl.version` property, both QueryDSL dependency-management entries, and the `com.orion:orion-query-jpa` managed artifact. Retain unrelated JPA, H2, Flyway, and Spring Boot dependency management.

- [ ] **Step 3: Remove consumer POM edges and promote the projection dependency.**

  - Delete the query-JPA dependency and Enforcer include from starter-JPA; leave its JPA/outbox/Flyway dependencies unchanged.
  - Delete the test-scope query-JPA dependency from integration-test.
  - In projection-JPA, replace the entire `com.orion:orion-query-jpa` dependency block with:

    ```xml
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-data-jpa</artifactId>
    </dependency>
    ```

    Replace its matching Enforcer include with:

    ```xml
    <include>org.springframework.boot:spring-boot-starter-data-jpa</include>
    ```

    Update the nearby comments to say the module directly owns the JPA/Spring Boot API required by `JpaProjectionStore` / `OrionProjectionJpaAutoConfig`; do not claim it uses QueryDSL.

- [ ] **Step 4: Prove the exact source manifest is gone before unrelated edits.**

  Run:

  ```bash
  test ! -e orion-query-jpa/pom.xml
  test ! -e orion-query-jpa/src/main/java/com/orion/query/jpa/QuerydslWrapper.java
  test ! -e orion-query-jpa/src/test/java/com/orion/query/jpa/QuerydslWrapperTest.java
  test ! -d orion-query-jpa
  ```

  Expected: all commands exit 0.

### Task 4: Retire the module-specific architecture surface and update SR-4a’s guard

**Files:**
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/AdapterModulesBoundaryTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/ModuleBoundaryTest.java`
- Modify: `orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java`

- [ ] **Step 1: Remove only the query-JPA-specific ArchUnit rule.**

  Delete `QUERY_JPA_ALLOWED_PACKAGES` and `queryJpaOnlyAllowedDeps()`, plus `AdapterModulesBoundaryTest#queryJpaOnlyAllowedDeps`. In `PROJECTION_JPA_ALLOWED_PACKAGES`, remove `com.orion.query.jpa..`; update its JavaDoc and the `projectionJpaOnlyAllowedDeps()` message to describe direct projection-core + JPA ownership. Keep the API and core `com.querydsl..` banned-package entries untouched as future-regression protection.

- [ ] **Step 2: Make `ModuleBoundaryTest` wording factual.**

  Replace the historical present-tense statement that QueryDSL is “migrated to orion-query-jpa” with an SR-4c note that no current module owns QueryDSL and core remains guarded against it. Do not refreeze or hand-edit ArchUnit violation stores unless a real rule output requires the official refreeze workflow.

- [ ] **Step 3: Narrow the SR-4a guard without losing its original retirement proof.**

  Replace `obsoleteMavenEdgesAreGone()` with an assertion only against `orion-jpa/pom.xml` lacking `orion-query-jpa`; remove `retainedQueryJpaSurfaceRemains()` entirely. Do not change its eight-file manifest, old FQN, ReceivedEvent, Outbox contract, or `getEventType()` checks. The new SR-4c guard owns the absence of the entire module.

- [ ] **Step 4: Run focused GREEN regressions.**

  Run:

  ```bash
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-projection-jpa -am \
    -Dtest=JpaProjectionStoreTest,ProjectionJpaAutoConfigurationImportsTest,ProjectionJpaStoreAutoConfigTest \
    -Dsurefire.failIfNoSpecifiedTests=false test

  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-spring-boot-starter-jpa -am \
    -Dtest=JpaAutoConfigurationImportsTest,ProjectionAutoConfigOptInTest,StarterJpaAutoConfigurationTest \
    -Dsurefire.failIfNoSpecifiedTests=false test

  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am \
    -Dtest=QueryJpaModuleRetirementGuardTest,JpaShimAndContractRetirementGuardTest,AdapterModulesBoundaryTest,ModuleBoundaryTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Expected: all commands exit 0. The last command proves the same SR-4c guard conditions that were RED before deletion, while the retained projection/JPA boundary and SR-4a contract proof stay green.

- [ ] **Step 5: Run exact active-route checks.**

  Run the following scans, excluding only the two intentional retirement guards from the FQN route:

  ```bash
  rg -n --glob '*.java' --glob '*.xml' --glob 'pom.xml' --glob '!**/target/**' \
    'com\.orion\.query\.jpa|orion-query-jpa' . | \
    rg -v 'QueryJpaModuleRetirementGuardTest|JpaShimAndContractRetirementGuardTest'

  rg -n --glob 'pom.xml' --glob '!**/target/**' \
    'com\.querydsl|querydsl\.version' .
  ```

  Expected: no output from either scan. Historical Markdown and the retained API/core `com.querydsl..` banned-package guard are deliberately outside these POM/FQN checks.

- [ ] **Step 6: Commit the atomic source and build-graph change.**

  ```bash
  git add pom.xml orion-bom/pom.xml orion-spring-boot-starter-jpa/pom.xml \
    orion-projection-jpa/pom.xml orion-integration-test/pom.xml \
    orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java \
    orion-integration-test/src/test/java/com/orion/it/arch/AdapterModulesBoundaryTest.java \
    orion-integration-test/src/test/java/com/orion/it/arch/ModuleBoundaryTest.java \
    orion-integration-test/src/test/java/com/orion/it/arch/JpaShimAndContractRetirementGuardTest.java \
    orion-query-jpa/pom.xml \
    orion-query-jpa/src/main/java/com/orion/query/jpa/QuerydslWrapper.java \
    orion-query-jpa/src/test/java/com/orion/query/jpa/QuerydslWrapperTest.java
  git commit -m "refactor(2x-SR-4c): retire query-jpa module"
  ```

### Task 5: Run the real-container reactor once

**Files:**
- No source changes

- [ ] **Step 1: Verify the retained projection persistence path with real containers.**

  Run:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -pl orion-integration-test -am -Dskip.testcontainers=false \
    -Dtest=ProjectionFidelityIT,QueryJpaModuleRetirementGuardTest,JpaShimAndContractRetirementGuardTest,AdapterModulesBoundaryTest \
    -Dsurefire.failIfNoSpecifiedTests=false test
  ```

  Expected: GREEN with the actual projection JPA auto-configuration and persistence chain. If this suite is unsuitable for the local Docker capability, record that environment failure separately and do not count it as a RED.

- [ ] **Step 2: Run the full real-Testcontainers reactor once.**

  Run:

  ```bash
  env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
    PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
    mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
    -Dskip.testcontainers=false clean install
  ```

  Expected: exit code 0. Record one green result only; do not turn it into SR-4b’s baseline reset or 5x zero-flaky gate.

### Task 6: Close historical documentation and record actual acceptance

**Files:**
- Create: `document/project-refactor-plan/acceptance/2x-sr4c-query-jpa-module-retirement.md`
- Modify: `document/project-refactor-plan/acceptance/README.md`
- Modify: `document/project-refactor-plan/acceptance/p1-5-extract-query-jpa.md`
- Modify: `document/project-refactor-plan/acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md`
- Modify: `document/project-refactor-plan/acceptance/2x-sr4a-jpa-contract-retirement.md`

- [ ] **Step 1: Write the SR-4c acceptance record from actual terminal evidence.**

  Include the user’s no-consumer confirmation; exact three-file deletion manifest; five Maven-edge removals; projection-JPA’s direct starter replacement; architecture guard changes; initial guard RED and GREEN; focused tests; active-route scans; real projection container result; and the single full reactor result. State explicitly that no schema/Flyway/Outbox/received-event behavior or SR-4b baseline/5x work was completed.

- [ ] **Step 2: Preserve historical evidence with dated supersession notes.**

  In P1-5, SR-3b, and SR-4a acceptance records, do not alter original commits, test counts, or what was true on their acceptance dates. Append concise notes that the former retained query-JPA/module statements were superseded by the 2026-07-29 SR-4c user-approved decision and actual removal. Update the acceptance index with the new SR-4c row.

- [ ] **Step 3: Run final factual checks.**

  Run:

  ```bash
  rg -n -C 1 'SR-4c.*(取代|supersed)|被.*SR-4c.*(取代|supersed)' \
    document/project-refactor-plan/acceptance/p1-5-extract-query-jpa.md \
    document/project-refactor-plan/acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md \
    document/project-refactor-plan/acceptance/2x-sr4a-jpa-contract-retirement.md

  test ! -d orion-query-jpa
  git diff --check
  git status --short
  ```

  Expected: three dated historical supersession notes appear, the module directory is absent, this task’s diff has no whitespace errors, and unrelated user changes remain unstaged. If global `git diff --check` reports pre-existing unrelated user whitespace, repeat it scoped to SR-4c files and record the distinction.

- [ ] **Step 4: Commit the acceptance documentation separately.**

  ```bash
  git add document/project-refactor-plan/acceptance/2x-sr4c-query-jpa-module-retirement.md \
    document/project-refactor-plan/acceptance/README.md \
    document/project-refactor-plan/acceptance/p1-5-extract-query-jpa.md \
    document/project-refactor-plan/acceptance/2x-sr3b-lock-application-outbox-shim-retirement.md \
    document/project-refactor-plan/acceptance/2x-sr4a-jpa-contract-retirement.md
  git commit -m "docs(2x-SR-4c): record query-jpa retirement acceptance"
  ```

- [ ] **Step 5: Hand off for review.**

  Report the five commit categories (design, RED guard, decision docs, source/build graph, acceptance), RED/GREEN evidence, direct projection-JPA dependency rationale, exact full-reactor result, and the still-open SR-4b items. Do not push, merge, or open a pull request unless separately requested.

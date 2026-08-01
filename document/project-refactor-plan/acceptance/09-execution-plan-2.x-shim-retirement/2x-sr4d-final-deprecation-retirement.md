# 2.x-SR-4d · 最终 Deprecated 契约退役

> 分支：`refactor/2x-sr4d-final-deprecation-retirement` · 状态：✅ 已验收（review 已 followup ×1）
> 设计：[SR-4d final deprecation retirement design](../../../../docs/superpowers/specs/2026-07-29-sr-4d-final-deprecation-retirement-design.md)（`283f4b2`）
> 实施计划：[SR-4d final deprecation retirement](../../../../docs/superpowers/plans/2026-07-29-sr-4d-final-deprecation-retirement.md)（`0863637`）
> ADR：[ADR-0007 §8](../../adr/0007-shim-retirement.md) · 类型：2.2 破坏性删除。

## 任务摘要

在用户确认没有内外部下游实现或调用后，SR-4d 删除最后七项生产 `@Deprecated` 所代表的旧契约：三个 core event-data wrapper、converter/manager，以及 `ReceivedEventRepository` 的两个旧 default 方法。当前生产源码的 `@Deprecated` 数量为 **0**。

本次删除不引入兼容 shim、空 Bean、替代 converter、`ExternalContractFilter`、schema 变更或 idempotency 语义变更。SR-4b-b 的冻结候选稳定性门禁与本任务独立，未因此完成。

## 用户授权与保留不变量

用户已确认：被删除类型和旧方法均没有外部消费者、实现或调用方；因此本次按破坏性删除执行。

| 面 | 当前不变量 |
| --- | --- |
| 事件数据 | 唯一数据契约为 `com.orion.api.event.data.EventData`、`DomainEventData`、`IntegrationEventData`；core 的 `Generic*EventData` 只改为直接实现 API 接口。 |
| 幂等仓储 | `ReceivedEventRepository` 仍保留 `save(IntegrationEventData<?>, String consumerId)` 与 `exists(String consumerId, String eventId)`；`consumer_id + event_id` 语义和生产调用不变。 |
| Outbox | `DomainEventBatchProcessor` 仅处理 domain Outbox 和域事务发布；事务传播、保存顺序、异常传播均未改变。直接 IntegrationEvent 的补偿/发布路径保持。 |
| 对外转换 | 不再自动把 `DomainEvent` 转换为 `IntegrationEvent`。未来的 `ExternalContractFilter` 是独立 P3-3 设计议题，本次未实现。 |

## 实现结果

| 删除项 | 结果 |
| --- | --- |
| `com.orion.core.event.data.EventData`、`DomainEventData`、`IntegrationEventData` | 源文件与类均已删除，所有活跃使用方迁移到 API 契约。 |
| `IntegrationEventConverter`、`IntegrationEventConversionManager` | 源文件、starter Bean、JPA starter 注入和 batch conversion 分支均已删除。 |
| `ReceivedEventRepository#save(IntegrationEventData<?>)`、`#exists(String)` | 两个过时 default 方法已删除；仅保留 consumer-aware SPI。 |
| converter 专属 E2E | 删除，不改写为替代功能；domain Outbox → handler 的端到端覆盖保留。 |

实现 commits：

- `6263368 test(2x-SR-4d): make zero-deprecated guard red`
- `19c24ac refactor(2x-SR-4d): retire core data and repository defaults`
- `deb81a9 refactor(2x-SR-4d): remove legacy event conversion pipeline`
- `9ea44c9 docs(2x-SR-4d): reconcile final deprecation retirement`

## RED → GREEN 与定向验证

### 退役 guard

删除前以全新 `clean` 运行 guard，得到有效 RED：**9 tests / 5 failures / 0 errors**。五个失败精确覆盖：仍存在的七个生产 `@Deprecated`、五个源文件/类、两个旧仓储方法，以及活跃 FQN 引用；并非编译、Docker 或依赖解析问题。

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=DeprecatedManifestRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false clean test
```

删除后，以下同样以 `clean` 执行的定向回归 exit=0；guard 证明没有生产 `@Deprecated`、五个 retired FQN/source/class、旧仓储签名或活跃 FQN 引用，同时保留的 API 数据契约、consumer-aware idempotency、starter 装配及 domain Outbox E2E 均通过。

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am \
  -Dtest=DeprecatedManifestRetirementGuardTest,EventRedlineContractTest,StarterJpaAutoConfigurationTest,KafkaConsumerStarterAssemblyTest,ReceivedEventIdempotencyTransactionIT,EventE2EPublishChainIT \
  -Dsurefire.failIfNoSpecifiedTests=false clean test
```

### 源码复核

下列两个检索均无匹配（`rg` 的 exit 1 在此表示无命中）：

```bash
rg -n --glob '**/src/main/java/**/*.java' '^\s*@(?:java\.lang\.)?Deprecated(?:\(|\s|$)' .
rg -n --glob '**/src/main/java/**/*.java' --glob '**/src/test/java/**/*.java' \
  --glob '!**/DeprecatedManifestRetirementGuardTest.java' \
  'com\.orion\.core\.event\.data\.(EventData|DomainEventData|IntegrationEventData)|IntegrationEventConverter|IntegrationEventConversionManager' .
```

## 一次真实全 Reactor 验收

测量候选为 `9ea44c93d7149a64e12607c1a619561ee73f008b`。验收记录随后单独提交，不改变已测量的产品代码或测试。

| 项目 | 实测值 |
| --- | --- |
| Maven 命令 | `mvn -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository -Dskip.testcontainers=false clean install` |
| 结果 | `exit=0` · `BUILD SUCCESS` · 31 个 Reactor 项目成功 |
| 总耗时 | `06:15 min`（完成于 2026-07-29 21:52:18 +08:00） |
| JDK | Amazon Corretto `21.0.9`，`/Users/simanone/.sdkman/candidates/java/21.0.9-amzn` |
| Maven | `3.9.12` |
| Docker client / server | `28.5.2 / 28.5.2` |
| Surefire XML 总计 | **544 tests / 0 failures / 0 errors / 0 skipped**，来自 140 个报告；不是 Maven 日志中 `orion-integration-test` 单模块的 333。 |

完整命令：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -Dskip.testcontainers=false clean install
```

### Surefire XML 逐模块账本

| 模块 | Tests | Failures | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| `orion-api` | 0 | 0 | 0 | 0 |
| `orion-bom` | 0 | 0 | 0 | 0 |
| `orion-core` | 12 | 0 | 0 | 0 |
| `orion-event-bus-inmemory` | 8 | 0 | 0 | 0 |
| `orion-event-bus-kafka` | 46 | 0 | 0 | 0 |
| `orion-event-bus-redis` | 0 | 0 | 0 | 0 |
| `orion-event-core` | 0 | 0 | 0 | 0 |
| `orion-example` | 0 | 0 | 0 | 0 |
| `orion-example/example-api` | 0 | 0 | 0 | 0 |
| `orion-example/example-application` | 0 | 0 | 0 | 0 |
| `orion-example/example-bootstrap` | 0 | 0 | 0 | 0 |
| `orion-example/example-domain` | 0 | 0 | 0 | 0 |
| `orion-integration-test` | 333 | 0 | 0 | 0 |
| `orion-jpa` | 16 | 0 | 0 | 0 |
| `orion-lock-core` | 0 | 0 | 0 | 0 |
| `orion-lock-redis` | 0 | 0 | 0 | 0 |
| `orion-outbox` | 0 | 0 | 0 | 0 |
| `orion-outbox-core` | 0 | 0 | 0 | 0 |
| `orion-outbox/orion-outbox-jpa` | 34 | 0 | 0 | 0 |
| `orion-projection-core` | 0 | 0 | 0 | 0 |
| `orion-projection-jpa` | 5 | 0 | 0 | 0 |
| `orion-query-mongo` | 8 | 0 | 0 | 0 |
| `orion-spring` | 10 | 0 | 0 | 0 |
| `orion-spring-boot-starter` | 0 | 0 | 0 | 0 |
| `orion-spring-boot-starter-core` | 15 | 0 | 0 | 0 |
| `orion-spring-boot-starter-jpa` | 21 | 0 | 0 | 0 |
| `orion-spring-boot-starter-kafka` | 11 | 0 | 0 | 0 |
| `orion-spring-boot-starter-redis` | 4 | 0 | 0 | 0 |
| `orion-test-support-core` | 12 | 0 | 0 | 0 |
| `orion-test-support-jpa` | 9 | 0 | 0 | 0 |
| **TOTAL** | **544** | **0** | **0** | **0** |

### 测量前用户自有工作区状态

以下 porcelain 路径在 SR-4d 文件修改前已存在，均未暂存、修改、重置或清理：

```text
 M .gitignore
 M docs/superpowers/specs/2026-07-14-kafka-fidelity-design.md
 M docs/superpowers/specs/2026-07-25-cqrs-projection-fidelity-design.md
 M docs/superpowers/specs/2026-07-26-c6c-redis-projection-fidelity-design.md
?? .mcp.json
?? CLAUDE.md
?? document/design/
```

## SR-4b-b 边界

SR-4d 的一次 544 / 0 / 0 / 0 运行是后续破坏性删除后的新候选证据，不能倒灌为 SR-4b-b 的稳定性结果。SR-4b-b 仍须在其冻结的 SR-4b-a 接受 tip `631f97a`（测量源码候选 `f3d3277`）上，以既定环境和命令完成独立的 5/5 总数一致、failures/errors/skipped 全零门禁。

## Refs

- 前序：[SR-4b-a terminal manifest baseline](./2x-sr4b-a-terminal-manifest-baseline.md) · [SR-4c query-JPA retirement](./2x-sr4c-query-jpa-module-retirement.md)
- 当前裁决：[ADR-0007](../../adr/0007-shim-retirement.md) · [2.x execution plan](../../09-execution-plan-2.x-shim-retirement.md)

## P1 / P2 review followup 修复对照

### P2 当前执行状态与独立稳定性证据未合流

| 反馈 | 根因 | 修复 |
| --- | --- | --- |
| SR-4d 已验收的同时，2.x 执行计划与验收索引仍把 SR-4b-b 标为等待，造成当前状态自相矛盾。 | SR-4d 从 `631f97a` 分叉；`main` 随后在 `c5a11ac` 记录了 SR-4b-b 的独立 5/5 门禁，但该提交未回流 SR-4d 分支。 | 通过合并提交 `17b0264` 保留两条历史，更新执行计划、验收索引和 SR-4b-a/b 验收续记。SR-4b-b 已在 `f3d3277e8689fd348749c3f779846d805fce30bc` 上独立完成 5× `541 / 0 / 0 / 0`；SR-4d 的 `9ea44c9` 一次 `544 / 0 / 0 / 0` 仍不替代该证据。 |

**验证（已通过）**：`git diff --check` 通过；
`python3 .claude/skills/review-followup-closure/scripts/consistency_sweep.py --root /Users/simanone/Developer/Java/Orion --config /private/tmp/sr4d-mainline-reconciliation-consistency.json`
最终为 **10/10 PASS**；当前执行计划与验收索引的 `SR-4b-b … (仍待|等待|待执行)` 搜索为零命中。首次运行的 7/9 是检查配置的证据顺序/文件选择错误，已在不改变文档事实的前提下修正为 10/10。Standards 与 Spec 复审均通过；SR-3b 中“仅 SR-4b 尚待执行”已明确标为 2026-07-29 历史快照并指向 r23/r24。

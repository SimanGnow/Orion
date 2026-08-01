# P1-8 拆分 orion-example → domain / application / api / bootstrap

> 分支：`refactor/p1-8-split-example` · 状态：✅ 已验收（review 已 followup ×1）
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P1-8
> 引用：[`../04-data-layer.md`](./04-data-layer.md) §3、[`../06-issue-mapping.md`](./06-issue-mapping.md) 9.1
> 前置：P1-7（sub-starters 就位）

## 任务摘要

单模块 `orion-example`（18 类、0 测试）把领域/应用/接口/启动耦合在一起，既无法演示分层依赖收敛，也无法演示 P1-7 的「按需引入 starter」。P1-8 按 DDD 分层拆为 `example-domain` / `example-application` / `example-api` / `example-bootstrap` 四个子模块，旧 `orion-example` 退化为 pom 聚合壳；并修掉示例配置的明文密码与 `ddl-auto: update`，补接入指南 README，新增真容器启动 IT 作为验收守卫。包名不变（`com.orion.example.*`），仅跨 Maven 模块搬迁。

## 实现摘要

| commit | 内容 |
| --- | --- |
| `4cf3adc` | **fix(outbox)**：`OutboxJpaAutoConfig` `afterName` core EventBus（修 IT 暴露的既有启动顺序缺陷，见设计偏差） |
| `2231cf7` | **feat(example)**：四模块拆分 + 聚合壳 + git mv 搬迁 + yaml 安全修复 + README |
| `ee34424` | **test(example)**：`ExampleBootstrapIT` 全链路真容器启动 smoke |

### 1. 四模块结构（依赖单向收敛）

| 模块 | 依赖（版本由 orion-bom 管理） | 内容 |
| --- | --- | --- |
| `example-domain` | `orion-core` + `jakarta.persistence-api`(provided) + `spring-data-commons`(provided) + lombok | Order/OrderId/OrderStatus/OrderRepository + 4 领域事件 |
| `example-application` | `example-domain` + `orion-spring-boot-starter-core` + `spring-data-commons`(provided) + lombok | 4 Command 处理器 + 4 领域事件处理器 |
| `example-api` | `example-application` + `spring-boot-starter-web` | `OrderController`（REST） |
| `example-bootstrap` | `example-api` + `orion-spring-boot-starter-jpa` + `orion-spring-boot-starter-redis` + `mysql`(runtime) + `spring-boot-maven-plugin` | `ExampleApp`(@SpringBootApplication) + `application.yaml` + `order.http` |

旧 `orion-example` → `<packaging>pom</packaging>` 聚合壳（仅 `<modules>`）。根 pom 无需改（`orion-example` 已在 `<modules>`，reactor 递归）。运行期包名不变 → handler 扫描 / jpa `domain-repository: com.orion.example` / 组件扫描全部仍命中。

### 2. 安全 / 正确性修复（`example-bootstrap/application.yaml`）

`datasource.password` / `data.redis.password` 明文 `123456` → `${ORION_DB_PASSWORD}` / `${ORION_REDIS_PASSWORD}`；`jpa.hibernate.ddl-auto` `update` → `validate`（表结构交迁移/DBA；示例 IT 另以 `create-drop` 覆盖）。新增 `orion-example/README.md` 接入指南（starter-core / +jpa / +redis 三档 + 环境变量）。

## 验收清单（来自 09-execution-plan.md §P1-8）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| `example-bootstrap` 成功启动 + 通过 OrderController smoke test | ✅ | `ExampleBootstrapIT`：Testcontainers 真 MySQL + Redis 启动真实 `ExampleApp`，MockMvc `POST /api/orders` 创建 → `POST /{id}/pay` 支付 → 断言订单经 `OrderRepository` 落库且状态 `PAID`（跨四模块真装配） |
| 仅引入 `starter-core` 即可跑示例的 in-memory 部分 | ✅ | `README.md` 接入指南（starter-core = Mediator + 内存事件总线，无 MySQL/Redis）+ P1-7 `StarterCoreAutoConfigurationTest` 已证 starter-core 内存装配 |
| 示例配置不含明文密码 | ✅ | `application.yaml` 两处 password → `${ORION_*_PASSWORD}`；`ddl-auto: validate` |

## 测试结果

| 测试/检查 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `mvn -DskipTests clean install`（全量 reactor）| compile + enforcer | 30 模块 | ✅ |
| `ExampleBootstrapIT` | Testcontainers MySQL 8.4 + Redis 7.2 + MockMvc | 1 | ✅ |
| `orion-integration-test`（全量）| Testcontainers + H2 + ArchUnit | 61 | ✅ 0 failures（既有 60 不回归 + 本 IT；ArchUnit 边界对新模块仍绿）|

> example 各子模块未加单测：拆分为结构性搬迁（包名/代码不变），分层行为由 `ExampleBootstrapIT` 端到端覆盖，per-starter 装配由 P1-7 starter 测试守卫。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| `example-domain` 仅依赖 `orion-api` | 依赖 `orion-core` + `jakarta.persistence-api`/`spring-data-commons`(provided) | orion-api 缺 `DomainRepository`/`IdGenerateService`/`Ids`；`Order`=@Entity、`OrderRepository` extends Spring Data `Repository`，相关 API 在 orion-core 中为 provided 不传递，故直接声明。务实保留，api 纯化留 P1-9（用户确认） |
| （计划外）`OutboxJpaAutoConfig` 启动顺序 | `@AutoConfiguration(afterName="…OrionAutoConfig")`（`4cf3adc`） | 全链路 IT 暴露既有缺陷：`jpaEventCompensator` `@ConditionalOnBean(EventBus)` 在 core EventBus 注册前求值（FQN `outbox` < `starter`）→ `compensationStartupRecovery` 启动失败。**非 P1-8 引入**（示例此前无启动测试，潜伏至今），但阻塞验收项 1，故随本任务修（用户确认「修框架顺序」）。镜像 P1-7 RedisEventBus 顺序修法 |
| （计划外）`OrderController` `@PathVariable` | 补显式 `name` | 拆分后不再继承 `spring-boot-starter-parent` 的 `-parameters`，路径变量名需显式 |
| `example-application` 依赖 boot starter（starter-core） | 同（计划指定） | 刻意演示 starter 按需引入 |

## 已知遗留

1. **`example-domain`（及 P1-6 的 redis/inmemory 模块）务实依赖 `orion-core`** — 本任务不清理。**触发清理**：P1-9 Clean 收口（README §跨任务通用遗留 #7）。
2. **`ExampleBootstrapIT` 排除 Mongo autoconfig** — `orion-integration-test` classpath 含 `orion-query-mongo`（供其它 IT），示例本身不用 Mongo；全量 `@SpringBootApplication` 装配时会连本地 27017 产生无害背景噪声，故 `spring.autoconfigure.exclude` 排除。纯 IT-classpath 现象，与示例无关。

## P1 / P2 review followup 修复对照

followup commit：`9104a90` fix(example): P1-8 review followup [P1×2/P2] — 补 schema.sql + IT 走真 validate + 排除旧 orion-redis 壳

### P1 ExampleBootstrapIT classpath 被 orion-redis 污染，验收不严密

**反馈**：`orion-integration-test` 仍依赖 `orion-redis`（P1-6 @Deprecated 聚合壳，供 `RedisLockReleaseIT` 等其它 IT），ExampleBootstrapIT 只排除了 Mongo autoconfig；IT 日志确证 `c.o.redis.config.OrionRedisAutoConfig: orion-redis 已废弃` 真的启动进入示例上下文。当前 IT 只能证「应用能起」，无法证「bootstrap 只靠 starter-redis + 新 redis 模块」。

**根因**：示例本身不依赖 `orion-redis`（example-bootstrap pom 只引 starter-jpa / starter-redis），但 `orion-integration-test` 的 test classpath 把它带入；`@SpringBootApplication` 全量装配会拉旧聚合壳的 autoconfig 一起启动。

**修复**：
1. `ExampleBootstrapIT` 的 `spring.autoconfigure.exclude` 追加 `com.orion.redis.config.OrionRedisAutoConfig`（与原 Mongo 排除并列），让旧壳不进入示例上下文。
2. 新增 `integrationEventBusIsNewRedisModule_noLegacyOrionRedisBeans` 测试，正向断言两点：(a) `IntegrationEventBus` 必须是新模块的 `RedisEventBus`（防 NoOp / 旧壳冒充）；(b) 上下文不得包含任何 FQN 以 `com.orion.redis.` 开头的 bean class。把「无旧 `com.orion.redis.*` 兼容壳参与关键 bean 装配」从「靠日志肉眼看」升级为机器可校验的边界。

**verify**：全套 IT 日志 `orion-redis 已废弃` 计数 = 0；新断言绿。

### P1 示例 yaml 改 validate 但未提供 schema/迁移，IT 用 create-drop 绕过验证

**反馈**：P1-8 主体把 `application.yaml` 改成 `ddl-auto: validate`（安全），但未提供任何 `orders`/`outbox`/`worker` 表 schema 或迁移脚本，`spring-boot:run` 在干净库上不可复现；README 仅说「请先建库表」未给 DDL；ExampleBootstrapIT 用 `ddl-auto=create-drop` 覆盖等于绕过这个风险。与之前锁定的「Add schema」方案不一致。

**根因**：仓库根本**没有 baseline `CREATE TABLE` 脚本**——既有 `V2_0_0_010/020/030/040__*.sql` 都是 ALTER 类增量脚本，假设基表已由 Hibernate `ddl-auto=update` 自建。P1-8 把示例切到 `validate` 后这个缺失立刻暴露但被 IT 的 create-drop 遮蔽。

**修复**：
1. 新增 `example-bootstrap/src/main/resources/schema.sql`：五张表 baseline DDL（`orders`/`outbox_event`/`worker_registry`/`event_record`/`received_event`），对齐 Hibernate `SpringPhysicalNamingStrategy` 输出列名/类型；`CREATE TABLE IF NOT EXISTS` + 索引内联（MySQL 8 不支持 `CREATE INDEX IF NOT EXISTS`，索引内联到 CREATE TABLE 同时落、二次启动跳过表的同时也跳过索引）。
2. `application.yaml` 加 `spring.sql.init.mode: always`——非嵌入式数据源默认不跑 `schema.sql`，必须 `always` 才生效；`ddl-auto: validate` 不变（与生产一致）。
3. `README` 更新接入指南：自动初始化（dev/test/示例）+ 生产建议改 `mode=never` 由 DBA/Flyway 等迁移工具管控两路说明。
4. `ExampleBootstrapIT` 删除 `spring.jpa.hibernate.ddl-auto=create-drop` 与 `defer-datasource-initialization=true` 覆盖——走真 `validate` 路径。这样 schema.sql 漂移即 IT 红，与生产保持一致。

**verify**：ExampleBootstrapIT 在 `validate` + 真 schema.sql 路径下绿（创建/支付订单端到端走通，证明五张表对齐 entity 元数据）。

### P2 order.http URL 多余右花括号

**反馈**：`order.http` 第 12 / 15 行 `{{orderId}}}` 多一个 `}`，JetBrains HTTP client 手动 smoke 会打错路径。

**修复**：两处 `{{orderId}}}` → `{{orderId}}`。

**followup 验证（JDK 21）**：全量 reactor install 30 模块 SUCCESS；`orion-integration-test` **62 tests, 0 failures**（既有 60 不回归 + ExampleBootstrapIT 升级为 2 tests）；全套日志 `orion-redis 已废弃` 计数 = 0；schema.sql 在真 MySQL 上经 `validate` 端到端绿。

## Refs

- 本任务 commits：`4cf3adc`（outbox 顺序）/ `2231cf7`（四模块拆分）/ `ee34424`（ExampleBootstrapIT）
- review followup：`9104a90`（[P1×2/P2] schema.sql + IT 真 validate + 排除 orion-redis）
- 前置：P1-7（sub-starters）
- 下游：P1-9 依赖边界守卫强化 + 新模块（含 example-domain）摘 `orion-core` 收口

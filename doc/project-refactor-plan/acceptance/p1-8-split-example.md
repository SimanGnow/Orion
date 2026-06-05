# P1-8 拆分 orion-example → domain / application / api / bootstrap

> 分支：`refactor/p1-8-split-example` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan.md`](../09-execution-plan.md) §P1-8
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

## Refs

- 本任务 commits：`4cf3adc`（outbox 顺序）/ `2231cf7`（四模块拆分）/ `ee34424`（ExampleBootstrapIT）
- 前置：P1-7（sub-starters）
- 下游：P1-9 依赖边界守卫强化 + 新模块（含 example-domain）摘 `orion-core` 收口

# 2.1-C5 设计：投影自动装配分层（方案 A · 并入 starter-jpa）

> 状态：用户批准方案 A（2026-07-25）  
> 依赖：C2 ✅ · C3b ✅ · C4 ✅  
> 计划：`09-execution-plan-2.1-cqrs.md` §3 C5 · ADR-0006 §2.11

## 1. 封装裁决

| 方案 | 结论 |
| --- | --- |
| **A 并入 starter-jpa + projection-jpa classpath opt-in** | **批准** |
| B 独立 `starter-projection` | 不选（+1 模块、与现状重复） |
| C 独立薄壳 | 不选 |

**依据**：

1. C3a 已落 `OrionProjectionAutoConfig`（starter-jpa）+ `OrionProjectionJpaAutoConfig`（projection-jpa imports 自激活）。
2. `starter-jpa` **不**传递 `orion-projection-jpa` → 仅 starter-jpa 的 2.0-GA 应用无 checkpoint 表/store，异步 registrar 因 `@ConditionalOnBean(ProjectionCheckpointStore)` 不装。
3. 异步天然依赖 `IntegrationEventHandlerInvoker`（starter-jpa + ReceivedEventRepository），对齐 ADR-0005 §2.4 消费边界。

## 2. Opt-in 模型

| 层 | 机制 |
| --- | --- |
| **主 opt-in** | 业务显式依赖 `orion-projection-jpa`（classpath） |
| **属性门控** | `orion.projection.enabled`（默认 `true` / matchIfMissing；显式 `false` 关闭 store + async registrar） |
| **异步门控** | `@ConditionalOnBean`：**IntegrationEventConsumer** + **ProjectionCheckpointStore** |
| **兜让** | `@ConditionalOnMissingBean(ProjectionCheckpointStore)` / `@ConditionalOnMissingBean(AsyncProjectionRegistrar)` |

不新建 `starter-projection` 模块；不把 `projection-jpa` 并入 starter-jpa 传递依赖（否则破坏 opt-in）。

## 3. 组件落点（冻结）

| 组件 | 模块 | AutoConfig |
| --- | --- | --- |
| `JpaProjectionCheckpointStore` | `orion-projection-jpa` | `OrionProjectionJpaAutoConfig` |
| `AsyncProjectionRegistrar` | 装配在 `orion-spring-boot-starter-jpa` | `OrionProjectionAutoConfig` |
| 同步 `DomainProjectionRegistrar` / IN_TRANSACTION | 既有 starter-core / starter-jpa 链 | 不动（C2） |

排序（已有，保持）：

- `OrionProjectionJpaAutoConfig` after HibernateJpaAutoConfiguration  
- `OrionProjectionAutoConfig` after `OrionJpaStarterAutoConfig` + afterName `OrionProjectionJpaAutoConfig`

## 4. 测试

| 用例 | 断言 |
| --- | --- |
| invoker + store → registrar | 有 `AsyncProjectionRegistrar` |
| 仅 invoker / 仅 store | 无 registrar |
| `orion.projection.enabled=false` + 两 bean | 无 registrar（属性关） |
| 用户自定义 `AsyncProjectionRegistrar` | 默认 bean 退让 |
| imports 完整性 | 既有 imports 测试保持 |

（store 的 `enabled=false` / MissingBean 可在 projection-jpa ContextRunner 或同一套 runner 补。）

## 5. 验收映射

| 计划 | 证据 |
| --- | --- |
| ① design 无 TBD | 本文 |
| ② opt-in 零影响既有应用 | starter-jpa 不传 projection-jpa；属性默认 true 仅在 classpath 有 jpa 模块时生效 |
| ③ 无 consumer 异步不激活 | ConditionalOnBean(IntegrationEventConsumer) |
| ④ MissingBean 兜让 | 测试 |
| ⑤ 边界守卫 | enforcer 既有；不增 banned 依赖 |

## 6. 非目标

Fidelity / 5x → C6；Mongo starter；独立 starter-projection。

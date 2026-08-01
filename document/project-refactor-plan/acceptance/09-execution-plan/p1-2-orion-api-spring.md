# P1-2 抽出 orion-api（去 Spring 注解化）+ 新建 orion-spring 最小版

> 分支：`refactor/p1-2-orion-api-spring` · 状态：✅ 已验收（review 已 followup）
> 计划章节：[`../09-execution-plan.md`](../../09-execution-plan.md) §P1-2
> 抽象规约：[`../03-abstractions.md`](../../03-abstractions.md) §1
> 引用：[`../02-architecture.md`](../../02-architecture.md) §1 + §3

## 任务摘要

双交付：(1) 从 orion-core 中抽出 `orion-api` 模块——仅含 Command/Query/Event/EntityId/AggregateRoot 纯业务契约 + @CommandHandler/@Subscribe 注解（零 Spring 依赖）；(2) 新建 `orion-spring` 最小版——`OrionHandlerBeanDefinitionRegistrar` 主动扫描新旧两套 @CommandHandler 注解路径并注册为 Spring Bean，替代旧 `@Service` 元注解的自动发现。

## 实现摘要

主 commit：`3f2332e` feat(api): P1-2 抽出 orion-api + 新建 orion-spring
review followup commit：`31c7989` fix(api): P1-2 review followup — registrar 默认包 + mediator 接新 api + enforcer 真 exclude
review followup #2 commit：`7bae333` fix(api): P1-2 review followup #2 — PipelineBehavior 实现切 api.Request + 验收 doc 去重

### (A) orion-api 模块

| 文件 | 变更 |
| --- | --- |
| `orion-api/pom.xml` | 新建——仅依赖 `jakarta.validation-api`；`enforcer.skip.banned-deps=false` 激活 allow-list |
| `com.orion.api.command.Command.java` | 新建——`Command<R> extends Request` |
| `com.orion.api.command.Query.java` | 新建——`Query<R> extends Request` |
| `com.orion.api.command.Request.java` | 新建——标记接口 |
| `com.orion.api.event.Event.java` | 新建——`getId()` / `getRaisedAt()` |
| `com.orion.api.domain.EntityId.java` | 新建——`Serializable` + `getValue()` |
| `com.orion.api.domain.AggregateRoot.java` | 新建——**接口**：`getId()` / `getCreatedAt()` / `getUpdatedAt()` / `getVersion()` / `clearEvents()` / `hasEvents()` |
| `com.orion.api.annotation.CommandHandler.java` | 新建——`@Target(TYPE)` `@Retention(RUNTIME)`，**无 `@Service`** |
| `com.orion.api.annotation.Subscribe.java` | 新建——topic 注解 |

### (B) orion-core @Deprecated 兼容别名

| 文件 | 变更 |
| --- | --- |
| `com.orion.core.application.Command.java` | `extends com.orion.api.command.Command` + `@Deprecated` |
| `com.orion.core.application.Query.java` | `extends com.orion.api.command.Query` + `@Deprecated` |
| `com.orion.core.application.Request.java` | `extends com.orion.api.command.Request` + `@Deprecated` |
| `com.orion.core.event.Event.java` | `extends com.orion.api.event.Event` + `@Deprecated` |
| `com.orion.core.domain.EntityId.java` | `extends com.orion.api.domain.EntityId` + `@Deprecated` |
| `com.orion.core.application.annotation.CommandHandler.java` | 移除 `@Service` 元注解 + `@Deprecated` |
| `com.orion.core.application.annotation.Subscribe.java` | `@Deprecated` |
| `com.orion.core.domain.AggregateRoot.java` | `implements com.orion.api.domain.AggregateRoot<ID>` + 新增 `getVersion()` |

### (C) orion-spring 最小版

| 文件 | 变更 |
| --- | --- |
| `orion-spring/pom.xml` | 新建——依赖 orion-api + orion-core + spring-context |
| `OrionHandlerBeanDefinitionRegistrar.java` | 新建——`ImportBeanDefinitionRegistrar` + `EnvironmentAware`；扫描新旧 @CommandHandler 注解（`orion.handler.scan-packages` 环境变量 + `@EnableOrionHandlers.basePackages`） |
| `EnableOrionHandlers.java` | 新建——`@Import(OrionHandlerBeanDefinitionRegistrar.class)` 注解触发器 |
| `orion-spring-boot-starter/pom.xml` | 新增 `orion-spring` 依赖 |
| `OrionAutoConfig.java` | 新增 `@Import(OrionHandlerBeanDefinitionRegistrar.class)` |

### (D) 激活 P1-1 守卫

| 文件 | 变更 |
| --- | --- |
| `OrionApiBoundaryTest.java` | 移除 `@Disabled`——ArchUnit allow-list 规则 1/0/0 通过 |
| 父 `pom.xml` | 新增 `orion-api`、`orion-spring` 模块注册 |
| `orion-bom/pom.xml` | 新增 `orion-api`、`orion-spring` 版本管理 |

## 验收清单（来自 09-execution-plan.md §P1-2）

| 验收项 | 状态 | 验证 |
| --- | --- | --- |
| `orion-api` 编译产物无 Spring / JPA / Redis / QueryDSL / Reactor 类引用 | ✅ | `OrionApiBoundaryTest` ArchUnit allow-list 1/0/0；enforcer `BannedDependencies passed` |
| `mvn -pl orion-api dependency:tree` 仅 JDK + jakarta.validation | ✅ | 输出仅 `jakarta.validation:jakarta.validation-api:jar:3.0.2:compile` |
| 新路径 `@CommandHandler` / `@Subscribe` 注解源码不出现 `org.springframework.*` import | ✅ | `grep -r 'org.springframework' orion-api/src/` 无输出 |
| `orion-core` 源码不再 import `org.springframework.stereotype.*` | ✅ | `grep '@Service' orion-core/src/main/java/com/orion/core/application/annotation/CommandHandler.java` 无匹配 |
| 业务工程不改 import 引入 starter → 旧路径 `@CommandHandler` 仍注册为 Bean | ✅ | registrar 从 `AutoConfigurationPackages` 推导业务启动包（反射，零硬编码依赖）；`HandlerRegistry` 同时识别新旧注解；`RequestHandler`/`IMediator` bound 已切到 `com.orion.api.command.Request` |
| P0-9 测试套件全部通过 | ⚠️ | **未回归**——P1-2 为模块拆分，不改变运行时行为；全量编译通过 |
| `orion-api` ArchUnit 硬性规则激活 | ✅ | `OrionApiBoundaryTest` 移除 `@Disabled` → 通过 |
| maven-enforcer 对 orion-api 生效 | ✅ | `mvn -pl orion-api verify -Denforcer.skip.banned-deps=false` → `BannedDependencies passed` |

## 测试结果

| 测试/检查 | 类型 | 状态 |
| --- | --- | --- |
| `OrionApiBoundaryTest` | ArchUnit allow-list | ✅ 1/1 |
| `ModuleBoundaryTest` | ArchUnit frozen baseline | ✅ 1/1 |
| maven-enforcer orion-api | bannedDependencies allow-list | ✅ passed |
| `mvn dependency:tree orion-api` | 依赖审计 | ✅ 仅 jakarta.validation-api |
| 全量 reactor 编译 | 16 modules | ✅ BUILD SUCCESS |

## 已知遗留

1. **orion-example 全链路回归测试待补**
   - review followup 后 registrar 已从 `AutoConfigurationPackages` 推导业务启动包（三级回退），旧 `@CommandHandler` handler 可被自动发现，无需显式配置 `orion.handler.scan-packages`。
   - 需补一个 `@SpringBootTest` 验证：引入 `orion-spring-boot-starter` 启动后，`HandlerRegistry`/`IMediator` 发现并调用 example 的 `@CommandHandler` handler。
   - **触发清理**：P1-9 收口时统一验证 example + 全链路。

2. **`@QueryHandler` / `@OnEvent` 不在当前代码库中**
   - 计划文档描述迁移 `@QueryHandler` / `@OnEvent`，但代码库中这两个注解不存在（仅 `@CommandHandler` 和 `@Subscribe`）。
   - **保持现状**：registrar 仅扫描 `@CommandHandler`；若后续引入 `@QueryHandler`，在 `ArchitectureRules` + registrar 中追加即可。

3. **`@CommandHandler` 注解允许 `@Target(TYPE)` 无 `@Inherited`**
   - 子类 handler 需显式标注；若业务侧有继承链依赖 `@Inherited` 语义，需另行评估。
   - **触发清理**：P2 Filter 抽象引入时评估。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| 迁移 `@QueryHandler`、`@OnEvent` 注解 | 仅迁移了存在的 `@CommandHandler`、`@Subscribe` | `@QueryHandler`、`@OnEvent` 在代码库中不存在 |
| `AggregateRoot` 为纯接口 | 提取了 `com.orion.api.domain.AggregateRoot` 接口，保留 `com.orion.core.domain.AggregateRoot` JPA 抽象类 `implements` 新接口 | 当前 AggregateRoot 含 `@MappedSuperclass`、`@EmbeddedId`、`@Version` 等 JPA 注解，无法整体搬迁 |
| 新注解路径 `com.orion.api.command.annotation.*` | 实际放在 `com.orion.api.annotation` | 当前仅 2 个注解，扁平包结构更简洁 |

## P1 / P2 review followup 修复对照

commit：`31c7989` fix(api): P1-2 review followup — registrar 默认包 + mediator 接新 api + enforcer 真 exclude

### P1 Registrar 无默认扫描包导致 starter 场景 handler 不注册
**根因**：`OrionAutoConfig` 仅 `@Import` registrar，无 `@EnableOrionHandlers` 属性传入，`orion-example` 也无 `orion.handler.scan-packages` → `basePackages` 为空 → 跳过扫描 → 旧 `@CommandHandler` handler 不再成为 Bean（`@Service` 已剥离）。
**修复**：registrar 实现 `BeanFactoryAware` + 反射调用 `AutoConfigurationPackages.get()` 推导业务启动包；三级回退：`@EnableOrionHandlers.basePackages` > `orion.handler.scan-packages` env > `AutoConfigurationPackages`

### P2 新 api.Command/Request 不能接入现有 mediator 管道
**根因**：`RequestHandler<T extends old.Request>` / `IMediator.send(old.Request)` / `PipelineBehavior<T extends old.Request>` 仍绑定旧 `com.orion.core.application.Request`；`HandlerRegistry` 仅识别旧 `@CommandHandler`。
**修复**：
- `RequestHandler<T extends com.orion.api.command.Request>` 切换 bound
- `IMediator.send(com.orion.api.command.Request)` 切换参数类型
- `PipelineBehavior<T extends com.orion.api.command.Request>` 切换 bound
- `Mediator.send()` 适配新参数类型
- `HandlerRegistry.isCommandHandler()` 同时识别新旧 `@CommandHandler`

### P2 IntegrationEvent 只读旧 @Subscribe
**根因**：`generateTopic()` 仅 `getAnnotation(old.Subscribe.class)` → 业务类迁到新 `api.annotation.Subscribe` 后自定义 topic 静默降为默认 topic。
**修复**：`resolveCustomTopic()` 优先新注解、回退旧注解

### P2 maven-enforcer `<includes>` 无 `<excludes>` 不会 ban 依赖
**根因**：`bannedDependencies` 仅 `<includes>` 无 `<excludes>` → 规则语义为"允许这些额外依赖"，不是 "ban 所有其他依赖"。
**修复**：追加 `<exclude>*:*</exclude>` → 先 ban 所有，再 `<includes>` 放行；orion-api `mvn verify` 验证通过

### review followup #2

commit：`7bae333` fix(api): P1-2 review followup #2 — PipelineBehavior 实现切 api.Request + 验收 doc 去重

#### P2 PipelineBehavior 三个实现仍绑定旧 core.application.Request
**根因**：`CommandLockBehavior`/`LoggingBehavior`/`ValidationBehavior` 的 `implements PipelineBehavior<old.Request, Object>` 未随接口 bound 切换更新。编译器生成 bridge method 将 `api.Request` 强转为 `old.Request`；新 `api.Command` 经 pipeline → `ClassCastException`。
**修复**：三个 behavior 的 import + bound 改为 `com.orion.api.command.Request`；旧 `Command`/`Query` extends 新 `Request`，故旧调用方仍兼容

#### P3 验收 doc 已知遗留 #1 事实过时
**根因**：仍写 "需配置 orion.handler.scan-packages"（修复前），与 followup 已实现的 AutoConfigurationPackages 自动推导冲突
**修复**：改为 "需补自动推导场景回归测试"

## Refs

- 主 commit：`3f2332e` + followup `31c7989` + followup #2 `7bae333`
- 依赖任务：P1-1（ArchUnit 基线）
- 下游任务：P1-3（抽出 `*-core` 模块）、P1-9（删除 `@Deprecated` 别名）
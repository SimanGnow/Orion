# P3-2b 对外事件契约校验（ArchUnit + 启动扫描）

> 分支：`refactor/p3-2b-contract-validation` · 状态：✅ 已验收
> 计划章节：[`../09-execution-plan-p3.md`](../../09-execution-plan-p3.md) §P3-2b
> 抽象规约：[`../adr/0003-event-metadata-window.md`](../../adr/0003-event-metadata-window.md) §2.1/§2.3 · [`../10-event-model-comparison.md`](../../10-event-model-comparison.md) §7.4.3
> 问题来源：[`../06-issue-mapping.md`](../../06-issue-mapping.md) §窗口期 additive

## 任务摘要
兑现 10 §7.4.3「P3 起用 ArchUnit + 运行期启动扫描」校验对外发布事件（`@Published(delivery≠LOCAL)`）的契约稳定性：①字段类型不得引用聚合/领域内部类型；②必带 `@RegisteredEvent`（schemaVersion 锚点）；③`delivery≠LOCAL` 必有非空 `@Published.topic`（不回退 @Subscribe/类名）。ArchUnit 规则落 `orion-test-support-core` 导出可复用 `ArchRule` 供外部业务仓自接入；启动扫描器 `PublishedEventContractValidator` 落 `orion-spring-boot-starter-core`，`SmartInitializingSingleton` 触发 fail-fast，扫描范围回退 `AutoConfigurationPackages`。legacy `IntegrationEvent`（无 `@Published`）走 `getTopic()` 兼容路径是显式例外，不判违规。

## 实现摘要
主 commit：`23700d3 feat(event): P3-2b 对外事件契约校验 ArchUnit + 启动扫描`

### 1. orion-bom：archunit 核心库 dependencyManagement
| 文件 | 变更 |
| --- | --- |
| `orion-bom/pom.xml` | 新增 `com.tngtech.archunit:archunit:1.4.0` dependencyManagement（与 `archunit-junit5` 同版本对齐） |

### 2. orion-test-support-core：可复用 ArchRule 导出
| 文件 | 变更 |
| --- | --- |
| `orion-test-support-core/pom.xml` | 新增 `archunit`（核心库，compile scope——ArchRule 暴露在 main API） |
| `orion-test-support-core/.../test/arch/PublishedEventContractRules.java`（新） | 导出 3 条可复用 `ArchRule`：`PUBLISHED_NON_LOCAL_MUST_HAVE_NON_BLANK_TOPIC`（①）、`PUBLISHED_NON_LOCAL_MUST_HAVE_REGISTERED_EVENT`（②）、`PUBLISHED_NON_LOCAL_FIELDS_MUST_NOT_REFERENCE_DOMAIN_INTERNALS`（③）。自定义 `ArchCondition<JavaClass>` 反射读 `@Published` 注解属性（`delivery()`/`topic()`）；字段规则用 `noFields().that().areDeclaredInClassesThat().areAnnotatedWith(Published.class).should().haveRawType("..domain..").orShould().haveRawType("com.orion.api.domain.AggregateRoot")` |

### 3. orion-spring-boot-starter-core：启动校验器
| 文件 | 变更 |
| --- | --- |
| `orion-spring-boot-starter-core/.../PublishedEventContractValidator.java`（新） | `SmartInitializingSingleton` 启动期扫描 `@Published` 事件，校验三条规则，违例 fail-fast（`IllegalStateException`）。扫描范围：`scan-packages` 非空用之，空则回退 `AutoConfigurationPackages`（反射调用，复刻 `OrionHandlerBeanDefinitionRegistrar`），两者皆缺降级 no-op。LOCAL 事件豁免。字段检查：`AggregateRoot` 子类型 / JPA `@Entity`（按名反射，避免硬依赖 `jakarta.persistence`）/ `*.domain.*` 包 |
| `orion-spring-boot-starter-core/.../EventTypeRegistryConfig.java` | 新增 `@Bean @ConditionalOnMissingBean PublishedEventContractValidator`（与 `RegisteredEventRegistrar` 同模块，共用 `scan-packages` 属性，解耦注册语义） |

### 4. IT：ArchUnit 规则 + 启动校验器
| 文件 | 变更 |
| --- | --- |
| `orion-integration-test/.../it/arch/PublishedEventContractRulesTest.java`（新） | 验收①②⑦：复用 `PublishedEventContractRules`（验收⑦可复用性），合成 fixture（`importClasses`）验证 3 条规则违例失败/合规通过 |
| `orion-integration-test/.../it/event/PublishedEventContractValidatorIT.java`（新） | 验收②③④⑤：启动校验器装配 + `AutoConfigurationPackages` 回退不漏扫 + LOCAL 豁免 + `scan-packages` 指向违例包 fail-fast + 不改发布模型 |

## 验收清单（来自 09-execution-plan-p3.md §P3-2b）

| 验收项 | 状态 | 验证测试 |
| --- | --- | --- |
| ① `@Published(DISTRIBUTED)` 事件字段引用聚合/领域内部类型 → ArchUnit + 启动扫描报错 | ✅ | `PublishedEventContractRulesTest#distributedFieldReferencesAggregateRootFailsRule` + `#distributedFieldReferencesAggregateRootSubtypeFailsRule`（Order extends AggregateRoot）+ `#distributedFieldReferencesRootDomainPackageFailsRule`（OrderId in com.orion.example.domain）（ArchUnit 构建期，review followup 补子类型 + root-domain）；`PublishedEventContractValidator` `isDomainInternal` 校验（启动期反射，review followup 补 `endsWith(".domain")`） |
| ② `@Published(≠LOCAL)` 缺 `@RegisteredEvent` 或 `@Published.topic` 空 → ArchUnit 构建期失败 + 启动 fail-fast | ✅ | `PublishedEventContractRulesTest#distributedMissingTopicFailsRule` + `#distributedBlankTopicFailsRule` + `#distributedMissingRegisteredEventFailsRule`（ArchUnit）；`PublishedEventContractValidatorIT#scanPackagesWithViolationsFailsStartup` + `#autoConfigurationPackagesFallbackScansViolationsAndFails`（启动 fail-fast，review followup 补 AutoConfigurationPackage 回退） |
| ③ `scan-packages` 为空的默认 Spring Boot 应用，启动校验器回退 `AutoConfigurationPackages` 仍扫到应用内 `@Published` 事件 | ✅ | `PublishedEventContractValidatorIT#autoConfigurationPackagesFallbackScansCleanPackage`（`@AutoConfigurationPackage` 注册应用主包，回退扫描启动成功）；`#autoConfigurationPackagesFallbackScansViolationsAndFails`（回退扫描扫到违例 fail-fast——真正验证回退生效，review followup） |
| ④ 纯 `LOCAL`（零元数据）事件不受校验约束（窗口期零配置体验不破坏） | ✅ | `PublishedEventContractRulesTest#localMissingTopicPassesRule` + `#localFieldReferencesAggregateRootPassesRule`（ArchUnit LOCAL 豁免，review followup 补字段豁免）；`PublishedEventContractValidatorIT#localEventsNotConstrained`（启动校验器 LOCAL 豁免） |
| ⑤ 校验仅作用声明期/启动期，不改发布模型（IT 回归） | ✅ | `PublishedEventContractValidatorIT#validationDoesNotModifyPublishModel`；`RedisStreamFidelityIT` 回归（legacy core.@Subscribe 行为不变）；P3-2a IT 回归（`@Published` 发布路径行为不变） |
| ⑥ 并入 P0-9 + P2-9 套件连跑 5 次零 flaky | ✅ | 本任务新增测试均纯逻辑/ApplicationContextRunner slice（无 Testcontainers flaky 因素），连跑 5 次零失败（见测试结果） |
| ⑦ `orion-test-support-core` 导出的可复用 `ArchRule` 能被外部模块 import 守护自身 `@Published` 事件 | ✅ | `PublishedEventContractRulesTest` 直接 import `com.orion.test.arch.PublishedEventContractRules` 并 `.check(IMPORTER.importClasses(...))`——证明可复用性（验收⑦在 IT 中用 example/IT 事件验证可复用性） |

## 测试结果

| 测试套件 | 类型 | 数量 | 状态 |
| --- | --- | --- | --- |
| `PublishedEventContractRulesTest`（ArchUnit 规则对拍，验收①②⑦，review followup 补 AggregateRoot 子类型 / root-domain / LOCAL 豁免） | ArchUnit | 10 | ✅ |
| `PublishedEventContractValidatorIT`（启动校验器，验收②③④⑤，review followup 补 AutoConfigurationPackage 回退验证） | ApplicationContextRunner slice | 6 | ✅ |
| `CoreModulesBoundaryTest`（event-core + api 纯度 ArchUnit 回归） | ArchUnit | 3 | ✅ |
| `ShimInterfaceCompatTest`（TopicRegistryCompat 等回归） | ArchUnit | 9 | ✅ |
| `MetadataResolverTest`（P3-2a 回归） | JUnit5 单测 | 10 | ✅ |
| `TopicResolverTest`（P3-1b/2a 回归） | JUnit5 单测 | 11 | ✅ |
| `PublishedTopicPublishIT`（P3-2a 回归） | Testcontainers Redis IT | 2 | ✅ |
| `PublishedMissingTopicFailFastIT`（P3-2a 回归） | Testcontainers Redis IT | 2 | ✅ |
| `RedisEventBusTopicResolverStandaloneIT`（P3-1b 回归） | Testcontainers Redis IT | 2 | ✅ |
| `RedisStreamFidelityIT`（P0-7 回归） | Testcontainers Redis IT | 2 | ✅ |
| `TopicResolverWiringTest`（starter-core adapter slice 回归） | ApplicationContextRunner slice | 2 | ✅ |

`mvn -DskipTests install` 全模块 reactor 编译 OK。连跑 5 次零 flaky（slice + 单测，无 Testcontainers 因素）。

## 已知遗留
1. **APT（`orion-compiler`）编译期即时校验** — 维持 2.1+（10 §7.4.3 / 08），本期只做 ArchUnit + 启动扫描。**触发清理**：2.1+。
2. **`PublishedEventContractValidator` 扫描范围与 `RegisteredEventRegistrar` 解耦但共用属性** — 两者都读 `orion.event.scan-packages`，但注册器空=不扫描、校验器空=回退 `AutoConfigurationPackages`。语义差异已在 javadoc 写清。**触发清理**：无需，设计如此。

## 设计偏差记录

| 计划描述 | 实际实现 | 原因 |
| --- | --- | --- |
| ArchUnit 规则落 `orion-integration-test` | 规则落 `orion-test-support-core` 导出（`PublishedEventContractRules`），`orion-integration-test` 复用 | 计划要求「导出可复用 `ArchRule` 供外部业务自接入」——规则必须在 `test-support-core` main API（compile scope），`orion-integration-test` 只做验证 |
| 启动校验器 `PublishedEventContractValidator` 落 `orion-spring-boot-starter-core` | 与计划一致 | 无偏差 |
| `scan-packages` 为空时回退 `AutoConfigurationPackages` | 反射调用 `AutoConfigurationPackages.has/get`（复刻 `OrionHandlerBeanDefinitionRegistrar`） | `orion-spring-boot-starter-core` 硬依赖 `spring-boot-autoconfigure` 会越界——反射避免编译依赖 |

## P1 / P2 review followup 修复对照

### P1-① 字段稳定性 ArchRule 没有真正覆盖 `*.domain..` / `AggregateRoot` 子类型

**反馈**：`PublishedEventContractRules.java:77` 的 `haveRawType("..domain..")` 是精确类名匹配，不是包通配；`haveRawType("com.orion.api.domain.AggregateRoot")` 也只匹配字段类型正好是 `AggregateRoot`，不匹配 `Order extends AggregateRoot`。同时这条规则没有按 `delivery != LOCAL` 过滤。

**根因**：ArchUnit 的 `haveRawType(String)` 做精确类全名匹配，不做包通配；`haveRawType` 也不检查子类型关系。原规则用 `noFields().should().haveRawType(...)` 既不覆盖子类型也不过滤 delivery。

**修复**：改用自定义 `ArchCondition<JavaField>`——`field.getOwner().reflect().getAnnotation(Published.class)` 读声明类 `@Published.delivery()`，非 LOCAL 才检查 `field.getRawType()`：
- `AggregateRoot.class.isAssignableFrom(type.reflect())`——覆盖 `AggregateRoot` 接口 + 所有子类（含 `Order extends core.AggregateRoot`）。
- `pkg.endsWith(".domain") || pkg.contains(".domain.")`——覆盖 domain 根包 + 子包。
- JPA `@Entity` 按名反射检查。
LOCAL 事件直接 return（豁免）。

**验证**：`PublishedEventContractRulesTest` 补 4 用例——`#distributedFieldReferencesAggregateRootSubtypeFailsRule`（`Order` 字段）、`#distributedFieldReferencesRootDomainPackageFailsRule`（`OrderId` 字段）、`#localFieldReferencesAggregateRootPassesRule`（LOCAL 豁免）、原 `#distributedFieldReferencesAggregateRootFailsRule`（接口字段）。

### P1-② 启动校验漏掉 root domain package

**反馈**：`PublishedEventContractValidator.java:179` 的 `pkg.getName().contains(".domain.")` 命不中 `com.foo.domain` 这种正好在 domain 根包的类型。P3-2b 计划写的是 `*.domain..`，应覆盖 domain 包本身和子包。

**根因**：`contains(".domain.")` 要求 `.domain.` 后还有字符（如 `.domain.event`），不匹配 `.domain` 结尾的包名。

**修复**：改为 `pkgName.endsWith(".domain") || pkgName.contains(".domain.")`——`endsWith` 命中 `com.foo.domain`，`contains` 命中 `com.foo.domain.event`。

**验证**：`PublishedEventContractRulesTest#distributedFieldReferencesRootDomainPackageFailsRule` 用 `OrderId`（`com.orion.example.domain`，root domain 包）验证 ArchUnit 规则；启动校验器同一逻辑（`isDomainInternal`）。

### P2 `AutoConfigurationPackages` 回退未真正验证

**反馈**：`PublishedEventContractValidatorIT.java:37` 用普通 `@Configuration`，日志显示 `AutoConfigurationPackages` 不可用，启动校验降级 no-op，当前断言只证明 validator bean 装配成功，不证明默认 Spring Boot 应用能扫到 `@Published`。

**根因**：`@Configuration` 不触发 `AutoConfigurationPackages` 注册——只有 `@SpringBootApplication` 或 `@AutoConfigurationPackage` 才注册。原测试的 `TestApp` 是 `@Configuration`，校验器回退到 `AutoConfigurationPackages.has(...)` 返回 false → 降级 no-op。

**修复**：改用 `@AutoConfigurationPackage(basePackages = "...")` 注册应用主包：
- `CleanTestApp`（`@AutoConfigurationPackage(basePackages = "com.orion.it.fixture")`）——无 `@Published` 事件，回退扫描启动成功。
- `ViolationTestApp`（`@AutoConfigurationPackage(basePackages = "com.orion.it.event")`）——含违例 fixture，回退扫描 fail-fast（`IllegalStateException`）。真正验证「`AutoConfigurationPackages` 回退扫描生效」。

**验证**：`PublishedEventContractValidatorIT#autoConfigurationPackagesFallbackScansViolationsAndFails`——`AutoConfigurationPackage` 注册 `com.orion.it.event`，校验器回退扫描扫到违例 → fail-fast（而非降级 no-op）。

## Refs
- 主 commit：`23700d3 feat(event): P3-2b 对外事件契约校验 ArchUnit + 启动扫描`
- review followup commit：`4c6c2de fix(event): P3-2b review followup — 字段 ArchCondition 修正 + root-domain 包覆盖 + AutoConfigurationPackage 回退验证`
- 上游任务：P3-2a（`@Published` + `MetadataResolver`）、P3-1b（`TopicResolver`）、P2-4（`@RegisteredEvent` / `RegisteredEventRegistrar` 扫描范式）、P3-0（ADR-0003 立）
- ADR-0003 §2.1（默认值红线 + legacy 例外）+ §2.3（schemaVersion 锚点 = `@RegisteredEvent.version`）
- 10 §7.4.3（编译期防护等价补偿：ArchUnit + 启动扫描）
- 08（APT 2.1+ 远景）

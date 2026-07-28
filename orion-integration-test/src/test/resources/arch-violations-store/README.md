# ArchUnit Violation Store — Baseline 审计记录

> **本文件仅人读，不参与 CI 校验。**
> 权威来源是 ArchUnit 自动生成的 `arch-violations-store/` 下的 freeze 记录。
> 手工编辑本 README 不会影响 CI 结果；但 freeze 记录文件**禁止手工编辑**。

## 当前 Baseline 违规摘要（P1-5 后）

orion-core 模块存在以下外部基础设施依赖，已由 `ModuleBoundaryTest` 的 `FreezingArchRule` 冻结为 baseline：

| # | 违规包 | 来源 | 清理任务 | 状态 |
| --- | --- | --- | --- | --- |
| 1 | `org.springframework.data.*` | `spring-data-commons` | 后续 `orion-persistence-jpa` | ⏳ 未消除 |
| 2 | `jakarta.persistence.*` | `jakarta.persistence-api` | 后续 `orion-persistence-jpa` | ⏳ 未消除 |
| 3 | ~~`com.querydsl.*`~~ | ~~`querydsl-core` + `querydsl-jpa`~~ | P1-5 抽出 `orion-query-jpa` | ✅ 已消除（P1-5 refreeze，store 由 93→6 行） |

> **注**：`org.springframework.*` (`spring-context`) 当前**不**在 baseline 违规列表中——它将在 P1-2（移除 `@Service` 元注解）+ P1-3（抽出 `orion-event-core` / `orion-outbox-core` / `orion-lock-core`）阶段清理；随后 P1-9 收口时将 `spring-context` 加入 orion-core 硬性 banned 列表。

## SR-3b 包循环收口

`PackageCycleTest` 现在直接执行 `slices().matching("com.orion.(*)..").should().beFreeOfCycles()`；
不再使用 `FreezingArchRule`。SR-3b 删除 `core.outbox` 的兼容壳后，曾经的
`core → outbox → core` 循环已不存在。

为保持 ArchUnit store 的生成历史可审计，收口时曾按官方流程临时开启 `freeze.refreeze` 并运行
`PackageCycleTest`。ArchUnit 因而保留了 `stored.rules` 中的旧 key，同时把对应 UUID 文件写为空。
该记录已不被直接规则读取；不要手工删除或编辑它。

## Refreeze 操作指南

消除仍由 `ModuleBoundaryTest` 冻结的一项 baseline 违规后（如 P1-5 移除 `querydsl-jpa`），在本地执行：

```bash
# 临时把 archunit.properties 中 freeze.refreeze 改为 true
mvn -pl orion-integration-test -am test \
    -Dtest=ModuleBoundaryTest
# 随即把 archunit.properties 改回 false
```

ArchUnit 会重新扫描 orion-core，仅保留仍存在的违规。提交生成的 store 变更 + 同步更新本文档的违规表格。

## CI 行为

- `freeze.refreeze` 在 CI 上**默认关闭**——仅本地清理任务时短暂启用。
- 日常 PR：已有违规不阻塞 CI（通过 WARN 日志列出），**新增违规**直接失败。
- `PackageCycleTest` 已在 SR-3b 收口为直接规则，任何新增包循环直接失败。

## 相关文件

- 规则定义：`orion-integration-test/src/test/java/com/orion/it/arch/ArchitectureRules.java`
- 基线测试：`orion-integration-test/src/test/java/com/orion/it/arch/ModuleBoundaryTest.java`
- ArchUnit 配置：`orion-integration-test/src/test/resources/archunit.properties`

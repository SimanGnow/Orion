# SR-4d 主线收口设计

> 状态：已批准（2026-07-30）<br>
> 分支：`refactor/2x-sr4d-final-deprecation-retirement`<br>
> 授权：用户已批准先完成 SR-4d 主线收口，再进入下一阶段能力设计。

## 目标

将 SR-4d 的已验收实现与 `main` 上已关闭的 SR-4b-b 冻结稳定性门禁合流，使 2.x 壳退役计划、验收索引和 SR-4d 验收记录表达同一当前事实。

本次只收口文档、验收索引和 Git 主线；不修改运行时代码、POM、测试、数据库 schema 或既有测试证据。

## 已确认事实

- SR-4b-b 的权威验收记录位于 `main` 的 `c5a11ac`：它在冻结源码
  `f3d3277e8689fd348749c3f779846d805fce30bc` 上以相同环境和命令完成 5/5；每次
  Surefire/Failsafe XML 为 `541 / 0 / 0 / 0`。
- SR-4d 的源代码验收候选为 `9ea44c9`，全 Reactor 结果为
  `544 / 0 / 0 / 0`；它是后续破坏性删除后的不同源码候选。
- 两条分支的共同祖先为 `631f97a`。因此直接把 SR-4d 分支合入 `main` 会留下或重新引入
  “SR-4b-b 等待执行”这一过期状态，必须先合并 `main` 的验收续记并消除矛盾。

## 裁决

1. 在原 SR-4d 分支合并 `main`，不 rebase、不改写 `631f97a` 以前的证据、不删除任一验收历史。
2. `acceptance/2x-sr4b-a-terminal-manifest-baseline.md` 是 SR-4b-b 5/5 的权威测量记录；
   `acceptance/README.md` 是当前任务状态的权威索引。
3. `09-execution-plan-2.x-shim-retirement.md` 的当前状态改为“已验收”，并同时列出
   SR-4b-b 和 SR-4d；其历史任务描述与修订记录继续保留。
4. SR-4d 的一次 `544 / 0 / 0 / 0` 结果绝不充当 SR-4b-b 的证明。当前表述必须同时说明：
   SR-4b-b 已独立完成，而两种计数仍不可互相替代。
5. 在 SR-4d 原验收文件末尾追加 P2 follow-up，而不是修改其 2026-07-29 的历史边界说明。

## 文档传播边界

| 角色 | 文件 | 处理 |
| --- | --- | --- |
| 当前执行状态 | `document/project-refactor-plan/09-execution-plan-2.x-shim-retirement.md` | 合并 SR-4b-b 证据后把状态及 SR-4b-a/b/SR-4d 条目统一为已验收。 |
| 当前索引与跨任务结论 | `document/project-refactor-plan/acceptance/README.md` | 同时保留 SR-4b-b 和 SR-4d 行，关闭遗留 0，并说明两类证据的独立性。 |
| SR-4b-b 测量权威 | `document/project-refactor-plan/acceptance/2x-sr4b-a-terminal-manifest-baseline.md` | 从 `main` 合入；不重跑、不改写五轮测量。 |
| SR-4d 历史验收 | `document/project-refactor-plan/acceptance/2x-sr4d-final-deprecation-retirement.md` | 追加 P2 follow-up，明确当前已由独立 SR-4b-b 证据关闭。 |
| 已批准的 SR-4d 设计与实施计划 | `docs/superpowers/specs/2026-07-29-sr-4d-final-deprecation-retirement-design.md`、`docs/superpowers/plans/2026-07-29-sr-4d-final-deprecation-retirement.md` | 保持为 2026-07-29 的历史输入；本设计和 SR-4d follow-up 是其后续状态说明。 |

## 非目标与验证

不重新执行 SR-4b-b 的五轮 Reactor 门禁，也不以 SR-4d 的一次 544 测试替代它。对本次文档整改，前后状态扫描、合并后的精确一致性检查、`git diff --check`、链接/状态复核以及 Standards/Spec 双轴复审构成直接证据。

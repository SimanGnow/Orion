# U7 终态守卫、Fidelity 与性能门设计

> 状态：**已批准（2026-08-21，方案 A；四部分均已逐段批准）**
> 基线：`main` = `3ba0e06`；U0～U6 已验收，U6 事务重点重验收为全 Reactor JDK 21
> `545 / 0 / 0 / 0`
> 权威裁决：[ADR-0008](../../../document/project-refactor-plan/adr/0008-unified-event-model-and-bus.md)
> 执行范围：[09-execution-plan-2.x-unified-bus.md §U7](../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md)
> 上位设计：[U4 中性消费与 receipt](./2026-08-01-u4-neutral-consumption-receipts-design.md)、
> [U6 LOCAL_FIRST 安全开闸](./2026-08-12-u6-local-first-safe-activation-design.md)

## 1. 目标

U7 冻结 Orion 2.3 统一事件总线终态，并完成三类收口：

1. 抽取 Redis/Kafka 共同依赖的 Gson codec 与 canonical receive decoder，删除 adapter 内的重复实现；
2. 冻结公共 API 与退役集合，补齐双 adapter Fidelity、receipt/事务、启动 capability 终态矩阵；
3. 建立 canonical receive 性能基线，证明共享实现没有不可接受的回退，并在常规路径消除 payload
   的字符串往返与第二次 JSON 解析。

U7 是 2.3 U 线的最后一个工程阶段。只有代码、真容器矩阵、性能门、全 Reactor、双轴复审和派生文档全部
闭合后，执行计划才可从“U7 待执行”更新为“U0～U7 已完成”。

## 2. Gate 0 审计结论

### 2.1 当前重复与热点

- Redis 与 Kafka 的 `GsonEventJsonCodec` 除包名和注释外实现完全相同。
- `RedisReceivedEventDeserializer` 与 `KafkaReceivedEventDeserializer` 重复 canonical 根对象解析、字段提取、
  payload 校验、`decodeToLatest` 调用和 `DomainEvent` 类型检查；仅 broker metadata 校验和位点派生不同。
- 两条路径均先 `JsonParser.parseString` 得到 payload tree，再执行 `payload.toString()`，随后由 codec 再解析一次。
  常规无升级路径因此存在一次 O(payload) String 分配和一次多余 JSON parse。

### 2.2 遗留重新判定

- acceptance 遗留 #10 仍有效，由 U7 收口。
- 遗留 #11 所述 Redis legacy decoder 已在 U5 物理删除；U7 只同步销账，不恢复 legacy 路径。
- 遗留 #12 所述四类 adapter codec fake 已随 U5 删除；当前统一测试替身是
  `orion-test-support-core` 的 `FakeEventJsonCodec`。U7 只同步销账，不再新增测试替身抽象。
- GA-1/K6 的三个旧 `*Benchmark` 类已由 U5 随 Integration 家族删除，Maven benchmark profile 仍在。
  U7 新建 canonical receive 专用 benchmark，不恢复已退役的 Integration fixture。

### 2.3 Gate 0 基线

U7 设计前在 JDK 21 上运行 receive shape、codec、wire parity 和终态退役守卫，结果为
`29 / 0 / 0 / 0`。本结果只冻结设计入口，不替代 U7 实施后的聚焦、真容器与全 Reactor 验收。

## 3. 方案裁决

### 3.1 采用方案 A：共享 Gson 模块

新增内部模块 `orion-event-codec-gson`，同时收敛内置 `GsonEventJsonCodec` 与 canonical receive decoder。
Redis/Kafka adapter 依赖该模块，只保留 broker-specific 校验和位点派生。

采用该方案的原因：

- 两类重复来自同一个 Gson tree 与同一个 canonical wire contract，属于稳定的共同机制，而非 broker 特性；
- 只有 codec 与 parser 位于同一模块，内置实现才能直接消费 `JsonElement`，在不污染纯 Java SPI 的前提下
  消除常规路径的第二次解析；
- adapter 不再各自维护 Gson 配置、升级接线和公共失败语义，后续演进只有一个修改点。

### 3.2 未采用方案

- **仅抽取 receive parser：**改动较小，但保留两份完全相同的 Gson codec，且 String-only SPI 仍迫使 payload
  往返；不能完成 U7 的重复与性能收口。
- **把 Gson 下沉到 `orion-event-core`：**模块更少，但破坏 event-core 零 JSON 库边界，并把具体序列化技术
  变成核心依赖；与 U4、P2-8 的既有裁决冲突。

## 4. 模块与组件边界

### 4.1 `orion-event-codec-gson`

新模块的直接依赖只允许：

- `orion-api`；
- `orion-event-core`；
- `com.google.code.gson:gson`；
- 测试范围的 JUnit 与 AssertJ。

禁止 Spring、Redis、Kafka、JPA、Mongo、Outbox 和 starter 依赖。root reactor、Orion BOM、Maven
dependency allow-list、模块循环守卫和架构文档同步登记该模块。

生产 package 固定为 `com.orion.event.codec.gson`，模块承载五个单一职责单元：

1. **`com.orion.event.codec.gson.GsonEventJsonCodec`：**`EventJsonCodec` 的唯一内置 Gson 实现，保留
   `GsonEventJsonCodec()` 与 `GsonEventJsonCodec(EventUpgraderFactory, EventTypeRegistry)` 两个构造器。
2. **package-private `TreeEventJsonCodec`：**只声明
   `Object decodeToLatest(JsonElement payload, String eventType, int fromVersion)`；不进入 event-core SPI。
3. **`com.orion.event.codec.gson.CanonicalReceivedEventDecoder`：**构造器为
   `CanonicalReceivedEventDecoder(EventJsonCodec)`，公开两阶段 `parse(String)` / `decode(ParsedCanonicalEvent)`。
4. **`ParsedCanonicalEvent` / `CanonicalReceivedEvent`：**前者保存已校验的路由 metadata、私有 payload tree
   和未校验的 origin raw tree，后者保存完整 metadata 与 typed `DomainEvent`。`ParsedCanonicalEvent` 只公开
   broker 校验所需的 topic/partitionKey 等已校验 metadata accessor，不公开任何 Gson tree。
5. **`CanonicalPayloadDecodingException`：**内部实现异常，固定承载 typed decode 上下文和原始 cause。

decoder、两个结果类型、实现异常以及 Gson 实现因跨 Maven 模块协作需要 Java `public` 可见性，但属于 Orion
内部实现面，不是新的用户扩展 SPI。`TreeEventJsonCodec` 保持 package-private；Spring 代理或外部 wrapper
无法/无需实现它，decoder 遇到非该接口实例时使用 String fallback。U7 的受支持扩展点仍只有
`orion-event-core` 中的 `EventJsonCodec`。

### 4.2 Redis/Kafka adapter

保留 `RedisReceivedEventDeserializer` 与 `KafkaReceivedEventDeserializer` facade 及其现有构造器
`(EventJsonCodec, <adapter properties>)`，避免 listener、recovery 和自动配置承担 wire 解析。facade 仅负责：

- 构造共享 decoder，并调用 `parse`；
- Redis：校验 `properties.buildStreamKey(topic)` 与实际 stream key；
- Kafka：剥离配置前缀后校验 logical topic，并校验 record key 与 partitionKey；
- metadata 匹配后调用 `decode`；
- 派生 Redis/Kafka `BrokerPosition`；
- 把共享结果组装成 `ReceivedEventEnvelope`。

adapter POM 删除 Gson 直接依赖，改为依赖 `orion-event-codec-gson`。adapter 源码不得再出现
`JsonParser`、canonical `requiredText/optionalText` helper 或 adapter-specific `GsonEventJsonCodec`。

## 5. 兼容与删除策略

- `EventJsonCodec` 的方法签名不变；不向 `orion-event-core` 暴露 `JsonElement` 或 Gson 类型。
- Spring 自动配置仍按 `EventJsonCodec` 类型提供 `@ConditionalOnMissingBean` 默认 bean；用户自定义 codec
  的覆盖能力不变。
- 删除以下 adapter-specific 实现 FQN，不保留 shim 或 `@Deprecated`：
  - `com.orion.eventbus.redis.codec.GsonEventJsonCodec`；
  - `com.orion.eventbus.kafka.codec.GsonEventJsonCodec`。
- 默认自动配置用户无需迁移；按接口注入的用户继续注入 `EventJsonCodec`。直接实例化旧实现的 2.2 用户必须
  删除实现类依赖并优先改为注入 `EventJsonCodec`；只有非 Spring 工具/测试确需手工实例化内置实现时，才改用
  `com.orion.event.codec.gson.GsonEventJsonCodec`，并显式添加同 Orion 版本的
  `com.orion:orion-event-codec-gson` artifact 依赖（版本由 Orion BOM 管理）。该新 FQN 是内部默认实现位置，
  不承诺成为长期扩展 SPI。
- 两个 receive deserializer facade 的 FQN 和构造契约保持，listener/recovery 的运行入口不变。
- wire JSON 字段、字段名、时间格式、Gson 配置、数据库 schema、Flyway、Outbox 状态机、receipt key、事务边界、
  delivery 规划与 ACK/offset 语义均不改变。
- 额外 JSON 根字段继续忽略，维持向前兼容。
- 本阶段不调整 Maven 项目版本号；2.3 的发布版本切换不由 U7 parser/fidelity 任务隐式承担。

## 6. 解码数据流

### 6.1 公共路径

1. adapter 提供原始 body 和 broker metadata。
2. `CanonicalReceivedEventDecoder.parse` 只调用一次 `JsonParser.parseString(body)`，按固定顺序读取并校验
   `eventId`、`timestamp`、`eventType`、`schemaVersion`、`topic`、`partitionKey` 和 `payload` 的结构；
   `originConsumerId` 只保存 raw tree、暂不校验。parse 返回 `ParsedCanonicalEvent`，不调用 codec/upgrader。
3. adapter 用 parsed topic/partitionKey 校验 broker metadata。mismatch 立即失败，不执行 codec/upgrader。
4. metadata 匹配后，adapter 调用 `CanonicalReceivedEventDecoder.decode(parsed)` 解码 payload，并要求结果实现
   `DomainEvent`；typed decode 成功后才校验 origin 缺失/null/非空 string 规则，得到 `CanonicalReceivedEvent`。
5. adapter 派生 `BrokerPosition` 并组装 `ReceivedEventEnvelope`。
6. envelope 进入既有 `ReceivedEventConsumer`，后续 handler、receipt、事务和 ACK/offset 链不变。

该两阶段顺序严格保留当前“必填 metadata/payload shape -> broker metadata -> typed decode/DomainEvent 检查 ->
originConsumerId”的错误优先级。测试必须覆盖“metadata mismatch + 未知 typed payload”“typed decode 失败 +
非法 origin”“payload shape 非法 + metadata mismatch”，证明前序错误优先且不提前执行后序 codec/origin 校验。

### 6.2 内置 tree decode

`GsonEventJsonCodec` 实现 package-private `TreeEventJsonCodec`。`CanonicalReceivedEventDecoder.decode` 以
`codec instanceof TreeEventJsonCodec` 识别内置能力；Spring 默认 bean 直接命中，外部 codec、wrapper 或只实现
`EventJsonCodec` 的代理走 String fallback。tree decode 的目标类型算法固定为：

- registry 缺失时，tree codec 与当前 String 方法一致，先抛出包含 eventType 的 `IllegalStateException`；
  `CanonicalReceivedEventDecoder` 在公共 typed decode 边界将该原始异常包装为
  `CanonicalPayloadDecodingException`，并把原 `IllegalStateException` 保留为 cause；
- `targetVersion = registry.latestVersion(eventType).orElse(fromVersion)`；FQCN fallback 因 latestVersion 为空，
  使用 stored `fromVersion`；
- `targetVersion <= fromVersion` 时调用 `registry.resolve(eventType, targetVersion)`，再直接
  `Gson.fromJson(JsonElement, type)`；不产生 payload String，不做第二次 parse；该分支刻意保持现有
  `resolveForRead` 在 latestVersion 不大于 storedVersion 时的目标选择；
- `targetVersion > fromVersion` 时把 tree 序列化一次，调用
  `registry.resolveForRead(eventType, fromVersion, json)` 执行完整升级/缺环语义，再解析其结果；
- `decodeWithUpgrade(String,...)` 与 `decodeToLatest(String,...)` 作为 codec SPI 的现有实现、异常与结果保持不变；
  只有经 `CanonicalReceivedEventDecoder` 调用时，typed decode 异常才按 §7.1 的公共接收契约统一包装。

现有 `EventUpgrader` 契约仍以 String 为输入输出，因此升级路径保留一次 tree-to-String 和升级结果 parse。
U7 不扩大范围修改 `EventUpgrader` SPI。

若注入的是用户自定义 `EventJsonCodec`，decoder 自动回退 `payload.toString()` +
`EventJsonCodec.decodeToLatest(String,...)`。这条兼容路径不承诺单次解析，但必须与改造前行为等价。

## 7. 校验与失败语义

### 7.1 公共字段与异常表

结构错误统一抛 `IllegalArgumentException`。typed payload 失败统一包装为内部实现异常
`CanonicalPayloadDecodingException extends IllegalArgumentException`；其构造器接收 message 与原始 cause。
精确契约如下：

| 情况 | 异常 / message | cause |
| --- | --- | --- |
| body null/blank | `IllegalArgumentException: canonical envelope must not be blank` | 无 |
| 非法 JSON | `IllegalArgumentException: canonical envelope must be valid JSON` | 原 `JsonParseException` |
| 根节点非对象 | `IllegalArgumentException: canonical envelope must be a JSON object` | 无 |
| eventId/eventType/topic/partitionKey 缺失、null、非 string 或 blank | `IllegalArgumentException: <field> must be a non-blank JSON string` | 无 |
| timestamp 缺失/null/非 string/blank | `IllegalArgumentException: timestamp must be a non-blank JSON string` | 无 |
| timestamp 非 ISO-8601 instant | `IllegalArgumentException: timestamp must be an ISO-8601 instant` | 原 `DateTimeParseException` |
| schemaVersion 缺失/null/非 number/非正/超出 int/非精确整数 | `IllegalArgumentException: schemaVersion must be a positive 32-bit integer` | 数值转换失败时保留 `NumberFormatException`/`ArithmeticException`，纯类型/非正错误无 cause |
| payload 缺失/null/非 object | `IllegalArgumentException: payload must be a JSON object` | 无 |
| registry/upgrade/Gson/custom codec 失败 | `CanonicalPayloadDecodingException: canonical payload decode failed: eventType=<type>, schemaVersion=<n>` | 原异常实例 |
| typed 结果非 DomainEvent | `IllegalArgumentException: canonical payload must decode to DomainEvent: eventType=<type>, schemaVersion=<n>` | 无 |
| typed decode 成功后，originConsumerId 存在但非 string 或 blank | `IllegalArgumentException: originConsumerId must be a non-blank JSON string when present` | 无 |

schemaVersion 先要求 `JsonPrimitive.isNumber()`，再用该 JSON number 的十进制文本构造 `BigDecimal` 并执行
`intValueExact()`，最后要求值大于零。因此 `1`、`1.0`、`1e0` 均接受；`"1"`、`true`、`1.5`、`0`、负数和
int 溢出均拒绝。Redis/Kafka 因共享同一 parse/decode 实现，对以上输入必须得到相同异常类、message 和 cause 类。

### 7.2 Broker metadata

- Redis stream key 与 canonical topic 不匹配时，在 handler、receipt 和 ACK 前失败；
- Kafka logical topic 或 record key 与 canonical topic/partitionKey 不匹配时，在 handler、receipt 和 offset commit 前失败；
- broker mismatch 保留 adapter-specific 消息，公共字段错误保持 adapter parity。

所有异常继续沿现有 listener/recovery/error handler 路径传播。U7 不新增 fallback，不把畸形 canonical 消息降级为
legacy，也不改变 Redis pending/DLQ 或 Kafka retry/DLT 行为。

## 8. 性能门

### 8.1 Harness

新增 `CanonicalReceiveDecodeBenchmark`，复用现有独立 `benchmark` Maven profile，不进入默认回归或全 Reactor
正确性计数。harness 直接调用两个 adapter facade，以覆盖共享 decoder 加 broker 校验/位点组装的真实热路径，
不启动 broker 容器，避免网络调度掩盖 JSON 成本。

benchmark 放在 `orion-integration-test`，不直接 import 任一 Gson 实现，而是从两个必填系统属性
`orion.benchmark.redis-codec-class` / `orion.benchmark.kafka-codec-class` 反射构造 `EventJsonCodec`。两个旧实现和
新实现均保留相同的 `(EventUpgraderFactory, EventTypeRegistry)` 构造器，因此 harness 源码在前后两次运行之间
必须字节不变。baseline 流程固定为：先提交仅含 harness/测试 profile 调整的 test-only commit，在尚未修改任何
生产文件的该 SHA 上采集 legacy 数值并把 SHA 与 harness blob hash 写入 validation ledger；candidate 在最终生产
代码 SHA 上用同一 harness blob 重跑。

fixture 固定为同一个 `@RegisteredEvent` v2 DomainEvent、同一个 v1->v2 upgrader（只补一个固定字符串字段）和
同一个 `DefaultEventTypeRegistry`/`EventUpgraderFactory` 图。1 KiB/16 KiB payload 由固定长度 ASCII 字段生成，
每组在计时外用与待测 codec 无关的固定 Gson fixture serializer 预生成 256 个不同 eventId 的 canonical body，
计时循环只轮转这些 String 并调用 deserialize，不包含 encode、fixture 构造或随机数成本。两次运行固定：

- JDK 21、同一机器、同一进程参数和同一 payload fixture；
- 1 KiB 与 16 KiB 两档 payload；
- 最新版本且无升级器的常规路径；
- `v1 -> v2` 有升级器路径；
- Redis 与 Kafka facade；
- JVM `-Xms512m -Xmx512m -XX:+AlwaysPreTouch`，Surefire 单 fork、禁并行；
- 每组 10 个 warmup batch + 9 个 measure batch；1 KiB 每 batch 10,000 次，16 KiB 每 batch 2,000 次；
- 每个 batch 用 `System.nanoTime()` 包围完整循环，先算该 batch ns/op，9 个值排序取第 5 个为 median；
- 输出 9 个 ns/op、median ns/op、由 median 换算的 ops/s、min/max 与
  `(max-min)/median*100%` 离散度。

baseline 属性分别指向两个旧 FQN；candidate 的两个属性都指向
`com.orion.event.codec.gson.GsonEventJsonCodec`。命令除 source SHA 和这两个属性值外完全相同，原始输出随
validation ledger 保存。回退比例固定为 `(candidateMedian - legacyMedian) / legacyMedian * 100%`，逐 adapter、
payload 档位和升级模式判断。

两次调用均使用以下模板；`<redis-codec-fqn>` / `<kafka-codec-fqn>` 只按 baseline/candidate 规则替换：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-integration-test -am -Pbenchmark \
  -Dtest=CanonicalReceiveDecodeBenchmark -Dsurefire.failIfNoSpecifiedTests=false \
  -DforkCount=1 -DreuseForks=true -Dparallel=none \
  -DargLine="-Xms512m -Xmx512m -XX:+AlwaysPreTouch" \
  -Dorion.benchmark.redis-codec-class=<redis-codec-fqn> \
  -Dorion.benchmark.kafka-codec-class=<kafka-codec-fqn> test
```

benchmark 首次 legacy 运行是测量基线，不记作 TDD RED，也不替代行为测试。

### 8.2 判定

- 常规路径候选 median 相对 legacy baseline 回退不得超过 15%；
- 有升级路径回退不得超过 20%；
- 任一 payload 档位或 adapter 超阈值，U7 必须继续优化并在同环境重测，不能仅以文档说明放行；
- 性能数值不进入默认 CI 硬绿线，避免机器调度造成假红；
- 最终验收必须记录命令、JDK、机器、fixture、轮次、legacy/candidate 数值、比例和结论。

正确性、异常 parity 和真容器 Fidelity 始终是硬门，性能 benchmark 不能替代它们。

## 9. TDD 策略

U7 的实现按以下可观察行为推进，每一步保留精确 RED/GREEN 命令、失败断言和结果：

1. 先在现有 `orion-integration-test` 新增 `U7TerminalStructureGuardTest`，基于文件/POM/字符串/反射分别声明
   “共享模块存在”“旧 codec FQN 消失”“adapter 无 Gson/root helper”。它不 import 新类型；当前三个方法各自产生
   业务断言 RED，并允许按方法单独运行，不能把尚未处理的另外两个 RED 当成当前 GREEN 的失败。
2. 先运行“共享模块存在”方法，用它驱动最小模块、唯一内置 `GsonEventJsonCodec`、reactor/BOM/allow-list；
   adapter 暂不迁移，现有回归仍绿。
3. 在新模块建立 decoder API skeleton 后新增 `CanonicalReceivedEventDecoderTest`，逐项得到合法输入、额外字段、
   每类畸形字段、升级、未知类型、非 DomainEvent、cause 保留和自定义 codec fallback 的断言 RED，再实现行为；
   adapter 仍使用旧路径，因此不会因未完成 decoder 破坏既有运行链。
4. 新增 adapter RED：Redis stream key、Kafka topic/key、两类 `BrokerPosition`、组合错误优先级和公共异常 parity；
   GREEN 时把 facade 迁到已通过单测的 shared decoder。
5. 最后运行结构守卫余下两个方法，以 RED 驱动删除旧 codec、adapter Gson 直接依赖与 root helper。此时 decoder
   和 adapter 行为均已 GREEN，不引入临时运行时断裂。
6. benchmark 首次运行只记 legacy baseline，不冒充 TDD RED。
7. 每项 GREEN 后只做局部重复清理并重跑同一测试集；聚焦全绿后运行真容器矩阵、性能候选值和完整 Reactor。

聚焦命令固定使用 JDK 21 与项目 Maven 本地仓库，按阶段把测试类追加到同一命令：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -q -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository \
  -pl orion-event-codec-gson,orion-event-bus-redis,orion-event-bus-kafka,orion-integration-test -am \
  -Dtest=U7TerminalStructureGuardTest,CanonicalReceivedEventDecoderTest,RedisReceivedEventDeserializerTest,KafkaReceivedEventDeserializerTest,CanonicalReceiveParityTest \
  -Dsurefire.failIfNoSpecifiedTests=false test
```

编译错误、Docker 不可用、依赖下载失败或测试工具错误不得记作 RED。旧实现已经存在的行为测试首次为绿时，记录为
回归基线；只有新共享边界/删除守卫和本次修复的行为使用真实 RED 作为 TDD 证据。

## 10. 验证矩阵

### 10.1 共享模块与 parity

- canonical 成功、未知额外字段、origin 缺失/null/合法值；
- 每个必填字段缺失、null、错误 JSON 类型和空白值；
- timestamp、schemaVersion 边界；
- payload 非对象、未知 eventType、升级成功、缺环、upgrader/Gson 失败、非 DomainEvent；其中 registry 缺失
  必须断言外层 `CanonicalPayloadDecodingException` 及其原始 `IllegalStateException` cause；
- 内置 tree path 和自定义 String fallback；
- relocated codec 与两份 legacy codec 的 `encode` wire byte parity，包括 HTML escaping、Instant 与 date format；
- Redis/Kafka 对相同公共输入返回等价结果或相同公共异常/cause。

### 10.2 Adapter 与架构

- Redis stream key mismatch、Kafka topic/key mismatch 和位置保真；
- `orion-event-core` 继续零 Gson；
- adapter 无 Gson 直接依赖、无 adapter-specific codec、无 canonical 根字段 helper；
- 共享模块不依赖 Spring、broker、JPA 或其他 adapter；
- Maven reactor 和 Java package 均无循环；
- 默认 codec bean 与用户自定义 `EventJsonCodec` 覆盖装配均通过。

### 10.3 终态 manifest

新增两个版本控制资源，由 `U7TerminalApiManifestGuardTest` 读取：

- `orion-integration-test/src/test/resources/u7/terminal-public-api.txt`：保存排序、去噪后的 `javap -public`
  签名。扫描范围固定为 `orion-api` 的 `com.orion.api.annotation.Published`、
  `com.orion.api.annotation.Subscribe`、`com.orion.api.event..`，以及 `orion-event-core` 的
  `com.orion.event.core.codec..`、`delivery..`、`domain..`、`metadata..`、`receive..`、`registry..`。
  `com.orion.event.codec.gson..` 明确不进入受支持 API manifest。
- `orion-integration-test/src/test/resources/u7/terminal-retired-types.txt`：使用两类独立、排序记录：
  `TYPE<TAB><FQN>` 与 `SOURCE<TAB><repo-relative-path>`。内容分别是现有
  `U5IntegrationRetirementGuardTest`、`EventBusRetirementGuardTest`、
  `DeprecatedManifestRetirementGuardTest` 三个 FQN 集与 source-path 集的并集，再追加两个旧 adapter codec 的
  TYPE/SOURCE。FQN 与 source 不强制一一配对；只有 source 或只有 FQN 的既有条目仍能无歧义表达。既有 guard
  继续保留；U7 guard 分别比较 TYPE/SOURCE 集合与三个既有集合，防止漏项漂移。

`terminal-public-api.txt` 必须从 clean `3ba0e06` 编译产物生成并在 test-only baseline commit 中冻结；U7 不修改
上述受支持 package 的公开签名，因此 candidate 必须逐行相同。manifest 资源首行记录 source SHA 与规范化规则，
guard 比较时忽略该注释行。

公共 API guard 对当前编译产物重跑同一 `javap -public` 规范化并逐行比较。删除 guard 要求：manifest source path
不存在、FQN 不可加载；剥离注释后扫描所有 `orion-*/src/main/java`、`src/main/resources` 与全部 `pom.xml`，精确
FQN 零命中。测试源码只允许集中 manifest guard 和对应既有 retirement guard 引用；历史 docs、已提交 acceptance
和 validation ledger 不纳入零命中扫描，以保留 append-only 证据。生产 `@Deprecated` 继续由现有 JDK parser
守卫扫描全部 `orion-*/src/main/java` 并要求空集合。

新 Gson 模块不成为新的公共扩展 SPI；`EventJsonCodec` 仍是唯一 codec 扩展面。

### 10.4 真容器 Fidelity

实施计划的第一项测试工作先在 validation ledger 建立“验收项 -> 既有测试方法 -> 缺口”表，逐项运行现有
U4/U6 用例确认可复用性；只有没有断言证据的单元格才新增测试。复用并补齐 `orion-integration-test` 的真实
MySQL/Redis/Kafka 测试，禁止用 mock 替代 broker 或数据库语义：

- LOCAL、DISTRIBUTED、LOCAL_FIRST；
- typed payload 与升级、topic/type/schema/partition/position 保真；
- 同 consumer 幂等、不同 consumer 各一次、并发首次消费唯一键仲裁；
- handler/repository 异常回滚、receipt 提交后 ACK/offset；
- 无 broker、无事务、target mismatch、缺 capability、broker-only LOCAL_FIRST handler fail-fast；
- Redis pending/recovery 与 Kafka retry/DLT 既有回归。

矩阵以“审计现有覆盖后只补缺口”为原则，不重复建立已经由 U4/U6 真容器用例证明的同义场景。

## 11. 文档、提交与完成判定

### 11.1 派生文档

实现完成后同步：

- `02-architecture.md` 的模块依赖与 receive 数据流；
- `03-abstractions.md` 的 codec/receive 终态；
- ADR-0008 的 U7 完成状态；
- 2.3 迁移指南的旧 codec FQN 删除、默认 bean 和自定义 codec 迁移说明；
- `09-execution-plan-2.x-unified-bus.md` 与 acceptance 索引；
- acceptance 遗留 #10～#12 的最终销账；
- 示例和配置中所有 adapter-specific codec 引用。

### 11.2 提交边界

- 设计规格单独提交；
- 生产代码、必要 POM、TDD 测试和守卫进入代码 commit；
- acceptance、性能报告、索引、架构、迁移、配置和示例对账进入独立文档 commit；
- review finding 使用追加 followup commit，不 amend 历史。

### 11.3 U7 完成门

U7 仅在以下条件全部满足时验收：

1. 本设计与后续实施计划无未决项，实现未越出批准范围；
2. 每项新增/修复行为有可复核的断言式 RED/GREEN，既有行为绿基线不伪装成 RED；
3. shared/adapter/manifest 聚焦测试全绿；
4. 真 MySQL/Redis/Kafka Fidelity、receipt、事务和启动矩阵全绿；
5. JDK 21 完整 Reactor `clean install` 为零 failure/error/skipped，并以 Surefire XML 汇总全模块计数；
6. 性能门全部通过并归档可复现数据；
7. Standards 与 Spec 双轴复审无 P0～P2；
8. acceptance 与全部派生文档提交，2.3 升级指南可由 2.2 用户逐项执行且无未归属遗留。

U6-S2、U6-S3 已登记的历史 TDD 偏差原样保留；U7 不改写或洗白历史证据。

完整 Reactor 固定命令为：

```bash
env JAVA_HOME=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn \
  PATH=/Users/simanone/.sdkman/candidates/java/21.0.9-amzn/bin:/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin \
  mvn -Dmaven.repo.local=/Users/simanone/Developer/Java/EAAS/.m2/repository clean install
```

使用默认 active Testcontainers profile，运行前记录 Docker 可用性与镜像版本。计数复用
`docs/superpowers/plans/2026-07-29-sr-4b-a-terminal-manifest-baseline.md` 的 JDK XML parser 口径：只递归 root POM
直接声明的 reactor 模块，读取本次命令之后生成的 `target/surefire-reports/TEST-*.xml` 与
`target/failsafe-reports/TEST-*.xml`，逐模块输出 suites/tests/failures/errors/skipped 和唯一 TOTAL；不得用
`orion-integration-test` 的单模块 Maven 汇总行代替全 Reactor 计数。

## 12. 非范围

- 不修改 `EventJsonCodec` 或 `EventUpgrader` 公共 SPI；
- 不引入 Jackson、JSON-B、JMH 或新的 benchmark 框架；
- 不修改 wire/schema/Flyway、Outbox/receipt 状态机、事务传播、delivery/顺序语义；
- 不恢复 Integration、EventBus、legacy decoder、converter、fallback 或 compatibility shim；
- 不新增严格 `LOCAL_THEN_DISTRIBUTED`、per-binding receipt identity 或 actuator listener health；
- 不借 U7 清理与 canonical receive 无关的测试、模块或文档存量；
- 不在 U7 隐式执行项目版本号切换或生产数据库迁移。

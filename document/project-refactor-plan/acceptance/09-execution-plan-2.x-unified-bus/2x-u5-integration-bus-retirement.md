# 2.3-U5 · Integration 事件族、双总线退役与兼容窗口收口验收

> 状态：**✅ 已交付；EventBus 兼容面转交 U6 关闭**
> 日期：2026-08-03  
> 分支：`refactor/2x-u5-integration-bus-retirement`  
> 主 commit：`3bc42ab refactor(event): U5 退役 EventBus 发布端口`
> 实施计划：[`../../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`](../../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md)

## 1. 交付结果

- 删除 API/core `IntegrationEvent`、`IntegrationEventData`、`GenericIntegrationEventData` 与
  `IntegrationHandler`；业务事件统一使用 `DomainEvent + @Published`。
- 生产发布统一使用 `DurableEventPublisher`；`EventBus` 不再是活跃发布端口，仅保留短期源码兼容 facade。
  删除双总线、InMemory manager/no-op bus 与双 fake。
- `EventBus` 接口、`EventBusConfig.eventBus()` bean、`EventPublisherListener` 两个旧构造器均标记
  `@Deprecated(forRemoval = true)`，共四处声明由 U6 关闭兼容窗口时删除。
- `EventBusImplementation` 重命名为 `com.orion.event.transport.EventTransport`，方法统一为
  `transportTarget()` / `send(OutboxDelivery)`；`TransportTargetMismatchException` 同包迁移。
- `FakeEventBus` 替换为 `FakeDurableEventPublisher`，按 `EventData` 批次记录发布调用。
- 新增 `EventDispatcher`，本地派发与 broker 发布分别消费统一 DomainEvent/OutboxDelivery 契约。
- Redis/Kafka 删除 legacy listener、decoder、received-data wrapper、type/topic resolver 与专属异常；
  canonical envelope 缺失必需字段时 fail-closed。
- 删除 Spring Integration handler/invoker、旧 committed event、TopicRegistry 与 Integration-only projection
  adapter；新增 `EventTopicRegistry`。
- JPA outbox、starter 装配、测试支持和 Kafka listener 均迁到统一事件模型。
- U5 Integration guard 覆盖源码文件、可加载 FQN、Kafka/Redis legacy 类型和生产 Java/POM 引用；不提供
  Integration shim。兼容窗口 guard 另外确保旧传输 FQN 已清零、活跃代码无 `EventBus` 引用且四处临时
  `@Deprecated(forRemoval = true)` 声明齐全。

## 2. 验证证据

```bash
mvn -q clean test-compile
mvn -q -pl orion-integration-test -am \
  -Dtest=U5IntegrationRetirementGuardTest,EventBusRetirementGuardTest,DeprecatedManifestRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -DargLine="-javaagent:/Users/simanone/.m2/repository/net/bytebuddy/byte-buddy-agent/1.15.4/byte-buddy-agent-1.15.4.jar" test
mvn -q \
  -DargLine="-javaagent:/Users/simanone/.m2/repository/net/bytebuddy/byte-buddy-agent/1.15.4/byte-buddy-agent-1.15.4.jar" test
```

结果：clean 全 Reactor test-compile 通过；U5 retirement guard **3 / 0 / 0 / 0**，EventBus 退役守卫
**6 / 0 / 0 / 0**，Deprecated 窗口白名单守卫 **9 / 0 / 0 / 0**；全 Reactor 测试
**487 / 0 / 0 / 0**（其中 `orion-integration-test` **265 / 0 / 0 / 0**）。显式 Byte Buddy agent
用于避免受限环境下 Mockito 自附加 agent 失败。

U5 之后仍需执行 U6 的 LOCAL_FIRST/receipt 约束和 U7 的终态 parser、性能及冻结 manifest 门禁。

## 3. U5/U6 兼容窗口收口批次

本批次的生产语义是 `DurableEventPublisher` 唯一发布端口；旧 `EventBus` 仅用于 U5/U6 期间的源码
兼容。U6 关闭窗口时必须删除以下兼容面，并重新执行零 Deprecated 守卫：

- `orion-event-core/.../com/orion/event/bus/EventBus.java`
- `EventBusConfig.eventBus()` bean
- `EventPublisherListener` 的 3 参数和 5 参数 `EventBus` 构造器

本批次还完成 `EventTransport` 包迁移与 `FakeDurableEventPublisher` 替换，防止新代码继续依赖已退役
的 `EventBusImplementation` 或 `FakeEventBus`。

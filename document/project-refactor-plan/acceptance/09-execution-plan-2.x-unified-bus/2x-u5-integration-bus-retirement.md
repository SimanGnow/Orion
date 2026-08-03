# 2.3-U5 · Integration 事件族与双总线退役验收

> 状态：**✅ 已交付**  
> 日期：2026-08-03  
> 分支：`refactor/2x-u5-integration-bus-retirement`  
> 实施计划：[`../../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md`](../../../../document/project-refactor-plan/09-execution-plan-2.x-unified-bus.md)

## 1. 交付结果

- 删除 API/core `IntegrationEvent`、`IntegrationEventData`、`GenericIntegrationEventData` 与
  `IntegrationHandler`；业务事件统一使用 `DomainEvent + @Published`。
- `EventBus` 收敛为单一 `publish(DomainEvent)`；删除双总线、InMemory manager/no-op bus 与双 fake。
- 新增 `EventDispatcher`，本地派发与 broker 发布分别消费统一 DomainEvent/OutboxDelivery 契约。
- Redis/Kafka 删除 legacy listener、decoder、received-data wrapper、type/topic resolver 与专属异常；
  canonical envelope 缺失必需字段时 fail-closed。
- 删除 Spring Integration handler/invoker、旧 committed event、TopicRegistry 与 Integration-only projection
  adapter；新增 `EventTopicRegistry`。
- JPA outbox、starter 装配、测试支持和 Kafka listener 均迁到统一事件模型。
- U5 guard 覆盖源码文件、可加载 FQN、Kafka/Redis legacy 类型和生产 Java/POM 引用；不提供 shim 或
  `@Deprecated` 兼容层。

## 2. 验证证据

```bash
mvn -q clean test-compile
mvn -q -pl orion-integration-test -am \
  -Dtest=U5IntegrationRetirementGuardTest \
  -Dsurefire.failIfNoSpecifiedTests=false \
  -DargLine="-javaagent:/Users/simanone/.m2/repository/net/bytebuddy/byte-buddy-agent/1.15.4/byte-buddy-agent-1.15.4.jar" test
mvn -q \
  -DargLine="-javaagent:/Users/simanone/.m2/repository/net/bytebuddy/byte-buddy-agent/1.15.4/byte-buddy-agent-1.15.4.jar" test
```

结果：clean 全 Reactor test-compile 通过；U5 retirement guard **3 / 0 / 0 / 0**；全 Reactor 测试
**479 / 0 / 0 / 0**（其中 `orion-integration-test` **259 / 0 / 0 / 0**）。显式 Byte Buddy agent
用于避免受限环境下 Mockito 自附加 agent 失败。

U5 之后仍需执行 U6 的 LOCAL_FIRST/receipt 约束和 U7 的终态 parser、性能及冻结 manifest 门禁。

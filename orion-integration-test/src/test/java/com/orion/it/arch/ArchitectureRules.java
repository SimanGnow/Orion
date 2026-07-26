package com.orion.it.arch;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * P1-1: 模块边界规则常量。
 *
 * <p>本类封装所有 ArchUnit 规则的<b>文字定义</b>，供
 * {@link ModuleBoundaryTest} 及其他 P1 阶段的规则测试引用。
 * 每新增一个模块时在此追加对应的 banned 包列表，并在对应 Test 类中组装为
 * {@code FreezingArchRule}（基线模式）或直接作为硬性规则。</p>
 *
 * <h3>规则生命周期</h3>
 * <ul>
 *   <li><b>P1-1</b>：orion-core 基线规则（frozen） + orion-api 硬性规则（disabled，P1-2 激活）</li>
 *   <li><b>P1-2</b>：orion-api 硬性规则激活</li>
 *   <li><b>P1-3 ~ P1-8</b>：新建 *-core / *-bus-* 模块时各自追加 banned list</li>
 *   <li><b>P1-9</b>：orion-core 硬性规则打开（移除 freeze）、收口全量模块规则</li>
 * </ul>
 */
public final class ArchitectureRules {

    private ArchitectureRules() {
    }

    // ============ 通用 banned 包（多个模块复用） ============

    /** orion-api 禁止依赖的所有包（硬性规则，违反即 CI 失败） */
    public static final String[] API_BANNED_PACKAGES = {
            "org.springframework..",
            "jakarta.persistence..",
            "io.lettuce..",
            "org.redisson..",
            "org.springframework.data..",
            "com.querydsl..",
            "io.projectreactor..",
            "reactor.core.."
    };

    /**
     * orion-api 仅允许依赖的包（正向 allow-list，P1-2 激活时替换 deny-list 规则）。
     *
     * <p>语义：「orion-api 的类仅能依赖这些包中的类」——这比 deny-list 更强：
     * Guava / Jackson / commons-lang / Gson 等库在 deny-list 下会被放过，
     * 但在 allow-list 下会直接失败。</p>
     */
    public static final String[] API_ALLOWED_PACKAGES = {
            "com.orion.api..",
            "java..",
            "jakarta.validation.."
    };

    /** orion-lock-core 仅允许依赖的包（P1-3 硬性规则） */
    public static final String[] LOCK_CORE_ALLOWED_PACKAGES = {
            "com.orion.lock..",
            "com.orion.api..",
            "java..",
            "org.slf4j..",
            "lombok.."
    };

    /** orion-event-core 仅允许依赖的包（P1-4 硬性规则） */
    public static final String[] EVENT_CORE_ALLOWED_PACKAGES = {
            "com.orion.event..",
            "com.orion.api..",
            "java..",
            "org.slf4j..",
            "lombok.."
    };

    /**
     * orion-outbox-core 仅允许依赖的包。
     *
     * <p>P1-4 followup: WorkerIdGenerator 全链迁至 port 后，orion-core 依赖已摘除；
     * 三 *-core 模块（event / outbox / lock）互不依赖或ion-core。</p>
     */
    public static final String[] OUTBOX_CORE_ALLOWED_PACKAGES = {
            "com.orion.outbox..",
            "com.orion.event..",
            "com.orion.api..",
            "java..",
            "org.slf4j..",
            "lombok.."
    };

    /**
     * orion-projection-core 仅允许依赖的包（2.1-C1，镜像 {@link #OUTBOX_CORE_ALLOWED_PACKAGES}）。
     *
     * <p>ADR-0006 §2.11：仅依赖 {@code orion-api} + {@code orion-event-core}（不依赖 {@code orion-core}，
     * 对齐 outbox-core 口径）。{@code com.orion.event..} 进 allow-list 是为 C3a 异步消费适配触
     * {@code IntegrationEventConsumer}（event-core 端口）留依赖收敛点；SPI 接口本身的红线 1
     * （不引用双总线类型）由 {@link #projectionSpiDoesNotReferenceDualBusTypes()} 独立钉死，
     * allow-list 层不区分 SPI 根包与适配子包，故需两层守卫。</p>
     */
    public static final String[] PROJECTION_CORE_ALLOWED_PACKAGES = {
            "com.orion.projection..",
            "com.orion.event..",
            "com.orion.api..",
            "java..",
            "org.slf4j..",
            "lombok.."
    };

    /**
     * orion-projection-jpa 仅允许依赖的包（2.1-C2 + C3a AutoConfig）。
     *
     * <p>ADR-0006 §2.11：依赖 {@code orion-projection-core}（{@link com.orion.projection.TransactionalProjectionStore} SPI）
     * + {@code orion-query-jpa}（{@code EntityManager} 经 spring-boot-starter-data-jpa 传递；{@code QuerydslWrapper} 供 C4 读侧）；
     * 不依赖 {@code orion-core}。{@code jakarta.persistence..} 承载 {@code JpaProjectionStore}/{@code JpaProjectionCheckpointStore}。
     * C3a {@code OrionProjectionJpaAutoConfig} 需 spring-boot autoconfigure / context（镜像 query-mongo 允许列表）。</p>
     */
    public static final String[] PROJECTION_JPA_ALLOWED_PACKAGES = {
            "com.orion.projection..",
            "com.orion.query.jpa..",
            "com.orion.api..",
            "java..",
            "jakarta.persistence..",
            "org.slf4j..",
            "lombok..",
            // C3a OrionProjectionJpaAutoConfig
            "org.springframework.boot.autoconfigure..",
            "org.springframework.context.."
    };

    /** orion-query-mongo 仅允许 Mongo 查询相关依赖（P1-4 硬性规则）。 */
    public static final String[] QUERY_MONGO_ALLOWED_PACKAGES = {
            "com.orion.query.mongo..",
            "com.orion.api..",
            "java..",
            "org.bson..",
            "org.springframework.boot.autoconfigure..",
            "org.springframework.context..",
            "org.springframework.data.domain..",
            "org.springframework.data.mongodb..",
            "lombok.."
    };

    /** orion-query-jpa 仅允许 QueryDSL/JPA 查询工具相关依赖（P1-5 硬性规则）。 */
    public static final String[] QUERY_JPA_ALLOWED_PACKAGES = {
            "com.orion.query.jpa..",
            "com.orion.api..",
            "java..",
            "com.querydsl..",
            "jakarta.annotation..",
            "jakarta.persistence..",
            "org.apache.commons.lang3..",
            "org.slf4j..",
            "org.springframework.beans..",
            "org.springframework.context..",
            "org.springframework.data.domain..",
            "org.springframework.data.jpa..",
            "org.springframework.transaction.."
    };

    /**
     * orion-event-bus-inmemory 仅允许内存事件总线相关依赖（P1-6 硬性规则）。
     *
     * <p>P2-3 收窄：EventHandlerInvoker 已迁 event-core，inmemory 生产代码不再依赖 orion-core；
     * 旧路径兼容由 orion-core shim 自行承担。</p>
     */
    public static final String[] EVENT_BUS_INMEMORY_ALLOWED_PACKAGES = {
            "com.orion.eventbus.inmemory..",
            "com.orion.api..",
            "com.orion.event..",
            "java..",
            "org.slf4j..",
            "lombok.."
    };

    /**
     * orion-lock-redis 仅允许 Redisson 锁实现依赖（P1-6 硬性规则），禁止 event / eventbus。
     *
     * <p>P1-9 Step 4A 收窄：OrionLockException 已迁 lock-core.exception；业务代码 import 已切到
     * {@code com.orion.lock.*}（顶层接口）。orion-core 依赖已从 pom 移除——allow-list 同步删除
     * {@code com.orion.core..} 全段。</p>
     */
    public static final String[] LOCK_REDIS_ALLOWED_PACKAGES = {
            "com.orion.lock..",
            "org.redisson..",
            "org.springframework.boot.autoconfigure..",
            "org.springframework.context..",
            "java..",
            "org.slf4j..",
            "lombok.."
    };

    /**
     * orion-event-bus-redis 仅允许 Redis Stream 总线相关依赖（P1-6 硬性规则），禁止 Redisson / lock。
     *
     * <p>P1-9 Step 4A 收窄：integration 抽象（Consumer/TopicProvider/TypeResolver）已迁 event-core
     * （使用 {@code com.orion.event.core.integration..}）。</p>
     *
     * <p>P2-8 消化 carve-out #7：{@code IntegrationEventDeserializer} + {@code ReceivedIntegrationEventData}
     * 已迁入本模块（{@code com.orion.eventbus.redis.codec..}），{@code GsonKit} 迁至 orion-outbox-jpa；
     * 本模块自此<b>自持 Gson</b>（{@code com.google.gson..}，经 {@code EventJsonCodec}/{@code GsonEventJsonCodec}），
     * {@code com.orion.core.kit..} 依赖移除。残留 orion-core 单点收窄为两处：{@code .event.bus..}
     * （IntegrationEventBus 转发壳）、{@code .event.integration..}（IntegrationEvent 等核心事件基类型）。</p>
     */
    public static final String[] EVENT_BUS_REDIS_ALLOWED_PACKAGES = {
            "com.orion.eventbus.redis..",
            "com.orion.api..",
            "com.orion.event..",
            "com.orion.core.event.bus..",
            "com.orion.core.event.integration..",
            "com.google.gson..",
            "java..",
            "org.slf4j..",
            "lombok..",
            "org.springframework.data..",
            "org.springframework.scheduling..",
            "org.springframework.boot..",
            "org.springframework.context..",
            "org.springframework.beans..",
            "org.springframework.core..",
            "org.springframework.lang.."
    };

    /**
     * orion-event-bus-kafka 仅允许 Kafka 总线相关依赖（2.1-K1 硬性规则），禁止 Redis / Redisson / lock。
     *
     * <p>镜像 {@link #EVENT_BUS_REDIS_ALLOWED_PACKAGES} 结构，按 Kafka 适配器实际落点做两处收窄/替换：
     * <ul>
     *   <li>{@code org.springframework.data..}（redis 的 spring-data-redis）-> {@code org.springframework.kafka..}
     *       （KafkaTemplate / ConcurrentMessageListenerContainer / DefaultErrorHandler /
     *       DeadLetterPublishingRecoverer / KafkaAdmin / NewTopic）+ {@code org.apache.kafka..}
     *       （spring-kafka {@code MessageListener} 暴露的原生 {@code ConsumerRecord} / {@code Headers}；
     *       redis 经 spring-data 抽象不触 lettuce，故无对应项）。</li>
     *   <li>kafka 实现 real SPI {@code com.orion.event.bus.IntegrationEventBus}（ADR-0005 §2 SPI 表），
     *       不经 redis 历史的 {@code com.orion.core.event.bus} 弃用 shim，故 allow-list 不含
     *       {@code com.orion.core.event.bus..}；唯一 orion-core 表面为 {@code com.orion.core.event.integration..}
     *       （{@code IntegrationEvent} 基类型，ADR-0005 §2.7 已知泄漏，P3-1a 保留 core 抽象基类）。</li>
     * </ul>
     *
     * <p>本任务（K1）模块仅含 {@code KafkaEventBusProperties} + {@code KafkaEventBus} 存根，依赖面 =
     * lombok + spring-boot context-properties + real SPI + orion-api，全部在白名单内。K2~K4 落地发布/消费/死信
     * 时 {@code org.springframework.kafka..} / {@code org.apache.kafka..} / {@code com.google.gson..} /
     * {@code com.orion.core.event.integration..} 项被实际使用；K4 {@code DefaultErrorHandler} 重试用
     * {@code org.springframework.util.backoff.FixedBackOff}（spring-core），故含 {@code org.springframework.util..}。
     */
    public static final String[] EVENT_BUS_KAFKA_ALLOWED_PACKAGES = {
            "com.orion.eventbus.kafka..",
            "com.orion.api..",
            "com.orion.event..",
            "com.orion.core.event.integration..",
            "com.google.gson..",
            "java..",
            "org.slf4j..",
            "lombok..",
            "org.springframework.kafka..",
            "org.apache.kafka..",
            "org.springframework.scheduling..",
            "org.springframework.boot..",
            "org.springframework.context..",
            "org.springframework.beans..",
            "org.springframework.core..",
            "org.springframework.util..",
            "org.springframework.lang.."
    };

    /** orion-spring 仅允许 Spring Framework 适配层依赖，禁止 Boot / JPA / Redis 具体实现。 */
    public static final String[] SPRING_ADAPTER_ALLOWED_PACKAGES = {
            "com.orion.spring..",
            "com.orion.api..",
            "com.orion.core..",
            "com.orion.event..",
            "com.orion.outbox.core..",
            "com.orion.projection..",
            "java..",
            "jakarta.annotation..",
            "jakarta.validation..",
            "org.slf4j..",
            "lombok..",
            "org.springframework.aop..",
            "org.springframework.beans..",
            "org.springframework.context..",
            "org.springframework.core..",
            "org.springframework.transaction..",
            "org.springframework.util..",
            "org.springframework.validation..",
            "org.apache.commons.lang3.."
    };

    /** orion-infrastructure P1-4 收缩后仅允许残留 event/bus 实现依赖。 */
    public static final String[] INFRASTRUCTURE_RESIDUAL_ALLOWED_PACKAGES = {
            "com.orion.infrastructure.event.bus..",
            "com.orion.eventbus.inmemory..",
            "com.orion.api..",
            "com.orion.core..",
            "com.orion.event..",
            "java..",
            "org.slf4j..",
            "lombok.."
    };

    /** orion-core 中属于"应迁移到 *-core / *-jpa / *-query 子模块"的外部基础设施包（基线冻结） */
    public static final String[] CORE_BASELINE_BANNED_PACKAGES = {
            "org.springframework.data..",
            "jakarta.persistence..",
            "com.querydsl..",
            // P2-8：orion-core 摘除 Gson（GsonKit 迁 orion-outbox-jpa、codec 抽象迁 event-core/event-bus-redis）。
            // 当前 orion-core 已零 gson 依赖，列入禁带可在任何 gson 回流时立即变红（验收 ①）。
            "com.google.gson.."
    };

    // ============ 规则工厂方法 ============

    /**
     * 构建「禁止依赖指定包」规则。
     *
     * @param bannedPackages 禁止依赖的包模式（如 {@code "org.springframework.data.."}）
     * @param description    规则描述
     * @return 未冻结的 ArchRule
     */
    public static ArchRule noDependencyOn(String[] bannedPackages, String description) {
        return classes()
                .should().onlyDependOnClassesThat()
                .resideOutsideOfPackages(bannedPackages)
                .as(description);
    }

    /**
     * 构建 orion-api deny-list 规则（当前使用，不冻结）。
     *
     * <p>注意：deny-list 只禁止特定包，仍允许 Guava / Jackson / Gson 等
     * 工具库进入 API 层。P1-2 激活时应改用 {@link #apiOnlyAllowedDeps()}。</p>
     */
    public static ArchRule apiNoExternalDeps() {
        return noDependencyOn(API_BANNED_PACKAGES,
                "orion-api must not depend on Spring, JPA, Redis, QueryDSL, or Reactor");
    }

    /**
     * 构建 orion-api 正向 allow-list 规则（P1-2 激活时使用）。
     *
     * <p>仅允许 {@code com.orion.api..} / {@code java..} / {@code jakarta.validation..}；
     * 任何 Guava、Jackson、Gson、commons-lang 等工库引入会立即失败。</p>
     */
    public static ArchRule apiOnlyAllowedDeps() {
        return onlyAllowedDeps(API_ALLOWED_PACKAGES,
                "orion-api must only depend on JDK + jakarta.validation + itself");
    }

    /** 构建正向 allow-list 规则。 */
    public static ArchRule onlyAllowedDeps(String[] allowed, String description) {
        return classes()
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage(allowed)
                .as(description);
    }

    /**
     * orion-lock-core: 仅 orion-api + slf4j + lombok（P1-3 硬性规则）。
     * <p>P1-6：{@code orion-lock-redis} 落在子包 {@code com.orion.lock.redis}，须排除（由
     * {@link #lockRedisOnlyAllowedDeps()} 独立守卫），否则 lock-core 规则会误扫 redis 实现的 Redisson 依赖。</p>
     */
    public static ArchRule lockCoreOnlyAllowedDeps() {
        return classes()
                .that().resideInAPackage("com.orion.lock..")
                .and().resideOutsideOfPackage("com.orion.lock.redis..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage(LOCK_CORE_ALLOWED_PACKAGES)
                .as("orion-lock-core must only depend on orion-api + slf4j");
    }

    /** orion-event-core: 仅 orion-api + slf4j + lombok（P1-4 硬性规则）。 */
    public static ArchRule eventCoreOnlyAllowedDeps() {
        return onlyAllowedDeps(EVENT_CORE_ALLOWED_PACKAGES,
                "orion-event-core must only depend on orion-api + slf4j");
    }

    /** orion-outbox-core: 仅 orion-api + orion-event-core + slf4j + lombok（P1-4 followup，orion-core 已摘除）。 */
    public static ArchRule outboxCoreOnlyAllowedDeps() {
        return onlyAllowedDeps(OUTBOX_CORE_ALLOWED_PACKAGES,
                "orion-outbox-core must only depend on orion-api + orion-event-core + slf4j");
    }

    /**
     * orion-projection-core: 仅 orion-api + orion-event-core + slf4j + lombok（2.1-C1，镜像 outbox-core）。
     * <p>ADR-0006 §2.11：不依赖 orion-core。<b>守卫 {@code com.orion.projection..}（根包 + 未来子包如 C3a {@code .async}），
     * 排除 {@code com.orion.projection.jpa..}</b>（jpa 子包属 orion-projection-jpa 模块，由
     * {@link #projectionJpaOnlyAllowedDeps()} 独立守卫；镜像 lock-core 排除 {@code .redis..} 模式）--避免只扫根包
     * 导致未来子包漏检（review followup #2 修正：原仅扫根包会漏检 {@code com.orion.projection.*} 子包）。
     * SPI 红线 1 由 {@link #projectionSpiDoesNotReferenceDualBusTypes()} 独立钉死（精确根包）。</p>
     */
    public static ArchRule projectionCoreOnlyAllowedDeps() {
        return classes()
                .that().resideInAPackage("com.orion.projection..")
                .and().resideOutsideOfPackage("com.orion.projection.jpa..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage(PROJECTION_CORE_ALLOWED_PACKAGES)
                .as("orion-projection-core (com.orion.projection.. 排除 .jpa..) must only depend on orion-api + orion-event-core + slf4j (not orion-core)");
    }

    /**
     * orion-projection-core SPI 红线 1 守卫（ADR-0006 §2.8）：{@code com.orion.projection} 根包（SPI 接口）
     * 通道无关，不得引用双总线/invoker 类型 {@code DomainEventBus}/{@code IntegrationEventBus}/
     * {@code EventHandlerInvoker}/{@code IntegrationEventHandlerInvoker}（及其所在包 {@code com.orion.event.bus} /
     * {@code com.orion.event.core.domain} / {@code com.orion.spring.event.integration}）。
     *
     * <p><b>仅守卫根包</b> {@code com.orion.projection}（精确匹配，不含 {@code ..} 子包）：C3a 异步适配可合法引用
     * {@code IntegrationEventConsumer}（在 {@code com.orion.event.core.integration}，<b>不在</b>禁止包内，
     * 属允许端口）--适配器落子包，不被本守卫拦截。SPI 接口（根包）保持通道无关。</p>
     */
    public static ArchRule projectionSpiDoesNotReferenceDualBusTypes() {
        return noClasses()
                .that().resideInAPackage("com.orion.projection")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.orion.event.bus",
                        "com.orion.event.core.domain",
                        "com.orion.spring.event.integration")
                .as("ADR-0006 §2.8 红线 1: orion-projection-core SPI (com.orion.projection) 通道无关，"
                        + "不得引用 DomainEventBus/IntegrationEventBus/EventHandlerInvoker/IntegrationEventHandlerInvoker");
    }

    /**
     * orion-projection-jpa: 仅 orion-projection-core + orion-query-jpa + jakarta.persistence + slf4j + lombok（2.1-C2）。
     * <p>ADR-0006 §2.11：不依赖 orion-core。{@code JpaProjectionStore} 实现 {@link com.orion.projection.TransactionalProjectionStore}
     * （同事务写契约，C2 参考实现）。</p>
     */
    public static ArchRule projectionJpaOnlyAllowedDeps() {
        return onlyAllowedDeps(PROJECTION_JPA_ALLOWED_PACKAGES,
                "orion-projection-jpa must only depend on orion-projection-core + orion-query-jpa + jakarta.persistence (not orion-core)");
    }

    /** orion-query-mongo: 仅 Mongo 查询工具相关依赖，禁止 JPA / Redis / Mediator。 */
    public static ArchRule queryMongoOnlyAllowedDeps() {
        return onlyAllowedDeps(QUERY_MONGO_ALLOWED_PACKAGES,
                "orion-query-mongo must only depend on Mongo query APIs and Spring Mongo integration");
    }

    /** orion-query-jpa: 仅 QueryDSL/JPA 查询工具相关依赖，禁止 Redis / Mediator / 业务实现模块。 */
    public static ArchRule queryJpaOnlyAllowedDeps() {
        return onlyAllowedDeps(QUERY_JPA_ALLOWED_PACKAGES,
                "orion-query-jpa must only depend on QueryDSL/JPA query APIs and Spring Data JPA");
    }

    /** orion-event-bus-inmemory: 仅内存事件总线依赖，禁止 Redis / Redisson / JPA。 */
    public static ArchRule eventBusInmemoryOnlyAllowedDeps() {
        return onlyAllowedDeps(EVENT_BUS_INMEMORY_ALLOWED_PACKAGES,
                "orion-event-bus-inmemory must only depend on event-core abstractions and JDK");
    }

    /** orion-lock-redis: 仅 Redisson 锁实现依赖，禁止 event/eventbus（与总线模块解耦）。 */
    public static ArchRule lockRedisOnlyAllowedDeps() {
        return onlyAllowedDeps(LOCK_REDIS_ALLOWED_PACKAGES,
                "orion-lock-redis must only depend on lock-core + Redisson, not event bus");
    }

    /** orion-event-bus-redis: 仅 Redis Stream 总线依赖，禁止 Redisson / lock（与锁模块解耦）。 */
    public static ArchRule eventBusRedisOnlyAllowedDeps() {
        return onlyAllowedDeps(EVENT_BUS_REDIS_ALLOWED_PACKAGES,
                "orion-event-bus-redis must only depend on event-core + Spring Data Redis, not Redisson/lock");
    }

    /** orion-event-bus-kafka: 仅 Kafka 总线依赖，禁止 Redis / Redisson / lock（与 redis 总线 / 锁模块解耦）。 */
    public static ArchRule eventBusKafkaOnlyAllowedDeps() {
        return onlyAllowedDeps(EVENT_BUS_KAFKA_ALLOWED_PACKAGES,
                "orion-event-bus-kafka must only depend on event-core + Spring Kafka, not Redis/Redisson/lock");
    }

    /** orion-spring: Spring Framework 适配层，不依赖 Boot / JPA / Redis 具体实现。 */
    public static ArchRule springAdapterNoConcreteInfraDeps() {
        return onlyAllowedDeps(SPRING_ADAPTER_ALLOWED_PACKAGES,
                "orion-spring must not depend on Boot, JPA, Redis, or concrete infrastructure modules");
    }

    /** orion-infrastructure: P1-4 后仅剩 event/bus 残留。 */
    public static ArchRule infrastructureOnlyEventBusResidual() {
        return onlyAllowedDeps(INFRASTRUCTURE_RESIDUAL_ALLOWED_PACKAGES,
                "orion-infrastructure must only contain residual event bus implementation dependencies");
    }

    // ============ P1-9 Step 1：starter / example / shell 现状守卫 ============
    // 注：新模块 allow-list 暂时保留 com.orion.core..，由 P1-9 Step 3 清理 leftover #7
    // 后在 Step 4A 收窄。example-domain 因 DomainRepository / AggregateRoot 设计层依赖
    // orion-core + Spring Data / JPA，属 P2+ 框架重构，本任务不强删。
    //
    // P1-9 Step 1 review followup：starter / example/api/application allow-list 精确化——
    // 防同族 starter 串层 import（starter-core 不许 import starter-jpa）、防 example 上层
    // 直接 import core 内部实现细节（如 core domain / outbox 持久化类）。

    /**
     * starter-core: Mediator + 内存事件总线 + handler 扫描；不可触持久化层。
     *
     * <p>仅放行 starter-core 自身两个子包；禁止 import starter-jpa / starter-redis 内部类
     * （即便它们同处 com.orion.starter.*）。</p>
     *
     * <p>core 部分按当前真实 import 收窄：仅 {@code com.orion.core.application..}（Mediator/
     * Pipeline/Behavior）+ {@code com.orion.core.event..}（EventBus 抽象 / Handler 注册 / 内存
     * 派发策略）；<b>不</b>放整个 {@code com.orion.core..}——防止 starter-core 未来直接 import
     * {@code core.domain.AggregateRoot / DomainRepository} 或 {@code core.outbox} 持久化类型，
     * 与「无持久化层」承诺不一致。</p>
     */
    public static final String[] STARTER_CORE_ALLOWED_PACKAGES = {
            "com.orion.starter.autoconfigure..",
            "com.orion.starter.properties..",
            "com.orion.api..",
            "com.orion.core.application..",
            "com.orion.core.event..",
            "com.orion.event..",
            "com.orion.eventbus.inmemory..",
            "com.orion.spring..",
            "java..",
            "jakarta.annotation..",
            "jakarta.validation..",
            "org.slf4j..",
            "lombok..",
            "org.springframework.aop..",
            "org.springframework.beans..",
            "org.springframework.boot..",
            "org.springframework.context..",
            "org.springframework.core..",
            "org.springframework.scheduling..",
            "org.springframework.transaction..",
            "org.springframework.util..",
            "org.apache.commons.lang3.."
    };

    /**
     * starter-jpa: 叠加 Outbox/JPA 持久化与 C5 方案 A 的投影装配缝；禁触 Redis 总线 / Redisson。
     *
     * <p>放行自身 com.orion.starter.jpa..；显式放行 com.orion.starter.autoconfigure..
     * （继承 starter-core 的 OrionAutoConfig 等）；C5 只允许引用 {@code com.orion.projection..} 的 SPI/
     * 自动装配类型，仍不把 {@code orion-projection-jpa} 作为 starter-jpa 的传递依赖；禁
     * com.orion.starter.redis..（即便后续 starter-redis 加 src）。</p>
     */
    public static final String[] STARTER_JPA_ALLOWED_PACKAGES = {
            "com.orion.starter.jpa..",
            "com.orion.starter.autoconfigure..",
            "com.orion.starter.properties..",
            "com.orion.api..",
            "com.orion.core..",
            "com.orion.event..",
            "com.orion.outbox..",
            "com.orion.projection..",
            "com.orion.spring..",
            "java..",
            "org.slf4j..",
            "lombok..",
            "org.springframework.beans..",
            "org.springframework.boot..",
            "org.springframework.context..",
            "org.springframework.core.."
    };

    /**
     * example-domain: 仅 orion-core（DDD 抽象）+ jakarta.persistence + lombok。
     *
     * <p>设计层耦合：{@code Order extends AggregateRoot}（@MappedSuperclass +
     * @EmbeddedId + @Version）、{@code OrderRepository extends DomainRepository}
     * （extends Spring Data Repository）；摘除属 P2+ 框架重构，allow-list 保留 com.orion.core..。</p>
     */
    public static final String[] EXAMPLE_DOMAIN_ALLOWED_PACKAGES = {
            "com.orion.example.domain..",
            "com.orion.api..",
            "com.orion.core..",
            "com.orion.event..",
            "java..",
            "jakarta.persistence..",
            "org.springframework.data..",
            "lombok.."
    };

    /**
     * example-application: 仅 example-domain + Mediator/handler 抽象 + jakarta.validation；
     * 禁 spring-web / jpa / redis 实现。
     *
     * <p>精确收窄：core 部分只放 application / event 两个子包——禁 import core domain /
     * outbox 持久化等内部实现细节。</p>
     */
    public static final String[] EXAMPLE_APPLICATION_ALLOWED_PACKAGES = {
            "com.orion.example.application..",
            "com.orion.example.domain..",
            "com.orion.api..",
            "com.orion.core.application..",
            "com.orion.core.event..",
            "com.orion.event..",
            "java..",
            "jakarta.validation..",
            "lombok..",
            "org.slf4j..",
            "org.springframework.stereotype..",
            "org.springframework.validation.."
    };

    /**
     * example-api: 仅 application + Spring Web；禁 jpa / redis 实现。
     *
     * <p>精确收窄：core 部分只放 mediator 子包——api 层只需 IMediator 派发命令，不应触 core domain。</p>
     */
    public static final String[] EXAMPLE_API_ALLOWED_PACKAGES = {
            "com.orion.example.api..",
            "com.orion.example.application..",
            "com.orion.example.domain..",
            "com.orion.api..",
            "com.orion.core.application.mediator..",
            "java..",
            "jakarta.annotation..",
            "jakarta.validation..",
            "org.springframework.http..",
            "org.springframework.web.."
    };

    /** starter-core: 现状守卫（P1-9 Step 1） */
    public static ArchRule starterCoreOnlyAllowedDeps() {
        return onlyAllowedDeps(STARTER_CORE_ALLOWED_PACKAGES,
                "starter-core must only depend on Mediator + inmemory bus + handler scan; no persistence layer");
    }

    /** starter-jpa: Outbox/JPA + C5 投影装配缝守卫（P1-9 Step 1）。 */
    public static ArchRule starterJpaOnlyAllowedDeps() {
        return onlyAllowedDeps(STARTER_JPA_ALLOWED_PACKAGES,
                "starter-jpa must only add Outbox/JPA persistence + C5 projection wiring; no Redis bus / Redisson");
    }

    /** example-domain: 现状守卫（P1-9 Step 1，保留 orion-core 直到 P2+ 框架重构） */
    public static ArchRule exampleDomainOnlyAllowedDeps() {
        return onlyAllowedDeps(EXAMPLE_DOMAIN_ALLOWED_PACKAGES,
                "example-domain must only depend on orion-core (AggregateRoot/DomainRepository) + jakarta.persistence");
    }

    /** example-application: 现状守卫（P1-9 Step 1） */
    public static ArchRule exampleApplicationOnlyAllowedDeps() {
        return onlyAllowedDeps(EXAMPLE_APPLICATION_ALLOWED_PACKAGES,
                "example-application must not depend on spring-web / jpa / redis impl");
    }

    /** example-api: 现状守卫（P1-9 Step 1） */
    public static ArchRule exampleApiOnlyAllowedDeps() {
        return onlyAllowedDeps(EXAMPLE_API_ALLOWED_PACKAGES,
                "example-api must not depend on jpa / redis impl");
    }
}

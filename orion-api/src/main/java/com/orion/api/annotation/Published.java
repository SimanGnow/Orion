package com.orion.api.annotation;

import com.orion.api.event.Delivery;
import com.orion.api.event.EventProcessingMode;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 声明事件的发布元数据（P3-2a）——纯业务契约，仅 JDK 依赖（过 orion-api enforcer + ArchUnit 纯度）。
 *
 * <p>未标注本注解的事件维持今日纯 {@code DomainEvent} 行为（进程内派发）。标注后由
 * {@code MetadataResolver}（{@code orion-event-core}）解析为 {@link com.orion.api.event.MessageHeaders}，
 * 仅声明 + 解析为 headers，<b>本期不接发布扇出</b>（扇出 = 门禁后 P3-3 的 {@code DeliveryRouter}，
 * [ADR-0003](../../../../../doc/project-refactor-plan/adr/0003-event-metadata-window.md) §2.4 范围红线）。
 *
 * <h3>默认值红线（ADR-0003 §2.1 裁决一 + 10 §7.4.2）</h3>
 * <table border="1">
 *   <tr><th>字段</th><th>默认值</th><th>取不到时</th></tr>
 *   <tr><td>{@link #delivery()}</td><td>{@link Delivery#LOCAL}</td><td>—</td></tr>
 *   <tr><td>{@link #mode()}</td><td>{@link EventProcessingMode#AUTO}</td><td>—</td></tr>
 *   <tr><td>{@link #topic()}</td><td>{@code ""}（空）</td>
 *       <td>{@code delivery≠LOCAL} 时必显式 {@code topic}、不回退 {@code @Subscribe}/类名
 *           （10 §7.4.2 红线，缺失 fail-fast 交 P3-2b）；{@code delivery=LOCAL} 时不需要</td></tr>
 * </table>
 *
 * <p>{@code partitionKey} 不在注解（运行期由 {@code MetadataResolver} 按 P2-6 口径派生：
 * {@code arId != null && !blank ? arId : eventId}，对齐 Outbox {@code stream_id}，化解集成事件无 {@code arId} 的 null 污染）。
 * {@code schemaVersion} 不在注解——来自 {@code @RegisteredEvent.version()}（{@code orion-event-core}，
 * ADR-0003 §2.3 裁决三，避免 event-core→api 标记迁移）。
 *
 * <h3>topic 解析优先级（ADR-0003 §2.2 裁决二 + §8 #16）</h3>
 * <ol>
 *   <li>{@code @Published.topic}（最高，仅当 {@code delivery≠LOCAL} 必显式）</li>
 *   <li>{@code api.@Subscribe}（legacy 非 {@code @Published} 事件分支）</li>
 *   <li>legacy {@code core.application.annotation.@Subscribe}（spring 适配装饰器补）</li>
 *   <li>类名兜底（{@code core.IntegrationEvent.getTopic()} 内部，最内层）</li>
 * </ol>
 * P3-2a 把 {@code @Published.topic} 接为 {@code TopicResolver} 最高优先级（而非仅在 MetadataResolver 内前置——
 * 否则发布路径 {@code RedisEventBus→TopicResolver} 取不到 {@code @Published.topic}，评审 round5 补漏）。
 *
 * <h3>业务依赖契约（ADR-0003 §2.3 + 02 §1 例外）</h3>
 * {@code @Published} 在 {@code orion-api}、{@code @RegisteredEvent} 在 {@code orion-event-core}——
 * 故「只发本地事件」业务模块仅需 {@code orion-api}，「对外发布事件」业务模块须同时依赖 {@code orion-event-core}
 * （取 {@code @RegisteredEvent}）。
 *
 * @since P3-2a
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Published {

    /**
     * 投递通道，默认 {@link Delivery#LOCAL}（零元数据事件 = 进程内派发）。
     */
    Delivery delivery() default Delivery.LOCAL;

    /**
     * 分布式投递主题。{@code delivery≠LOCAL} 时必显式（不回退 {@code @Subscribe}/类名，10 §7.4.2 红线，
     * 缺失 fail-fast 交 P3-2b）；{@code delivery=LOCAL} 时不需要。
     */
    String topic() default "";

    /**
     * 派发模式，默认 {@link EventProcessingMode#AUTO}（复用现有枚举）。
     */
    EventProcessingMode mode() default EventProcessingMode.AUTO;
}
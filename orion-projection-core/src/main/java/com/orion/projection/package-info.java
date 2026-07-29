/**
 * Orion CQRS 投影抽象 SPI--通道无关的读模型投影（ADR-0006 Accepted，2.1 additive 主线之一，与 Kafka adapter K 系列平行）。
 *
 * <p>本包定义四个新增 SPI + 中性订阅缝（ADR-0006 裁决二/三）：</p>
 * <ul>
 *   <li>{@link com.orion.projection.Projection}--事件 -&gt; 读模型变更处理单元</li>
 *   <li>{@link com.orion.projection.ProjectionStore}--读模型持久化端口家族标记（无契约方法）；
 *       {@link com.orion.projection.TransactionalProjectionStore}（同事务写，C2）extends ProjectionStore。</li>
 *   <li>{@link com.orion.projection.ProjectionCheckpointStore}--异步投影 checkpoint-only 端口（C3a，独立接口）；
 *       {@code Projection#on(...)} 写读模型，本端口 {@code checkpoint(...)} 持久化位点；不 extends ProjectionStore。</li>
 *   <li>{@link com.orion.projection.ProjectionCheckpoint}--异步投影分片位点（position-based resume；位点 = 不透明 broker token String）</li>
 *   <li>{@link com.orion.projection.ProjectionRegistrar}--中性订阅缝（事件类型 -&gt; 投影，绑定层由 C2/C3a 提供）</li>
 *   <li>{@link com.orion.projection.ProjectionDispatchPhase}--本地投影派发时序（C2，§2.6 轴二：IN_TRANSACTION/AFTER_COMMIT，与 Delivery 正交）</li>
 *   <li>{@link com.orion.projection.LocalProjectionRegistrar}--本地通道注册器（extends ProjectionRegistrar，增 phase 参数；C3a broker 注册器只用中性 ProjectionRegistrar）</li>
 * </ul>
 *
 * <p><b>定位（ADR-0006 §1.1）</b>：additive 技术验证--验证既有事件基础设施能否支撑通道无关的读模型投影抽象。
 * 当前无业务使用框架，通用抽象优先，不编造伪业务场景倒推 SPI。</p>
 *
 * <p><b>模块依赖边界</b>（对齐 {@code orion-outbox-core}，ADR-0006 §2.11）：仅依赖 {@code orion-api} +
 * {@code orion-event-core}，<b>不依赖 {@code orion-core}</b>（maven-enforcer
 * {@code enforce-projection-core-deps} + ArchUnit {@code PROJECTION_CORE_ALLOWED_PACKAGES} 钉死）。</p>
 *
 * <p><b>单总线前向兼容三红线（ADR-0006 §2.8）</b>：</p>
 * <ol>
 *   <li><b>SPI 不引用双总线类型</b>--{@link com.orion.projection.Projection}/
 *       {@link com.orion.projection.ProjectionStore}/{@link com.orion.projection.ProjectionCheckpoint}/
 *       {@link com.orion.projection.ProjectionCheckpointStore}
 *       不引用 {@code DomainEventBus}/{@code IntegrationEventBus}/{@code EventHandlerInvoker}/
 *       {@code IntegrationEventHandlerInvoker}（ArchUnit {@code projectionSpiDoesNotReferenceDualBusTypes}
 *       钉死为守卫，防后续任务破红线）。</li>
 *   <li><b>不定义 ProjectionConsistency</b>--一致性由 delivery 通道、local dispatch phase（{@code ProjectionDispatchPhase}）和 Store 事务契约共同形成（§2.6 两正交轴），<b>不自造一致性 enum/开关</b>。</li>
 *   <li><b>复用双层去重</b>--投影消费接入 {@code received_event}（P2-7）+ 未来 P3-4 双层去重，不造第四层。</li>
 * </ol>
 *
 * <p><b>两个如实记录的风险</b>（ADR-0006 §2.8）：</p>
 * <ul>
 *   <li><b>反向耦合</b>--锚点引用 ADR-0002 路径 B 的 delivery/channel 元数据模型（仍 Proposed），其评审改动
 *       则本包措辞须跟修（已接受的前向耦合成本）。</li>
 *   <li><b>投递轴不消失</b>--单总线消除类型分裂与顶层总线接口分裂，<b>非</b>投递轴；双通道区分在单总线后从
 *       「按类型/按总线」变为「按 delivery 元数据」而非合一。</li>
 * </ul>
 *
 * <p><b>不做 rebuild（硬约束，ADR-0006 §2.5）</b>：Orion 无 event store，已发布事件无回放真相源，抽象面不预留
 * {@code rebuild(from)}（预留无法实现的接口是伪抽象）。能力边界 = 向前不丢不重（§2.7 幂等 + 位点）+ 断点续传
 * （checkpoint），不含从零重放历史。</p>
 *
 * @since 2.1
 * @see <a href="../../../../../../doc/project-refactor-plan/adr/0006-cqrs-projection-abstraction.md">ADR-0006</a>
 */
package com.orion.projection;

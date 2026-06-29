package com.orion.it.violation;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.core.event.integration.IntegrationEvent;

/**
 * 合成 fixture：{@code @Published(delivery=DISTRIBUTED)} 缺 topic + 缺 {@code @RegisteredEvent}。
 *
 * <p>原嵌套于 {@code com.orion.it.event.MetadataResolverTest}，是 P3-2a 测试 {@code MetadataResolver}
 * 对 {@code @Published(DISTRIBUTED)} 缺 topic 行为的合成 fixture。带 {@code @Published(DISTRIBUTED)} 但
 * 缺 topic/缺 {@code @RegisteredEvent}，会被 {@code PublishedEventContractValidator} 判违例（启动 fail-fast）。
 *
 * <p><b>GA-0a 迁包理由</b>：原嵌套类虽在 {@code MetadataResolverTest} 内，但 {@code ClassPathScanningCandidateComponentProvider}
 * 能扫到静态嵌套类，故当 {@code EventUpgradeIT} 设 {@code scan-packages=com.orion.it.event} 时，
 * 本 fixture 被扫到并触发 7 项违例 fail-fast（{@code EventUpgradeIT} 5 用例 Context 加载失败）。
 * 迁到本包（{@code com.orion.it.violation}，与 {@code com.orion.it.event} 平级、非其子包）后，
 * {@code scan-packages=com.orion.it.event} 不会递归扫到本包，{@code EventUpgradeIT} 扫描不再 fail-fast；
 * 本 fixture 仅被 {@code PublishedEventContractValidatorIT} 显式扫描访问（违例测试素材）。
 *
 * <p><b>包选址关键</b>：必须放在 {@code com.orion.it.event} 的<b>兄弟包</b>而非子包——
 * {@code ClassPathScanningCandidateComponentProvider.findCandidateComponents(pkg)} 会递归扫描 {@code pkg}
 * 及其所有子包，若放在 {@code com.orion.it.event.fixture} 子包仍会被 {@code scan-packages=com.orion.it.event}
 * 命中。{@code com.orion.it.violation} 与 {@code com.orion.it.event} 平级，不被递归扫到。
 */
@Published(delivery = Delivery.DISTRIBUTED)
public class DistributedNoTopicEvent extends IntegrationEvent {

    public DistributedNoTopicEvent() {
        super();
    }
}

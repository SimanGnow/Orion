package com.orion.starter.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * 事件元数据 / 注册表配置（P2-4）。前缀 {@code orion.event}，与事件总线配置
 * {@code orion.event-bus}（{@link OrionProperties.EventBus}）相互独立。
 */
@Data
@ConfigurationProperties(prefix = "orion.event")
public class OrionEventProperties {

    /**
     * 反序列化按 FQCN 回退加载时允许的包前缀白名单；为空 = 放行所有（兼容 P2-4 之前直接 Class.forName 行为）。
     * 配置后，{@code EventTypeRegistry.resolve} 对不在白名单的 FQCN 拒绝加载（规避反序列化漏洞）。
     */
    private List<String> allowedPackages = new ArrayList<>();

    /**
     * 扫描 {@code @RegisteredEvent} 事件类的包路径；为空 = 不扫描（业务可在 {@code @Configuration} 手工注册）。
     */
    private List<String> scanPackages = new ArrayList<>();
}

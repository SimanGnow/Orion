package com.orion.jpa.config.properties;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Orion JPA 模块配置
 */
@Data
@ConfigurationProperties(prefix = "orion.jpa")
public class OrionJpaProperties {

    /**
     * 是否启用 JPA 领域仓储自动配置
     */
    private boolean enabled = true;

    /**
     * 业务侧 DomainRepository 扫描包路径
     */
    private List<String> domainRepository = new ArrayList<>();
}

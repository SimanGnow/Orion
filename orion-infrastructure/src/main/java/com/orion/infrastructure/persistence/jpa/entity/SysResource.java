package com.orion.infrastructure.persistence.jpa.entity;

import com.orion.core.id.SnowflakeIdGenerator;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

/**
 * 资源表（来源于 OpenAPI 扫描）
 * 统一资源管理，支持模块和API两种类型
 */
@Entity
@Table(name = "sys_resource", indexes = {
        @Index(name = "idx_parent_id", columnList = "parent_id"),
        @Index(name = "idx_resource_type", columnList = "resource_type")
}, uniqueConstraints = {
        @UniqueConstraint(name = "uk_method_url", columnNames = {"request_method", "url"})
})
@Getter
@Setter
@NoArgsConstructor
public class SysResource {

    @Id
    private String id;

    @Column(name = "resource_name", nullable = false, length = 128)
    private String resourceName;

    @Column(name = "url", length = 255)
    private String url;

    @Column(name = "request_method", length = 10)
    private String requestMethod;

    @Column(name = "parent_id")
    private String parentId;

    @Column(name = "is_anonymous")
    private Boolean anonymous = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "resource_type", nullable = false)
    private ResourceType resourceType;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "update_at")
    private Instant updateAt;

    // 构造函数
    public SysResource(String resourceName, ResourceType resourceType) {
        this.id = SnowflakeIdGenerator.newSnowflakeId();
        this.resourceName = resourceName;
        this.resourceType = resourceType;
        this.anonymous = false;
    }

    // 业务方法
    public void enableAnonymousAccess() {
        this.anonymous = true;
    }

    public void disableAnonymousAccess() {
        this.anonymous = false;
    }

    public boolean isModule() {
        return ResourceType.MODULE.equals(this.resourceType);
    }

    public boolean isApi() {
        return ResourceType.API.equals(this.resourceType);
    }

    public void updateApiInfo(String url, String requestMethod) {
        if (!isApi()) {
            throw new IllegalStateException("只有API类型资源才能设置URL和请求方法");
        }
        this.url = url;
        this.requestMethod = requestMethod;
    }

    // 枚举
    public enum ResourceType {
        MODULE, API
    }
}


package com.orion.infrastructure.persistence.jpa.repository;

import com.orion.infrastructure.persistence.jpa.entity.SysResource;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SysResourceRepository extends JpaRepository<SysResource, Long> {
    // 按资源名和类型查询
    Optional<SysResource> findByResourceNameAndResourceType(String resourceName, SysResource.ResourceType resourceType);
    // 按请求方法和URL查询
    Optional<SysResource> findByRequestMethodAndUrl(String requestMethod, String url);
}


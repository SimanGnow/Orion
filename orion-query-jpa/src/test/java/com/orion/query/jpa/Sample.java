package com.orion.query.jpa;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 仅供 {@link ReadDbJpaTest} 使用的最小 JPA 实体（H2）。放在 test 源码树。
 */
@Entity
@Table(name = "read_db_sample")
public class Sample {

    @Id
    private Long id;

    private String name;

    public Sample() {
    }

    public Sample(Long id, String name) {
        this.id = id;
        this.name = name;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }
}

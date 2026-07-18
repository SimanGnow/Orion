package com.orion.core.domain;

import com.orion.core.constans.Constant;
import com.orion.core.event.DomainEvent;
import org.apache.commons.collections4.CollectionUtils;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static lombok.AccessLevel.PROTECTED;

@Getter
@Setter(PROTECTED)
@MappedSuperclass
@NoArgsConstructor
public abstract class AggregateRoot<ID extends com.orion.api.domain.EntityId> implements com.orion.api.domain.AggregateRoot<ID> {
    @EmbeddedId
    private ID id;

    /** 创建时间 */
    private Instant createdAt;

    /** 创建人的MemberId */
    private String createdBy;

    /** 创建人姓名 */
    private String creator;

    /** 更新时间 */
    private Instant updatedAt;

    /** 更新人MemberId */
    private String updatedBy;

    /** 更新人姓名 */
    private String updater;

    /** 删除标志 */
    private Integer delFlag;

    @Transient
    /** 领域事件列表，用于临时存放完成某个业务流程中所发出的事件，会被BaseRepository保存到事件表中 */
    private List<DomainEvent> events = new ArrayList<>();

    /** 乐观锁*/
    @Version
    private Long _version;//版本号，实现乐观锁

    protected AggregateRoot(ID id) {
        this.id = id;
        this.createdAt = Instant.now();
        this.updatedAt = Instant.now();
        this.delFlag = Constant.DEFAULT;
    }

    /**
     * 发布领域事件
     */
    protected void raiseEvent(DomainEvent event) {
        event.setArInfo(this);
        events.add(event);
    }

    /**
     * 清理已处理的事件
     */
    public void clearEvents() {
        if (CollectionUtils.isNotEmpty(events)) {
            events.clear();
        }
    }

    /**
     * 检查是否有未提交的事件
     */
    public boolean hasEvents() {
        return !events.isEmpty();
    }

    /**
     * 获取聚合当前版本（由JPA在持久化后回写）
     */
    public Long version() {
        return _version;
    }

    @Override
    public Long getVersion() {
        return version();
    }
}

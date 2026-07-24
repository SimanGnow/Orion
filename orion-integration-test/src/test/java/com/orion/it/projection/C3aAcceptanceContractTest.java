package com.orion.it.projection;

import com.orion.jpa.entity.ReceivedEvent;
import com.orion.projection.Projection;
import com.orion.projection.ProjectionCheckpoint;
import com.orion.projection.ProjectionCheckpointStore;
import com.orion.projection.ProjectionRegistrar;
import com.orion.projection.ProjectionStore;
import com.orion.projection.TransactionalProjectionStore;
import com.orion.projection.jpa.ProjectionCheckpointEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C3a 验收 ④⑤ 契约断言（无需容器）：
 * <ul>
 *   <li>④ checkpoint 与 received_event 正交（表职责不交叉）</li>
 *   <li>⑤ 抽象面无 {@code rebuild(from)}（ADR-0006 §2.5）</li>
 * </ul>
 */
@DisplayName("C3a 验收契约：正交 + 无 rebuild")
class C3aAcceptanceContractTest {

    @Test
    @DisplayName("④ projection_checkpoint 无去重列；received_event 无进度列")
    void checkpointAndReceivedEventAreOrthogonal() {
        Set<String> checkpointCols = columnNames(ProjectionCheckpointEntity.class);
        Set<String> receivedCols = columnNames(ReceivedEvent.class);

        // checkpoint 进度职责：投影名 + 分片 + 位点；不含消费幂等键
        assertThat(checkpointCols)
                .contains("projectionName", "shard", "lastProcessedPosition")
                .doesNotContain("consumerId", "eventId", "eventData");

        // received_event 去重职责：consumer + event；不含投影进度
        assertThat(receivedCols)
                .contains("consumerId", "eventId")
                .doesNotContain("shard", "lastProcessedPosition", "projectionName");
    }

    @Test
    @DisplayName("⑤ SPI 抽象面无 rebuild(from) 方法（ADR-0006 §2.5）")
    void projectionSpiHasNoRebuildMethod() {
        Class<?>[] spis = {
                Projection.class,
                ProjectionStore.class,
                TransactionalProjectionStore.class,
                ProjectionCheckpoint.class,
                ProjectionCheckpointStore.class,
                ProjectionRegistrar.class
        };
        for (Class<?> spi : spis) {
            Set<String> methods = Arrays.stream(spi.getMethods())
                    .map(Method::getName)
                    .collect(Collectors.toSet());
            assertThat(methods)
                    .as("%s 不得预留 rebuild", spi.getSimpleName())
                    .noneMatch(name -> name.toLowerCase().contains("rebuild"));
        }
    }

    private static Set<String> columnNames(Class<?> entityClass) {
        return Arrays.stream(entityClass.getDeclaredFields())
                .filter(f -> !f.isSynthetic())
                .map(Field::getName)
                .collect(Collectors.toSet());
    }
}

package com.orion.it.projection;

import com.orion.projection.ProjectionDispatchPhase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * C4 验收 ③：一致性不由单一 enum 决定（ADR-0006 §2.6 / §2.8 红线 2）。
 *
 * <p>两正交轴 = Delivery × {@link ProjectionDispatchPhase}；禁止 {@code ProjectionConsistency}。</p>
 */
@DisplayName("C4：一致性契约（两正交轴 / 无 ProjectionConsistency）")
class C4ConsistencyContractTest {

    @Test
    @DisplayName("classpath 不存在 ProjectionConsistency 类型")
    void noProjectionConsistencyType() {
        assertThatThrownBy(() -> Class.forName("com.orion.projection.ProjectionConsistency"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.orion.api.event.ProjectionConsistency"))
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    @DisplayName("ProjectionDispatchPhase 恰好 IN_TRANSACTION + AFTER_COMMIT（轴二）")
    void projectionDispatchPhaseHasTwoValues() {
        assertThat(ProjectionDispatchPhase.values())
                .containsExactlyInAnyOrder(
                        ProjectionDispatchPhase.IN_TRANSACTION,
                        ProjectionDispatchPhase.AFTER_COMMIT);
    }
}

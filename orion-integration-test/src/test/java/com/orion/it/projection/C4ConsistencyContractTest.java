package com.orion.it.projection;

import com.orion.projection.ProjectionDispatchPhase;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C4 验收 ③：一致性不由单一 enum 决定（ADR-0006 §2.6 / §2.8 红线 2）。
 *
 * <p>两正交轴 = Delivery × {@link ProjectionDispatchPhase}；禁止任意包下名为
 * {@code ProjectionConsistency} 的类型（含 enum）。</p>
 */
@DisplayName("C4：一致性契约（两正交轴 / 无 ProjectionConsistency）")
class C4ConsistencyContractTest {

    private static final JavaClasses ORION_MAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.orion");

    @Test
    @DisplayName("com.orion 主源码无 simpleName=ProjectionConsistency 的类型（包递归）")
    void noProjectionConsistencyTypeAnywhereInOrionMain() {
        List<String> hits = ORION_MAIN.stream()
                .filter(c -> "ProjectionConsistency".equals(c.getSimpleName()))
                .map(JavaClass::getName)
                .collect(Collectors.toList());
        assertThat(hits)
                .as("禁止 ProjectionConsistency（任意子包 / enum / class）")
                .isEmpty();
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

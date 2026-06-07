package com.orion.it.arch;

import com.orion.spring.event.integration.IntegrationEventHandlerInvoker;
import com.orion.spring.event.integration.TopicRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * P1-9 Step 4B 验收：旧 @Deprecated shim 接口的运行期注入兼容性。
 *
 * <p>Orion 的「old extends new」兼容策略需要 Spring 实现类同时实现新旧两版接口。
 * 仅实现新接口会令旧类型 {@code @Autowired} 注入失败（{@code NoSuchBeanDefinitionException}），
 * 因为 {@code old extends new} 令 bean 仅是新类型的 instance，不是旧类型的 instance。
 *
 * <p>本测试验证 {@link TopicRegistry} 和 {@link IntegrationEventHandlerInvoker}
 * 都同时实现了新旧接口——这是编译期能力也是运行期必需的。
 */
class ShimInterfaceCompatTest {

    @Nested
    @DisplayName("TopicRegistry 新旧接口兼容")
    class TopicRegistryCompat {

        @Test
        @DisplayName("TopicRegistry 实现新接口 IntegrationEventTopicProvider")
        void implementsNewTopicProvider() {
            assertThat(com.orion.event.core.integration.IntegrationEventTopicProvider.class)
                    .isAssignableFrom(TopicRegistry.class);
        }

        @Test
        @DisplayName("TopicRegistry 实现新接口 IntegrationEventTypeResolver")
        void implementsNewTypeResolver() {
            assertThat(com.orion.event.core.integration.IntegrationEventTypeResolver.class)
                    .isAssignableFrom(TopicRegistry.class);
        }

        @Test
        @DisplayName("TopicRegistry 实现旧 @Deprecated 接口 IntegrationEventTopicProvider（运行期注入兼容）")
        void implementsOldTopicProvider() {
            assertThat(com.orion.core.event.integration.IntegrationEventTopicProvider.class)
                    .isAssignableFrom(TopicRegistry.class);
        }

        @Test
        @DisplayName("TopicRegistry 实现旧 @Deprecated 接口 IntegrationEventTypeResolver（运行期注入兼容）")
        void implementsOldTypeResolver() {
            assertThat(com.orion.core.event.integration.IntegrationEventTypeResolver.class)
                    .isAssignableFrom(TopicRegistry.class);
        }
    }

    @Nested
    @DisplayName("IntegrationEventHandlerInvoker 新旧接口兼容")
    class IntegrationEventHandlerInvokerCompat {

        @Test
        @DisplayName("IntegrationEventHandlerInvoker 实现新接口 IntegrationEventConsumer")
        void implementsNewConsumer() {
            assertThat(com.orion.event.core.integration.IntegrationEventConsumer.class)
                    .isAssignableFrom(IntegrationEventHandlerInvoker.class);
        }

        @Test
        @DisplayName("IntegrationEventHandlerInvoker 实现旧 @Deprecated 接口 IntegrationEventConsumer（运行期注入兼容）")
        void implementsOldConsumer() {
            assertThat(com.orion.core.event.integration.IntegrationEventConsumer.class)
                    .isAssignableFrom(IntegrationEventHandlerInvoker.class);
        }
    }

    @Nested
    @DisplayName("旧接口 extends 新接口——编译兼容 guard")
    class ShimInterfaceHierarchy {

        @Test
        @DisplayName("旧 IntegrationEventConsumer extends 新 IntegrationEventConsumer")
        void oldConsumerExtendsNew() {
            assertThat(com.orion.event.core.integration.IntegrationEventConsumer.class)
                    .isAssignableFrom(com.orion.core.event.integration.IntegrationEventConsumer.class);
        }

        @Test
        @DisplayName("旧 IntegrationEventTopicProvider extends 新 IntegrationEventTopicProvider")
        void oldTopicProviderExtendsNew() {
            assertThat(com.orion.event.core.integration.IntegrationEventTopicProvider.class)
                    .isAssignableFrom(com.orion.core.event.integration.IntegrationEventTopicProvider.class);
        }

        @Test
        @DisplayName("旧 IntegrationEventTypeResolver extends 新 IntegrationEventTypeResolver")
        void oldTypeResolverExtendsNew() {
            assertThat(com.orion.event.core.integration.IntegrationEventTypeResolver.class)
                    .isAssignableFrom(com.orion.core.event.integration.IntegrationEventTypeResolver.class);
        }
    }
}
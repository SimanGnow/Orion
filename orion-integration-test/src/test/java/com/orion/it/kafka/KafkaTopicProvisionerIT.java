package com.orion.it.kafka;

import com.orion.event.core.codec.EventJsonCodec;
import com.orion.event.core.integration.IntegrationEventConsumer;
import com.orion.event.core.integration.IntegrationEventTopicProvider;
import com.orion.event.core.integration.IntegrationEventTypeResolver;
import com.orion.eventbus.kafka.codec.GsonEventJsonCodec;
import com.orion.eventbus.kafka.config.KafkaConsumerAutoConfig;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import com.orion.it.fixture.KafkaContainerFixture;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.util.Properties;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K4 topic 自动创建 Testcontainers IT（验收⑤ {@code autoCreate=true}）。
 *
 * <p>不预建 topic（broker {@code auto.create.topics.enable=false}），上下文刷新后 {@code KafkaTopicProvisioner}
 * 经 {@code KafkaAdmin.createOrModifyTopics} 自动创建业务 + DLT topic；AdminClient.listTopics 验证存在。
 * {@code autoCreate=false} 的「不创建」由 {@code KafkaTopicProvisionerTest}（单测）覆盖；K4 DLT IT 用 {@code autoCreate=false} + 预建。
 */
@SpringBootTest(classes = KafkaTopicProvisionerIT.TestApp.class)
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class KafkaTopicProvisionerIT {

    private static final String GROUP = "k5-topic-provision";
    private static final String TOPIC_A = "k5.auto.a";
    private static final String TOPIC_B = "k5.auto.b";
    private static final Set<String> TOPICS = Set.of(TOPIC_A, TOPIC_B);
    private static final String DLT_SUFFIX = ".dlt";

    @Container
    static final KafkaContainer KAFKA = KafkaContainerFixture.newContainer();

    static {
        KAFKA.start();
        // 故意不预建 topic -- 验证 provisioner 自动创建（broker auto.create 已关）
    }

    @DynamicPropertySource
    static void kafkaProperties(DynamicPropertyRegistry registry) {
        registry.add("orion.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        registry.add("orion.kafka.consumer-group", () -> GROUP);
        registry.add("orion.kafka.topic.auto-create", () -> true);
        registry.add("orion.kafka.topic.partitions", () -> 1);
        registry.add("orion.kafka.topic.replication-factor", () -> 1);
    }

    @SpringBootConfiguration
    @EnableConfigurationProperties(KafkaEventBusProperties.class)
    @ImportAutoConfiguration(KafkaConsumerAutoConfig.class)
    static class TestApp {

        @Bean
        EventJsonCodec eventJsonCodec() {
            return new GsonEventJsonCodec();
        }

        @Bean
        IntegrationEventTopicProvider topicProvider() {
            return () -> TOPICS;
        }

        @Bean
        IntegrationEventTypeResolver typeResolver() {
            return topic -> null;
        }

        /** 满足 KafkaConsumerAutoConfig 类级 @ConditionalOnBean(IntegrationEventConsumer)；本 IT 不消费消息。 */
        @Bean
        IntegrationEventConsumer integrationEventConsumer() {
            return eventData -> { };
        }
    }

    @Test
    void autoCreateTrueProvisionsBusinessAndDltTopics() {
        // 上下文刷新后 provisioner 已建 topic；listTopics 异步，await 至出现
        Awaitility.await().atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> assertThat(listTopics())
                        .contains(TOPIC_A, TOPIC_A + DLT_SUFFIX, TOPIC_B, TOPIC_B + DLT_SUFFIX));
    }

    private static Set<String> listTopics() throws Exception {
        Properties properties = new Properties();
        properties.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (AdminClient admin = AdminClient.create(properties)) {
            return admin.listTopics().names().get();
        }
    }
}

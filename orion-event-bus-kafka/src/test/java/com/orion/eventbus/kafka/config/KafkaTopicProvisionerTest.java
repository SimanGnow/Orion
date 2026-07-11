package com.orion.eventbus.kafka.config;

import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.core.KafkaAdmin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2.1-K4 {@link KafkaTopicProvisioner} 单测（验收⑤ topic 创建策略）。
 *
 * <p>{@code autoCreate=true} -> 每个逻辑 topic 产生业务 {@link NewTopic} + DLT {@link NewTopic}（partitions /
 * replicationFactor 取 properties，对齐 {@code buildTopic}/{@code buildDltTopic}）；{@code autoCreate=false} -> 空集、
 * 不调 {@code KafkaAdmin.createOrModifyTopics}。真 broker 端到端由 {@code KafkaDltRecoveryIT} 验证。
 */
class KafkaTopicProvisionerTest {

    @Test
    void buildTopicsCreatesBusinessAndDltPerLogicalTopicWhenAutoCreateTrue() {
        KafkaEventBusProperties properties = properties(true);
        KafkaTopicProvisioner provisioner = new KafkaTopicProvisioner(
                kafkaAdminProvider(null), () -> Set.of("orders", "payments"), properties);

        List<NewTopic> topics = Arrays.asList(provisioner.buildTopics());

        assertThat(topics).extracting(NewTopic::name)
                .containsExactlyInAnyOrder("orion.orders", "orion.orders.dlt", "orion.payments", "orion.payments.dlt");
        assertThat(topics).allSatisfy(t -> {
            assertThat(t.numPartitions()).isEqualTo(3);
            assertThat(t.replicationFactor()).isEqualTo((short) 1);
        });
    }

    @Test
    void buildTopicsEmptyWhenAutoCreateFalse() {
        KafkaEventBusProperties properties = properties(false);
        KafkaTopicProvisioner provisioner = new KafkaTopicProvisioner(
                kafkaAdminProvider(null), () -> Set.of("orders"), properties);

        assertThat(provisioner.buildTopics()).isEmpty();
    }

    @Test
    void afterSingletonsInstantiatedCreatesTopicsViaAdminWhenAutoCreateTrue() {
        KafkaEventBusProperties properties = properties(true);
        RecordingKafkaAdmin admin = new RecordingKafkaAdmin();
        KafkaTopicProvisioner provisioner = new KafkaTopicProvisioner(
                kafkaAdminProvider(admin), () -> Set.of("orders"), properties);

        provisioner.afterSingletonsInstantiated();

        assertThat(admin.created).extracting(NewTopic::name)
                .containsExactlyInAnyOrder("orion.orders", "orion.orders.dlt");
    }

    @Test
    void afterSingletonsInstantiatedNoOpsWhenAutoCreateFalse() {
        KafkaEventBusProperties properties = properties(false);
        RecordingKafkaAdmin admin = new RecordingKafkaAdmin();
        KafkaTopicProvisioner provisioner = new KafkaTopicProvisioner(
                kafkaAdminProvider(admin), () -> Set.of("orders"), properties);

        provisioner.afterSingletonsInstantiated();

        assertThat(admin.created).isEmpty();
    }

    private static KafkaEventBusProperties properties(boolean autoCreate) {
        KafkaEventBusProperties p = new KafkaEventBusProperties();
        p.setTopicPrefix("orion.");
        p.getTopic().setAutoCreate(autoCreate);
        p.getTopic().setPartitions(3);
        p.getTopic().setReplicationFactor(1);
        return p;
    }

    private static ObjectProvider<KafkaAdmin> kafkaAdminProvider(KafkaAdmin admin) {
        return new ObjectProvider<>() {
            @Override
            public KafkaAdmin getObject() {
                return getObject();
            }

            @Override
            public KafkaAdmin getObject(Object... args) {
                return admin;
            }

            @Override
            public KafkaAdmin getIfAvailable() {
                return admin;
            }

            @Override
            public KafkaAdmin getIfUnique() {
                return admin;
            }
        };
    }

    static final class RecordingKafkaAdmin extends KafkaAdmin {
        final List<NewTopic> created = new ArrayList<>();

        RecordingKafkaAdmin() {
            super(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9092"));
        }

        @Override
        public void createOrModifyTopics(NewTopic... topics) {
            created.addAll(Arrays.asList(topics));
        }
    }
}

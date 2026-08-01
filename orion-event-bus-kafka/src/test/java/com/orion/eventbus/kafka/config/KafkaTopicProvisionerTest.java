package com.orion.eventbus.kafka.config;

import com.orion.event.core.receive.EventTopicProvider;
import com.orion.eventbus.kafka.config.properties.KafkaEventBusProperties;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaAdmin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 2.1-K4 {@link KafkaTopicProvisioner} 单测（验收⑤ topic 创建策略）。
 *
 * <p>{@code autoCreate=true} -> 每个逻辑 topic 产生业务 {@link NewTopic} + DLT {@link NewTopic}（partitions /
 * replicationFactor 取 properties，对齐 {@code buildTopic}/{@code buildDltTopic}）；{@code autoCreate=false} 或无
 * topicProvider（publisher-only）-> 空集、不调 {@code KafkaAdmin.createOrModifyTopics}。配置 fail-fast
 * （review followup#5：partitions<1 / replicationFactor∉[1,Short.MAX] 抛异常）。真 broker 端到端由 {@code KafkaTopicProvisionerIT} 验证。
 */
class KafkaTopicProvisionerTest {

    @Test
    void constructorDependsOnNeutralTopicProvider() {
        assertThat(KafkaTopicProvisioner.class.getConstructors())
                .singleElement()
                .satisfies(constructor -> assertThat(constructor.getParameterTypes()[1])
                        .isEqualTo(EventTopicProvider.class));
    }

    @Test
    void buildTopicsCreatesBusinessAndDltPerLogicalTopicWhenAutoCreateTrue() {
        KafkaEventBusProperties properties = properties(true);
        KafkaTopicProvisioner provisioner = new KafkaTopicProvisioner(
                new RecordingKafkaAdmin(), () -> Set.of("orders", "payments"), properties);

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
                new RecordingKafkaAdmin(), () -> Set.of("orders"), properties);

        assertThat(provisioner.buildTopics()).isEmpty();
    }

    @Test
    void buildTopicsEmptyWhenTopicProviderAbsent() {
        // review followup#1：publisher-only 无 topicProvider -> no-op（不 NPE）
        KafkaTopicProvisioner provisioner = new KafkaTopicProvisioner(
                new RecordingKafkaAdmin(), null, properties(true));

        assertThat(provisioner.buildTopics()).isEmpty();
    }

    @Test
    void afterSingletonsInstantiatedCreatesTopicsViaAdminWhenAutoCreateTrue() {
        KafkaEventBusProperties properties = properties(true);
        RecordingKafkaAdmin admin = new RecordingKafkaAdmin();
        KafkaTopicProvisioner provisioner = new KafkaTopicProvisioner(admin, () -> Set.of("orders"), properties);

        provisioner.afterSingletonsInstantiated();

        assertThat(admin.created).extracting(NewTopic::name)
                .containsExactlyInAnyOrder("orion.orders", "orion.orders.dlt");
    }

    @Test
    void afterSingletonsInstantiatedNoOpsWhenAutoCreateFalse() {
        KafkaEventBusProperties properties = properties(false);
        RecordingKafkaAdmin admin = new RecordingKafkaAdmin();
        KafkaTopicProvisioner provisioner = new KafkaTopicProvisioner(admin, () -> Set.of("orders"), properties);

        provisioner.afterSingletonsInstantiated();

        assertThat(admin.created).isEmpty();
    }

    @Test
    void buildTopicsFailsFastWhenPartitionsBelowOne() {
        KafkaEventBusProperties properties = properties(true);
        properties.getTopic().setPartitions(0);

        KafkaTopicProvisioner provisioner = new KafkaTopicProvisioner(
                new RecordingKafkaAdmin(), () -> Set.of("orders"), properties);

        assertThatThrownBy(provisioner::buildTopics)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("partitions");
    }

    @Test
    void buildTopicsFailsFastWhenReplicationFactorOutOfRange() {
        KafkaEventBusProperties properties = properties(true);
        properties.getTopic().setReplicationFactor(0);

        KafkaTopicProvisioner provisioner = new KafkaTopicProvisioner(
                new RecordingKafkaAdmin(), () -> Set.of("orders"), properties);

        assertThatThrownBy(provisioner::buildTopics)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("replication-factor");
    }

    @Test
    void buildTopicsFailsFastWhenReplicationFactorExceedsShortMax() {
        // review followup#3 Minor：replicationFactor > Short.MAX_VALUE fail-fast（避免 int->short 截断溢出）
        KafkaEventBusProperties properties = properties(true);
        properties.getTopic().setReplicationFactor(Short.MAX_VALUE + 1);

        KafkaTopicProvisioner provisioner = new KafkaTopicProvisioner(
                new RecordingKafkaAdmin(), () -> Set.of("orders"), properties);

        assertThatThrownBy(provisioner::buildTopics)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("replication-factor");
    }

    private static KafkaEventBusProperties properties(boolean autoCreate) {
        KafkaEventBusProperties p = new KafkaEventBusProperties();
        p.setTopicPrefix("orion.");
        p.getTopic().setAutoCreate(autoCreate);
        p.getTopic().setPartitions(3);
        p.getTopic().setReplicationFactor(1);
        return p;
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

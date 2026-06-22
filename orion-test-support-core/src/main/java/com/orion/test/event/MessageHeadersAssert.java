package com.orion.test.event;

import com.orion.api.event.Delivery;
import com.orion.api.event.EventProcessingMode;
import com.orion.api.event.MessageHeaders;
import org.assertj.core.api.Assertions;

/**
 * {@link MessageHeaders} 断言 DSL（P3-2a）。
 *
 * <p>链式断言默认值红线（ADR-0003 §2.1 裁决一 + 10 §7.4.2）：
 * {@code delivery=LOCAL} / {@code mode=AUTO} / {@code partitionKey=arId}（无 {@code arId} 回退 {@code eventId}） /
 * {@code topic}（仅 {@code delivery≠LOCAL} 时必显式） / {@code schemaVersion}（来自 {@code @RegisteredEvent.version()}）。
 *
 * <p>仅依赖 {@code orion-api}（经 orion-core 传递）+ AssertJ + JUnit（test-support-core 现有依赖），
 * <b>不引入 starter 依赖</b>。
 *
 * <p>典型用法：
 * <pre>{@code
 * MessageHeaders headers = metadataResolver.resolve(MyEvent.class, "ar-1", "evt-1");
 * MessageHeadersAssert.assertThat(headers)
 *     .hasDelivery(Delivery.LOCAL)
 *     .hasMode(EventProcessingMode.AUTO)
 *     .hasPartitionKey("ar-1")
 *     .hasNoTopic();
 * }</pre>
 *
 * @since P3-2a
 */
public final class MessageHeadersAssert {

    private final MessageHeaders actual;

    private MessageHeadersAssert(MessageHeaders actual) {
        this.actual = actual;
    }

    public static MessageHeadersAssert assertThat(MessageHeaders actual) {
        return new MessageHeadersAssert(actual);
    }

    public MessageHeadersAssert hasDelivery(Delivery expected) {
        Assertions.assertThat((Object) actual.getDelivery())
                .as("delivery header")
                .isEqualTo(expected);
        return this;
    }

    public MessageHeadersAssert hasMode(EventProcessingMode expected) {
        Assertions.assertThat((Object) actual.getMode())
                .as("mode header")
                .isEqualTo(expected);
        return this;
    }

    public MessageHeadersAssert hasTopic(String expected) {
        Assertions.assertThat(actual.getTopic())
                .as("topic header")
                .isEqualTo(expected);
        return this;
    }

    public MessageHeadersAssert hasNoTopic() {
        Assertions.assertThat(actual.getTopic())
                .as("topic header should be absent for delivery=LOCAL")
                .isNull();
        return this;
    }

    public MessageHeadersAssert hasPartitionKey(String expected) {
        Assertions.assertThat(actual.getPartitionKey())
                .as("partitionKey header")
                .isEqualTo(expected);
        return this;
    }

    public MessageHeadersAssert hasSchemaVersion(int expected) {
        Assertions.assertThat(actual.getSchemaVersion())
                .as("schemaVersion header")
                .isEqualTo(Integer.toString(expected));
        return this;
    }

    public MessageHeadersAssert hasNoSchemaVersion() {
        Assertions.assertThat(actual.getSchemaVersion())
                .as("schemaVersion header should be absent when @RegisteredEvent missing")
                .isNull();
        return this;
    }

    public MessageHeadersAssert hasEntry(String key, String expected) {
        Assertions.assertThat(actual.get(key))
                .as("header %s", key)
                .isEqualTo(expected);
        return this;
    }

    public MessageHeadersAssert hasNoEntry(String key) {
        Assertions.assertThat(actual.get(key))
                .as("header %s should be absent", key)
                .isNull();
        return this;
    }
}
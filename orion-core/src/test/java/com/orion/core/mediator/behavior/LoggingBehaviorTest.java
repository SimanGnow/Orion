package com.orion.core.mediator.behavior;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.orion.api.command.Request;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.ExchangeType;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoggingBehaviorTest {

    @Test
    void directFilterLogsStartAndCompletionAndInvokesNextOnce() throws Exception {
        LoggingBehavior behavior = new LoggingBehavior();
        AtomicInteger nextInvocations = new AtomicInteger();

        try (LogCapture capture = LogCapture.start()) {
            behavior.filter(new TestExchange(new TestRequest()), exchange -> nextInvocations.incrementAndGet());

            assertThat(nextInvocations).hasValue(1);
            assertThat(capture.messages())
                    .anyMatch(message -> message.contains("Processing request: TestRequest"))
                    .anyMatch(message -> message.contains("Request TestRequest completed in"));
        }
    }

    @Test
    void directFilterWrapsCheckedDownstreamFailureAndLogsIt() {
        LoggingBehavior behavior = new LoggingBehavior();
        IOException failure = new IOException("next");

        try (LogCapture capture = LogCapture.start()) {
            assertThatThrownBy(() -> behavior.filter(new TestExchange(new TestRequest()),
                    exchange -> {
                        throw failure;
                    }))
                    .isInstanceOf(RuntimeException.class)
                    .satisfies(thrown -> assertThat(thrown.getCause()).isSameAs(failure));

            assertThat(capture.messages())
                    .anyMatch(message -> message.contains("Request TestRequest failed after"));
        }
    }

    @Test
    void directFilterRethrowsRuntimeDownstreamFailureAndLogsIt() {
        LoggingBehavior behavior = new LoggingBehavior();
        IllegalStateException failure = new IllegalStateException("next");

        try (LogCapture capture = LogCapture.start()) {
            assertThatThrownBy(() -> behavior.filter(new TestExchange(new TestRequest()),
                    exchange -> {
                        throw failure;
                    }))
                    .isSameAs(failure);

            assertThat(capture.messages())
                    .anyMatch(message -> message.contains("Request TestRequest failed after"));
        }
    }

    private record TestRequest() implements Request {
    }

    private static final class TestExchange implements Exchange<Request> {
        private final Request request;
        private final Map<String, Object> attributes = new HashMap<>();
        private Object result;

        private TestExchange(Request request) {
            this.request = request;
        }

        @Override
        public ExchangeType type() {
            return ExchangeType.COMMAND;
        }

        @Override
        public Request request() {
            return request;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <V> V attribute(String key) {
            return (V) attributes.get(key);
        }

        @Override
        public void setAttribute(String key, Object value) {
            attributes.put(key, value);
        }

        @Override
        public Object result() {
            return result;
        }

        @Override
        public void setResult(Object result) {
            this.result = result;
        }
    }

    private static final class LogCapture implements AutoCloseable {
        private final Logger logger;
        private final ListAppender<ILoggingEvent> appender;

        private LogCapture(Logger logger, ListAppender<ILoggingEvent> appender) {
            this.logger = logger;
            this.appender = appender;
        }

        static LogCapture start() {
            Logger logger = (Logger) LoggerFactory.getLogger(LoggingBehavior.class);
            ListAppender<ILoggingEvent> appender = new ListAppender<>();
            appender.start();
            logger.addAppender(appender);
            return new LogCapture(logger, appender);
        }

        Iterable<String> messages() {
            return appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
        }

        @Override
        public void close() {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}

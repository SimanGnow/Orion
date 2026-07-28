package com.orion.spring.mediator.behavior;

import com.orion.api.command.Request;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.ExchangeType;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Path;
import jakarta.validation.Validator;
import jakarta.validation.executable.ExecutableValidator;
import jakarta.validation.metadata.BeanDescriptor;
import jakarta.validation.metadata.ConstraintDescriptor;
import org.junit.jupiter.api.Test;
import org.springframework.validation.annotation.Validated;

import java.io.IOException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ValidationBehaviorTest {

    private final RecordingValidator validator = new RecordingValidator();
    private final ValidationBehavior behavior = new ValidationBehavior(validator);

    @Test
    void invalidValidatedRequestShortCircuitsBeforeNext() {
        ValidatedRequest request = new ValidatedRequest();
        validator.violations = Set.of(new SimpleConstraintViolation<>("name", "must not be blank"));
        AtomicInteger nextInvocations = new AtomicInteger();

        assertThatThrownBy(() -> behavior.filter(new TestExchange(request),
                exchange -> nextInvocations.incrementAndGet()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("name");

        assertThat(nextInvocations).hasValue(0);
    }

    @Test
    void validValidatedRequestInvokesNextOnce() throws Exception {
        ValidatedRequest request = new ValidatedRequest();
        validator.violations = Set.of();
        AtomicInteger nextInvocations = new AtomicInteger();

        behavior.filter(new TestExchange(request), exchange -> nextInvocations.incrementAndGet());

        assertThat(nextInvocations).hasValue(1);
    }

    @Test
    void checkedDownstreamFailureIsWrappedOnce() {
        ValidatedRequest request = new ValidatedRequest();
        validator.violations = Set.of();
        IOException failure = new IOException("next");

        assertThatThrownBy(() -> behavior.filter(new TestExchange(request),
                exchange -> {
                    throw failure;
                }))
                .isInstanceOf(RuntimeException.class)
                .satisfies(thrown -> assertThat(thrown.getCause()).isSameAs(failure));
    }

    @Validated
    private static final class ValidatedRequest implements Request {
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

    private static final class RecordingValidator implements Validator {
        private Set<? extends ConstraintViolation<?>> violations = Set.of();

        @Override
        @SuppressWarnings({"unchecked", "rawtypes"})
        public <T> Set<ConstraintViolation<T>> validate(T object, Class<?>... groups) {
            return (Set) violations;
        }

        @Override
        public <T> Set<ConstraintViolation<T>> validateProperty(T object, String propertyName, Class<?>... groups) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public <T> Set<ConstraintViolation<T>> validateValue(Class<T> beanType,
                                                               String propertyName,
                                                               Object value,
                                                               Class<?>... groups) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public BeanDescriptor getConstraintsForClass(Class<?> clazz) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public <T> T unwrap(Class<T> type) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public ExecutableValidator forExecutables() {
            throw new UnsupportedOperationException("not used");
        }
    }

    private static final class SimpleConstraintViolation<T> implements ConstraintViolation<T> {
        private final Path path;
        private final String message;

        private SimpleConstraintViolation(String path, String message) {
            this.path = new SimplePath(path);
            this.message = message;
        }

        @Override
        public String getMessage() {
            return message;
        }

        @Override
        public String getMessageTemplate() {
            return message;
        }

        @Override
        public T getRootBean() {
            return null;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Class<T> getRootBeanClass() {
            return (Class<T>) Object.class;
        }

        @Override
        public Object getLeafBean() {
            return null;
        }

        @Override
        public Object[] getExecutableParameters() {
            return null;
        }

        @Override
        public Object getExecutableReturnValue() {
            return null;
        }

        @Override
        public Path getPropertyPath() {
            return path;
        }

        @Override
        public Object getInvalidValue() {
            return null;
        }

        @Override
        public ConstraintDescriptor<?> getConstraintDescriptor() {
            return null;
        }

        @Override
        public <U> U unwrap(Class<U> type) {
            throw new UnsupportedOperationException("not used");
        }
    }

    private record SimplePath(String value) implements Path {
        @Override
        public Iterator<Node> iterator() {
            return Set.<Node>of().iterator();
        }

        @Override
        public String toString() {
            return value;
        }
    }
}

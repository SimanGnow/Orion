package com.orion.core.mediator.behavior;

import com.orion.api.command.Command;
import com.orion.api.command.Request;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.ExchangeType;
import com.orion.core.application.mediator.CommandLock;
import com.orion.core.application.mediator.LockConfig;
import com.orion.core.exception.CommandLockedException;
import com.orion.lock.DistributedLock;
import com.orion.lock.LockAdapter;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CommandLockBehaviorTest {

    @Test
    void plainCommandDoesNotAcquireLockAndInvokesNextOnce() throws Exception {
        RecordingDistributedLock lock = new RecordingDistributedLock();
        CommandLockBehavior behavior = new CommandLockBehavior(lock);
        AtomicInteger nextInvocations = new AtomicInteger();

        behavior.filter(new TestExchange(new PlainCommand()), exchange -> nextInvocations.incrementAndGet());

        assertThat(nextInvocations).hasValue(1);
        assertThat(lock.tryAcquireCalls).hasValue(0);
        assertThat(lock.releaseCalls).hasValue(0);
    }

    @Test
    void lockedCommandWithoutLockShortCircuitsBeforeNext() {
        RecordingDistributedLock lock = new RecordingDistributedLock();
        lock.adapter = null;
        CommandLockBehavior behavior = new CommandLockBehavior(lock);
        AtomicInteger nextInvocations = new AtomicInteger();

        assertThatThrownBy(() -> behavior.filter(new TestExchange(new LockedCommand(new LockConfig("order"))),
                exchange -> nextInvocations.incrementAndGet()))
                .isInstanceOf(CommandLockedException.class);

        assertThat(nextInvocations).hasValue(0);
        assertThat(lock.releaseCalls).hasValue(0);
    }

    @Test
    void successfulLockedCommandReleasesExactlyOnceAfterNext() throws Exception {
        RecordingDistributedLock lock = new RecordingDistributedLock();
        lock.adapter = new LockAdapter("token", lock);
        CommandLockBehavior behavior = new CommandLockBehavior(lock);
        AtomicInteger nextInvocations = new AtomicInteger();

        behavior.filter(new TestExchange(new LockedCommand(new LockConfig("order"))),
                exchange -> nextInvocations.incrementAndGet());

        assertThat(nextInvocations).hasValue(1);
        assertThat(lock.tryAcquireCalls).hasValue(1);
        assertThat(lock.releaseCalls).hasValue(1);
    }

    @Test
    void checkedDownstreamFailureIsWrappedOnce() {
        RecordingDistributedLock lock = new RecordingDistributedLock();
        lock.adapter = new LockAdapter("token", lock);
        CommandLockBehavior behavior = new CommandLockBehavior(lock);
        IOException failure = new IOException("next");

        assertThatThrownBy(() -> behavior.filter(new TestExchange(new LockedCommand(new LockConfig("order"))),
                exchange -> {
                    throw failure;
                }))
                .isInstanceOf(RuntimeException.class)
                .satisfies(thrown -> assertThat(thrown.getCause()).isSameAs(failure));

        assertThat(lock.releaseCalls).hasValue(1);
    }

    @Test
    void acquisitionAndReleaseCheckedFailuresEscapeWithoutNewWrapper() {
        IOException acquireFailure = new IOException("acquire");
        RecordingDistributedLock acquireLock = new RecordingDistributedLock();
        acquireLock.acquireFailure = acquireFailure;
        CommandLockBehavior acquireBehavior = new CommandLockBehavior(acquireLock);

        assertThatThrownBy(() -> acquireBehavior.filter(new TestExchange(new LockedCommand(new LockConfig("order"))),
                exchange -> {
                }))
                .isSameAs(acquireFailure);

        IOException releaseFailure = new IOException("release");
        RecordingDistributedLock releaseLock = new RecordingDistributedLock();
        releaseLock.adapter = new LockAdapter("token", releaseLock);
        releaseLock.releaseFailure = releaseFailure;
        CommandLockBehavior releaseBehavior = new CommandLockBehavior(releaseLock);

        assertThatThrownBy(() -> releaseBehavior.filter(new TestExchange(new LockedCommand(new LockConfig("order"))),
                exchange -> {
                }))
                .isSameAs(releaseFailure);
    }

    private record PlainCommand() implements Command<String> {
    }

    private record LockedCommand(LockConfig config) implements Command<String>, CommandLock {
    }

    private static final class RecordingDistributedLock implements DistributedLock {
        private final AtomicInteger tryAcquireCalls = new AtomicInteger();
        private final AtomicInteger releaseCalls = new AtomicInteger();
        private LockAdapter adapter;
        private Exception acquireFailure;
        private Exception releaseFailure;

        @Override
        public LockAdapter acquire(String key, long leaseTime, TimeUnit unit, boolean isFair) {
            throw new UnsupportedOperationException("not used");
        }

        @Override
        public LockAdapter tryAcquire(String key, long waitTime, long leaseTime, TimeUnit unit, boolean isFair)
                throws Exception {
            tryAcquireCalls.incrementAndGet();
            if (acquireFailure != null) {
                throw acquireFailure;
            }
            return adapter;
        }

        @Override
        public void release(Object lock) throws Exception {
            releaseCalls.incrementAndGet();
            if (releaseFailure != null) {
                throw releaseFailure;
            }
        }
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
}

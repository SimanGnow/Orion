package com.orion.core.application.mediator.impl;

import com.orion.api.annotation.CommandHandler;
import com.orion.api.annotation.QueryHandler;
import com.orion.api.command.Command;
import com.orion.api.command.Query;
import com.orion.api.command.Request;
import com.orion.api.filter.Exchange;
import com.orion.api.filter.ExchangeType;
import com.orion.api.filter.Filter;
import com.orion.api.filter.FilterChain;
import com.orion.api.filter.FilterType;
import com.orion.core.application.RequestHandler;
import com.orion.core.application.mediator.PipelineBehavior;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MediatorFilterChainTest {

    @Test
    void commandFiltersRunInOrderAroundHandler() {
        PipelineBehaviorRegistry registry = new PipelineBehaviorRegistry()
                .addFilter(new TraceFilter("second", 20))
                .addFilter(new TraceFilter("first", 10));

        Mediator mediator = mediatorWith(registry, CommandTestHandler.class);
        TraceCommand command = new TraceCommand(new ArrayList<>());

        String result = mediator.send(command);

        assertThat(result).isEqualTo("command-result");
        assertThat(command.trace()).containsExactly(
                "first-before",
                "second-before",
                "handler",
                "second-after",
                "first-after"
        );
    }

    @Test
    void queryChainSkipsCommandOnlyFilters() {
        PipelineBehaviorRegistry registry = new PipelineBehaviorRegistry()
                .addFilter(new CommandOnlyFilter())
                .addFilter(new QueryAndCommandFilter());

        Mediator mediator = mediatorWith(registry, QueryTestHandler.class);
        TraceQuery query = new TraceQuery(new ArrayList<>());

        String result = mediator.send(query);

        assertThat(result).isEqualTo("query-result");
        assertThat(query.trace()).containsExactly("query-command-filter", "query-handler");
    }

    @Test
    void legacyPipelineBehaviorDefaultsToCommandOnly() {
        LegacyBehavior behavior = new LegacyBehavior();
        PipelineBehaviorRegistry registry = new PipelineBehaviorRegistry().addBehavior(behavior);
        Mediator mediator = mediatorWith(registry, CommandTestHandler.class, QueryTestHandler.class);

        mediator.send(new TraceCommand(new ArrayList<>()));
        mediator.send(new TraceQuery(new ArrayList<>()));

        assertThat(behavior.invoked).isEqualTo(1);
    }

    @Test
    void filterRegistryInvalidatesCachedChainsWhenNewFilterIsRegistered() {
        PipelineBehaviorRegistry registry = new PipelineBehaviorRegistry()
                .addFilter(new TraceFilter("first", 10));

        assertThat(registry.<Exchange<Request>>getFilters(ExchangeType.COMMAND)).hasSize(1);

        registry.addFilter(new TraceFilter("second", 20));

        assertThat(registry.<Exchange<Request>>getFilters(ExchangeType.COMMAND)).hasSize(2);
    }

    @Test
    void shortCircuitFilterReturnsExchangeResultWithoutCallingHandler() {
        PipelineBehaviorRegistry registry = new PipelineBehaviorRegistry()
                .addFilter(new ShortCircuitFilter());

        Mediator mediator = mediatorWith(registry, CommandTestHandler.class);
        TraceCommand command = new TraceCommand(new ArrayList<>());

        String result = mediator.send(command);

        assertThat(result).isEqualTo("short-circuit-result");
        assertThat(command.trace()).containsExactly("short-circuit");
    }

    private static Mediator mediatorWith(PipelineBehaviorRegistry registry, Class<?>... handlerTypes) {
        GenericApplicationContext context = new GenericApplicationContext();
        for (Class<?> handlerType : handlerTypes) {
            context.registerBean(handlerType);
        }
        context.refresh();
        return new Mediator(new HandlerRegistry(context), registry);
    }

    record TraceCommand(List<String> trace) implements Command<String> {
    }

    record TraceQuery(List<String> trace) implements Query<String> {
    }

    @CommandHandler
    static class CommandTestHandler implements RequestHandler<TraceCommand, String> {
        @Override
        public String exec(TraceCommand request) {
            request.trace().add("handler");
            return "command-result";
        }
    }

    @QueryHandler
    static class QueryTestHandler implements RequestHandler<TraceQuery, String> {
        @Override
        public String exec(TraceQuery request) {
            request.trace().add("query-handler");
            return "query-result";
        }
    }

    @FilterType(ExchangeType.COMMAND)
    static class TraceFilter implements Filter<Exchange<Request>> {
        private final String name;
        private final int order;

        TraceFilter(String name, int order) {
            this.name = name;
            this.order = order;
        }

        @Override
        public void filter(Exchange<Request> exchange, FilterChain<Exchange<Request>> next) throws Exception {
            TraceCommand command = (TraceCommand) exchange.request();
            command.trace().add(name + "-before");
            next.next(exchange);
            command.trace().add(name + "-after");
        }

        @Override
        public int order() {
            return order;
        }
    }

    @FilterType(ExchangeType.COMMAND)
    static class CommandOnlyFilter implements Filter<Exchange<Request>> {
        @Override
        public void filter(Exchange<Request> exchange, FilterChain<Exchange<Request>> next) throws Exception {
            throw new AssertionError("Command-only filter must not run for query exchanges");
        }
    }

    @FilterType({ExchangeType.COMMAND, ExchangeType.QUERY})
    static class QueryAndCommandFilter implements Filter<Exchange<Request>> {
        @Override
        public void filter(Exchange<Request> exchange, FilterChain<Exchange<Request>> next) throws Exception {
            TraceQuery query = (TraceQuery) exchange.request();
            query.trace().add("query-command-filter");
            next.next(exchange);
        }
    }

    static class LegacyBehavior implements PipelineBehavior<Request, Object> {
        private int invoked;

        @Override
        public Object handle(Request request, Next<Request, Object> next) {
            invoked++;
            return next.invoke(request);
        }
    }

    @FilterType(ExchangeType.COMMAND)
    static class ShortCircuitFilter implements Filter<Exchange<Request>> {
        @Override
        public void filter(Exchange<Request> exchange, FilterChain<Exchange<Request>> next) {
            TraceCommand command = (TraceCommand) exchange.request();
            command.trace().add("short-circuit");
            exchange.setResult("short-circuit-result");
        }
    }
}

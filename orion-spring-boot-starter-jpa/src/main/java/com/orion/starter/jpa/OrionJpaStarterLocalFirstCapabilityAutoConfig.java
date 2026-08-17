package com.orion.starter.jpa;

import com.orion.event.core.delivery.LocalFirstDeliveryCapability;
import com.orion.event.core.domain.EventDispatcher;
import com.orion.event.core.receive.ReceiptAwareEventExecutor;
import com.orion.event.core.receive.ReceivedEventRepository;
import com.orion.event.transport.EventTransport;
import com.orion.outbox.core.port.OutboxChannelPublisher;
import com.orion.outbox.core.service.DefaultOutboxChannelPublisher;
import com.orion.spring.event.receive.ReceivedEventHandlerInvoker;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.List;

/** LOCAL_FIRST 安全拓扑能力的 canonical starter-JPA 装配。 */
@AutoConfiguration(after = OrionJpaStarterReceiptInvokerAutoConfig.class)
public class OrionJpaStarterLocalFirstCapabilityAutoConfig {

    public static final String CAPABILITY_BEAN_NAME =
            LocalFirstDeliveryCapability.CANONICAL_BEAN_NAME;

    @Bean(CAPABILITY_BEAN_NAME)
    public LocalFirstDeliveryCapability localFirstDeliveryCapability(
            ObjectProvider<EventTransport> transports,
            ObjectProvider<ReceivedEventRepository> repositories,
            ObjectProvider<ReceiptAwareEventExecutor> receiptExecutors,
            ObjectProvider<EventDispatcher> dispatchers,
            ObjectProvider<ReceivedEventHandlerInvoker> brokerInvokers,
            ObjectProvider<OutboxChannelPublisher> channelPublishers) {
        List<EventTransport> transportCandidates = transports.orderedStream().toList();
        if (transportCandidates.size() != 1) {
            return LocalFirstDeliveryCapability.disabled(
                    "LOCAL_FIRST requires exactly one EventTransport; found "
                            + transportCandidates.size());
        }
        List<ReceivedEventRepository> repositoryCandidates =
                repositories.orderedStream().toList();
        if (repositoryCandidates.size() != 1) {
            return LocalFirstDeliveryCapability.disabled(
                    "LOCAL_FIRST requires exactly one ReceivedEventRepository; found "
                            + repositoryCandidates.size());
        }
        List<ReceiptAwareEventExecutor> receiptExecutorCandidates =
                receiptExecutors.orderedStream().toList();
        if (receiptExecutorCandidates.size() != 1) {
            return LocalFirstDeliveryCapability.disabled(
                    "LOCAL_FIRST requires exactly one ReceiptAwareEventExecutor; found "
                            + receiptExecutorCandidates.size());
        }
        ReceiptAwareEventExecutor receiptExecutor = receiptExecutorCandidates.getFirst();

        List<EventDispatcher> dispatcherCandidates = dispatchers.orderedStream().toList();
        if (dispatcherCandidates.size() != 1) {
            return LocalFirstDeliveryCapability.disabled(
                    "LOCAL_FIRST requires exactly one EventDispatcher; found "
                            + dispatcherCandidates.size());
        }
        EventDispatcher localDispatcher = dispatcherCandidates.getFirst();

        List<ReceivedEventHandlerInvoker> invokerCandidates =
                brokerInvokers.orderedStream().toList();
        if (invokerCandidates.size() != 1) {
            return LocalFirstDeliveryCapability.disabled(
                    "LOCAL_FIRST requires exactly one ReceivedEventHandlerInvoker; found "
                            + invokerCandidates.size());
        }
        ReceivedEventHandlerInvoker brokerInvoker = invokerCandidates.getFirst();
        if (localDispatcher.handlerRegistryIdentity()
                != brokerInvoker.handlerRegistryIdentity()) {
            return LocalFirstDeliveryCapability.disabled(
                    "LOCAL_FIRST local and broker dispatchers must share the same EventHandlerRegistry");
        }
        if (brokerInvoker.receiptExecutorIdentity() != receiptExecutor) {
            return LocalFirstDeliveryCapability.disabled(
                    "LOCAL_FIRST broker invoker must use the canonical ReceiptAwareEventExecutor");
        }

        List<OutboxChannelPublisher> channelPublisherCandidates =
                channelPublishers.orderedStream().toList();
        if (channelPublisherCandidates.size() != 1) {
            return LocalFirstDeliveryCapability.disabled(
                    "LOCAL_FIRST requires exactly one OutboxChannelPublisher; found "
                            + channelPublisherCandidates.size());
        }
        if (!(channelPublisherCandidates.getFirst()
                instanceof DefaultOutboxChannelPublisher channelPublisher)) {
            return LocalFirstDeliveryCapability.disabled(
                    "LOCAL_FIRST requires a provable DefaultOutboxChannelPublisher");
        }
        if (channelPublisher.localDispatcherIdentity() != localDispatcher) {
            return LocalFirstDeliveryCapability.disabled(
                    "LOCAL_FIRST Outbox publisher must use the canonical local dispatcher");
        }
        if (channelPublisher.receiptExecutorIdentity() != receiptExecutor) {
            return LocalFirstDeliveryCapability.disabled(
                    "LOCAL_FIRST Outbox publisher must use the canonical ReceiptAwareEventExecutor");
        }
        if (channelPublisher.distributedPublisherIdentity() != transportCandidates.getFirst()) {
            return LocalFirstDeliveryCapability.disabled(
                    "LOCAL_FIRST Outbox publisher must use the canonical EventTransport");
        }

        String consumerId = brokerInvoker.getConsumerId();
        if (consumerId == null || consumerId.isBlank() || "__default__".equals(consumerId)) {
            return LocalFirstDeliveryCapability.disabled(
                    "LOCAL_FIRST requires an exact consumerId other than __default__");
        }
        return LocalFirstDeliveryCapability.enabled(consumerId);
    }
}

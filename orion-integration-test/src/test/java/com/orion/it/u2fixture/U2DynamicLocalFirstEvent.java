package com.orion.it.u2fixture;

import com.orion.api.annotation.Published;
import com.orion.api.event.Delivery;
import com.orion.core.event.DomainEvent;
import com.orion.event.core.registry.RegisteredEvent;

/**
 * U2 runtime-gate fixture deliberately outside application scan packages.
 *
 * <p>It is structurally valid for a later U6 opening, but U2 must reject it before durable writer I/O.
 * Keeping it out of {@code com.orion.it.event} prevents an unrelated registry-upgrade test from treating the
 * deliberately unavailable LOCAL_FIRST route as its own startup-contract violation.</p>
 */
@Published(delivery = Delivery.LOCAL_FIRST, topic = "u2.e2e.local-first")
@RegisteredEvent(type = "u2.e2e.local-first", version = 1)
public final class U2DynamicLocalFirstEvent extends DomainEvent {
}

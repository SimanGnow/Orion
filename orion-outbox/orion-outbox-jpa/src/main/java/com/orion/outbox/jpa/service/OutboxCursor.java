package com.orion.outbox.jpa.service;


import java.time.Instant;

/**
 * JPA Outbox 游标
 * 用于基于 (timestamp, id) 的复合游标分页
 */
public record OutboxCursor(Instant timestamp, Long id) {
}

package com.finflow.common.events;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentCompletedEvent(
    String eventId,
    String paymentId,
    String userId,
    String userName,
    BigDecimal amount,
    String type,
    Instant occurredAt
) {}

package com.finflow.common.events;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentFailedEvent(
    String eventId,
    String paymentId,
    String userId,
    String userName,
    BigDecimal amount,
    String type,
    String reason,
    Instant occurredAt
) {}

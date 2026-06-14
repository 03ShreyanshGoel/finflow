package com.finflow.common.events;

import java.math.BigDecimal;
import java.time.Instant;

public record TransferCompletedEvent(
    String eventId,
    String transactionId,
    String senderUserId,
    String senderName,
    String receiverUserId,
    String receiverName,
    BigDecimal amount,
    Instant occurredAt
) {}

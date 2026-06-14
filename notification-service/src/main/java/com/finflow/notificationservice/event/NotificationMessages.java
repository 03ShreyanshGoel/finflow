package com.finflow.notificationservice.event;

import java.math.BigDecimal;

public final class NotificationMessages {

    private NotificationMessages() {}

    public static String formatAmount(BigDecimal amount) {
        return "INR " + amount.toPlainString();
    }

    public static String reversalMessage(BigDecimal amount, String paymentId) {
        return String.format("Your failed withdrawal of %s has been refunded to your wallet. Reference: %s",
                formatAmount(amount), paymentId);
    }
}

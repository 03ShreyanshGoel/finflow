package com.finflow.common.constants;

public final class KafkaTopics {
    private KafkaTopics() {}

    public static final String TRANSFER_COMPLETED = "finflow.transfer.completed";
    public static final String PAYMENT_COMPLETED  = "finflow.payment.completed";
    public static final String PAYMENT_FAILED     = "finflow.payment.failed";
    public static final String NOTIFICATION_DLQ   = "finflow.notification.dlq";
}

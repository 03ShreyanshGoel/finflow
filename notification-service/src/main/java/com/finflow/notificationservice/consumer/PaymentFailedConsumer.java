package com.finflow.notificationservice.consumer;

import com.finflow.common.constants.KafkaTopics;
import com.finflow.common.events.PaymentFailedEvent;
import com.finflow.notificationservice.entity.NotificationType;
import com.finflow.notificationservice.event.EventDeserializer;
import com.finflow.notificationservice.event.NotificationMessages;
import com.finflow.notificationservice.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@RequiredArgsConstructor
public class PaymentFailedConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentFailedConsumer.class);
    private static final String TOPUP = "TOPUP";

    private final EventDeserializer eventDeserializer;
    private final NotificationService notificationService;

    @KafkaListener(topics = KafkaTopics.PAYMENT_FAILED)
    public void onMessage(String payload) {
        PaymentFailedEvent event = eventDeserializer.deserialize(payload, PaymentFailedEvent.class);
        log.info("Processing PaymentFailedEvent eventId={} paymentId={}", event.eventId(), event.paymentId());

        String action = TOPUP.equals(event.type()) ? "top-up" : "withdrawal";
        String message = String.format("Your %s of %s failed: %s",
                action, NotificationMessages.formatAmount(event.amount()), event.reason());

        notificationService.process(event.eventId(), UUID.fromString(event.userId()),
                NotificationType.PAYMENT_FAILED, message);
    }
}

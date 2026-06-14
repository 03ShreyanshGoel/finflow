package com.finflow.notificationservice.consumer;

import com.finflow.common.constants.KafkaTopics;
import com.finflow.common.events.PaymentCompletedEvent;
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
public class PaymentCompletedConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentCompletedConsumer.class);
    private static final String TOPUP = "TOPUP";
    private static final String REVERSAL = "REVERSAL";

    private final EventDeserializer eventDeserializer;
    private final NotificationService notificationService;

    @KafkaListener(topics = KafkaTopics.PAYMENT_COMPLETED)
    public void onMessage(String payload) {
        PaymentCompletedEvent event = eventDeserializer.deserialize(payload, PaymentCompletedEvent.class);
        log.info("Processing PaymentCompletedEvent eventId={} paymentId={}", event.eventId(), event.paymentId());

        if (REVERSAL.equals(event.type())) {
            String message = NotificationMessages.reversalMessage(event.amount(), event.paymentId());
            notificationService.process(event.eventId(), UUID.fromString(event.userId()),
                    NotificationType.PAYMENT_REVERSAL, message);
            return;
        }

        String action = TOPUP.equals(event.type()) ? "credited to" : "debited from";
        String message = String.format("%s has been %s your wallet. Reference: %s",
                NotificationMessages.formatAmount(event.amount()), action, event.paymentId());

        notificationService.process(event.eventId(), UUID.fromString(event.userId()),
                NotificationType.PAYMENT_COMPLETED, message);
    }
}

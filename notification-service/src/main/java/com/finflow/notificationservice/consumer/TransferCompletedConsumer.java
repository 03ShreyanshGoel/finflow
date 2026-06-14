package com.finflow.notificationservice.consumer;

import com.finflow.common.constants.KafkaTopics;
import com.finflow.common.events.TransferCompletedEvent;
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
public class TransferCompletedConsumer {

    private static final Logger log = LoggerFactory.getLogger(TransferCompletedConsumer.class);

    private final EventDeserializer eventDeserializer;
    private final NotificationService notificationService;

    @KafkaListener(topics = KafkaTopics.TRANSFER_COMPLETED)
    public void onMessage(String payload) {
        TransferCompletedEvent event = eventDeserializer.deserialize(payload, TransferCompletedEvent.class);
        log.info("Processing TransferCompletedEvent eventId={} transactionId={}", event.eventId(), event.transactionId());

        String senderMessage = String.format("You sent %s to %s. Transaction ID: %s",
                NotificationMessages.formatAmount(event.amount()), event.receiverName(), event.transactionId());
        notificationService.process(event.eventId() + ":sender", UUID.fromString(event.senderUserId()),
                NotificationType.TRANSFER_COMPLETED, senderMessage);

        String receiverMessage = String.format("You received %s from %s. Transaction ID: %s",
                NotificationMessages.formatAmount(event.amount()), event.senderName(), event.transactionId());
        notificationService.process(event.eventId() + ":receiver", UUID.fromString(event.receiverUserId()),
                NotificationType.TRANSFER_COMPLETED, receiverMessage);
    }
}

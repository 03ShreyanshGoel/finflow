package com.finflow.walletservice.service;

import com.finflow.walletservice.entity.OutboxEvent;
import com.finflow.walletservice.repository.OutboxEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Writes outbox rows within the caller's transaction. A separate scheduled
 * {@link OutboxPublisher} job publishes them to Kafka afterwards, so a Kafka
 * outage can never roll back a wallet operation.
 */
@Component
@RequiredArgsConstructor
public class OutboxEventWriter {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    public void write(String topic, Object payload) {
        OutboxEvent event = OutboxEvent.builder()
                .topic(topic)
                .payload(writeJson(payload))
                .published(false)
                .build();
        outboxEventRepository.save(event);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox payload", ex);
        }
    }
}

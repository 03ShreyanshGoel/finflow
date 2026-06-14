package com.finflow.notificationservice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Simulates dispatching a push/email/SMS notification. Real notification
 * channels are out of scope, so this just logs what would have been sent.
 */
@Component
public class MockNotificationSender {

    private static final Logger log = LoggerFactory.getLogger(MockNotificationSender.class);

    public void send(UUID userId, String message) {
        log.info("Sending notification to userId={}: {}", userId, message);
    }
}

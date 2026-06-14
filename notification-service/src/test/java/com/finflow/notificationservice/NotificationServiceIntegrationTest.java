package com.finflow.notificationservice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.common.constants.KafkaTopics;
import com.finflow.common.events.PaymentCompletedEvent;
import com.finflow.common.events.PaymentFailedEvent;
import com.finflow.common.events.TransferCompletedEvent;
import com.finflow.notificationservice.entity.Notification;
import com.finflow.notificationservice.entity.NotificationType;
import com.finflow.notificationservice.repository.NotificationRepository;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.KafkaContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

@SpringBootTest
@Testcontainers
class NotificationServiceIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16-alpine"))
            .withDatabaseName("finflow_notification")
            .withUsername("finflow")
            .withPassword("finflow123");

    @Container
    static KafkaContainer kafka = new KafkaContainer(DockerImageName.parse("confluentinc/cp-kafka:7.5.0"));

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeEach
    void cleanUp() {
        notificationRepository.deleteAll();
    }

    @Test
    void transferCompletedEvent_createsNotificationsForSenderAndReceiver() throws Exception {
        String eventId = UUID.randomUUID().toString();
        TransferCompletedEvent event = new TransferCompletedEvent(
                eventId,
                UUID.randomUUID().toString(),
                UUID.randomUUID().toString(), "Alice",
                UUID.randomUUID().toString(), "Bob",
                new BigDecimal("100.00"), Instant.now());

        kafkaTemplate.send(KafkaTopics.TRANSFER_COMPLETED, objectMapper.writeValueAsString(event));

        Notification senderNotification = awaitNotification(eventId + ":sender");
        assertEquals(NotificationType.TRANSFER_COMPLETED, senderNotification.getType());
        assertTrue(senderNotification.getMessage().contains("sent"));
        assertTrue(senderNotification.getMessage().contains("Bob"));

        Notification receiverNotification = awaitNotification(eventId + ":receiver");
        assertEquals(NotificationType.TRANSFER_COMPLETED, receiverNotification.getType());
        assertTrue(receiverNotification.getMessage().contains("received"));
        assertTrue(receiverNotification.getMessage().contains("Alice"));
    }

    @Test
    void paymentCompletedEvent_createsNotificationForUser() throws Exception {
        String eventId = UUID.randomUUID().toString();
        String userId = UUID.randomUUID().toString();
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                eventId, UUID.randomUUID().toString(), userId, "Alice",
                new BigDecimal("50.00"), "TOPUP", Instant.now());

        kafkaTemplate.send(KafkaTopics.PAYMENT_COMPLETED, objectMapper.writeValueAsString(event));

        Notification notification = awaitNotification(eventId);
        assertEquals(NotificationType.PAYMENT_COMPLETED, notification.getType());
        assertEquals(UUID.fromString(userId), notification.getUserId());
        assertTrue(notification.getMessage().contains("credited to"));
    }

    @Test
    void paymentReversalEvent_createsNotificationWithRefundMessage() throws Exception {
        String eventId = UUID.randomUUID().toString();
        String userId = UUID.randomUUID().toString();
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                eventId, UUID.randomUUID().toString(), userId, "Alice",
                new BigDecimal("99999.99"), "REVERSAL", Instant.now());

        kafkaTemplate.send(KafkaTopics.PAYMENT_COMPLETED, objectMapper.writeValueAsString(event));

        Notification notification = awaitNotification(eventId);
        assertEquals(NotificationType.PAYMENT_REVERSAL, notification.getType());
        assertTrue(notification.getMessage().contains("refunded"));
        assertTrue(!notification.getMessage().contains("credited to your wallet"));
    }

    @Test
    void paymentFailedEvent_createsNotificationWithReason() throws Exception {
        String eventId = UUID.randomUUID().toString();
        String userId = UUID.randomUUID().toString();
        PaymentFailedEvent event = new PaymentFailedEvent(
                eventId, UUID.randomUUID().toString(), userId, "Alice",
                new BigDecimal("99999.99"), "WITHDRAWAL", "Bank rejected the withdrawal request", Instant.now());

        kafkaTemplate.send(KafkaTopics.PAYMENT_FAILED, objectMapper.writeValueAsString(event));

        Notification notification = awaitNotification(eventId);
        assertEquals(NotificationType.PAYMENT_FAILED, notification.getType());
        assertTrue(notification.getMessage().contains("withdrawal"));
        assertTrue(notification.getMessage().contains("Bank rejected the withdrawal request"));
    }

    @Test
    void duplicateEvent_isNotProcessedTwice() throws Exception {
        String eventId = UUID.randomUUID().toString();
        String userId = UUID.randomUUID().toString();
        PaymentCompletedEvent event = new PaymentCompletedEvent(
                eventId, UUID.randomUUID().toString(), userId, "Alice",
                new BigDecimal("25.00"), "TOPUP", Instant.now());

        String payload = objectMapper.writeValueAsString(event);
        kafkaTemplate.send(KafkaTopics.PAYMENT_COMPLETED, payload);
        awaitNotification(eventId);

        kafkaTemplate.send(KafkaTopics.PAYMENT_COMPLETED, payload);
        Thread.sleep(3000);

        List<Notification> matches = notificationRepository.findAll().stream()
                .filter(n -> n.getEventId().equals(eventId))
                .toList();
        assertEquals(1, matches.size());
    }

    @Test
    void malformedPayload_isRoutedToDeadLetterQueue() {
        kafkaTemplate.send(KafkaTopics.PAYMENT_FAILED, "not-valid-json");

        Map<String, Object> consumerProps = new HashMap<>();
        consumerProps.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        consumerProps.put(ConsumerConfig.GROUP_ID_CONFIG, "dlq-test-" + UUID.randomUUID());
        consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        consumerProps.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        consumerProps.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);

        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(consumerProps)) {
            consumer.subscribe(List.of(KafkaTopics.NOTIFICATION_DLQ));
            long deadline = System.currentTimeMillis() + 20000;
            while (System.currentTimeMillis() < deadline) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                for (ConsumerRecord<String, String> record : records) {
                    assertEquals("not-valid-json", record.value());
                    return;
                }
            }
        }
        fail("Expected a record on the dead letter topic " + KafkaTopics.NOTIFICATION_DLQ);
    }

    private Notification awaitNotification(String eventId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < deadline) {
            Optional<Notification> found = notificationRepository.findAll().stream()
                    .filter(n -> n.getEventId().equals(eventId))
                    .findFirst();
            if (found.isPresent()) {
                return found.get();
            }
            Thread.sleep(300);
        }
        fail("Notification with eventId=" + eventId + " was not created in time");
        return null;
    }
}

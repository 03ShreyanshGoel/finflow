package com.finflow.paymentservice.outbox;

import com.finflow.paymentservice.entity.OutboxEvent;
import com.finflow.paymentservice.repository.IdempotencyKeyRepository;
import com.finflow.paymentservice.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
@RequiredArgsConstructor
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxEventRepository outboxRepo;
    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void publish() {
        List<OutboxEvent> events = outboxRepo.findTop100ByPublishedFalseOrderByCreatedAtAsc();
        for (OutboxEvent e : events) {
            try {
                kafkaTemplate.send(e.getTopic(), e.getId().toString(), e.getPayload())
                        .get(5, TimeUnit.SECONDS);
                e.setPublished(true);
                e.setPublishedAt(Instant.now());
                outboxRepo.save(e);
            } catch (Exception ex) {
                log.error("Outbox publish failed id={} topic={}: {}", e.getId(), e.getTopic(), ex.getMessage());
            }
        }
    }

    @Scheduled(cron = "0 0 * * * *")
    @Transactional
    public void cleanExpiredIdempotencyKeys() {
        idempotencyKeyRepository.deleteByExpiresAtBefore(Instant.now());
        log.info("Cleaned expired idempotency keys");
    }
}

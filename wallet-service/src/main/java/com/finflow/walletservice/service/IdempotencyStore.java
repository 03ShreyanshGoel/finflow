package com.finflow.walletservice.service;

import com.finflow.walletservice.entity.IdempotencyKey;
import com.finflow.walletservice.repository.IdempotencyKeyRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * Shared helper for the request-level idempotency table used by both the
 * public transfer endpoint (Idempotency-Key header) and the internal
 * credit/debit endpoints (referenceId).
 */
@Component
@RequiredArgsConstructor
public class IdempotencyStore {

    private static final long TTL_HOURS = 24;

    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final ObjectMapper objectMapper;

    public <T> Optional<T> findCached(String key, Class<T> responseType) {
        return idempotencyKeyRepository.findById(key)
                .filter(stored -> stored.getExpiresAt().isAfter(Instant.now()))
                .map(stored -> readJson(stored.getResponseBody(), responseType));
    }

    /**
     * Returns true (and deletes the row) if a key exists but has already expired,
     * so the caller can proceed as if no cached response existed.
     */
    public boolean evictIfExpired(String key) {
        Optional<IdempotencyKey> existing = idempotencyKeyRepository.findById(key);
        if (existing.isPresent() && !existing.get().getExpiresAt().isAfter(Instant.now())) {
            idempotencyKeyRepository.delete(existing.get());
            return true;
        }
        return false;
    }

    public void save(String key, Object response) {
        idempotencyKeyRepository.findById(key).ifPresent(idempotencyKeyRepository::delete);
        IdempotencyKey record = IdempotencyKey.builder()
                .idempotencyKey(key)
                .responseBody(writeJson(response))
                .expiresAt(Instant.now().plus(TTL_HOURS, ChronoUnit.HOURS))
                .build();
        idempotencyKeyRepository.save(record);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize idempotent response", ex);
        }
    }

    private <T> T readJson(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize cached response", ex);
        }
    }
}

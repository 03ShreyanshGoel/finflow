package com.finflow.notificationservice.service;

import com.finflow.notificationservice.entity.Notification;
import com.finflow.notificationservice.entity.NotificationType;
import com.finflow.notificationservice.dto.NotificationResponse;
import com.finflow.notificationservice.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notificationRepository;
    private final MockNotificationSender notificationSender;

    @Transactional
    public void process(String eventId, UUID userId, NotificationType type, String message) {
        if (notificationRepository.existsByEventId(eventId)) {
            log.info("Duplicate event eventId={} - notification already recorded, skipping", eventId);
            return;
        }

        notificationSender.send(userId, message);

        Notification notification = Notification.builder()
                .eventId(eventId)
                .userId(userId)
                .type(type)
                .message(message)
                .build();
        notificationRepository.save(notification);
    }

    @Transactional(readOnly = true)
    public Page<NotificationResponse> getNotifications(UUID userId, int page, int size) {
        Pageable pageable = PageRequest.of(page, size);
        return notificationRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable)
                .map(this::toResponse);
    }

    private NotificationResponse toResponse(Notification notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getType().name(),
                notification.getMessage(),
                notification.getCreatedAt()
        );
    }
}

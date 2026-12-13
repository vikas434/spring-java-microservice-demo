package com.demo.ecommerce.notification;

import com.demo.ecommerce.common.dto.NotificationDto;
import com.demo.ecommerce.common.dto.NotificationRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class InMemoryNotificationRepository {

    private static final Logger log = LoggerFactory.getLogger(InMemoryNotificationRepository.class);

    private final Map<String, NotificationDto> notificationsById = new ConcurrentHashMap<>();

    public NotificationDto recordAndDispatch(NotificationRequest request) {
        String id = "NTF-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        NotificationDto notification = new NotificationDto(
                id,
                request.customerId(),
                request.recipientEmail(),
                request.orderId(),
                request.type(),
                request.subject(),
                request.message(),
                Instant.now());
        notificationsById.put(id, notification);
        log.info("[NOTIFICATION-DISPATCH] id={} type={} to={} order={} subject='{}'",
                id, notification.type(), notification.recipientEmail(), notification.orderId(), notification.subject());
        return notification;
    }

    public List<NotificationDto> findFiltered(String customerId, String orderId) {
        return notificationsById.values().stream()
                .filter(n -> customerId == null || customerId.isBlank() || customerId.equals(n.customerId()))
                .filter(n -> orderId == null || orderId.isBlank() || orderId.equals(n.orderId()))
                .sorted(Comparator.comparing(NotificationDto::sentAt).reversed())
                .toList();
    }
}

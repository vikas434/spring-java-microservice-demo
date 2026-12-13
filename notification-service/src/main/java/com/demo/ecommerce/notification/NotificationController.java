package com.demo.ecommerce.notification;

import com.demo.ecommerce.common.api.ApiResponse;
import com.demo.ecommerce.common.dto.NotificationDto;
import com.demo.ecommerce.common.dto.NotificationRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final InMemoryNotificationRepository repository;

    public NotificationController(InMemoryNotificationRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public ApiResponse<List<NotificationDto>> listNotifications(
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) String orderId) {
        return ApiResponse.ok(repository.findFiltered(customerId, orderId));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<NotificationDto>> sendNotification(
            @Valid @RequestBody NotificationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Notification dispatched", repository.recordAndDispatch(request)));
    }
}

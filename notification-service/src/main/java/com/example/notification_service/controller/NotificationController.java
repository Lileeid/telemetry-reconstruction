package com.example.notification_service.controller;

import com.example.notification_service.dto.NotificationResponse;
import com.example.notification_service.exception.NotificationNotFoundException;
import com.example.notification_service.mapper.NotificationMapper;
import com.example.notification_service.model.Notification;
import com.example.notification_service.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationRepository notificationRepository;
    private final NotificationMapper notificationMapper;

    @GetMapping("/by-order/{orderId}")
    public ResponseEntity<NotificationResponse> getNotificationByOrderId(@PathVariable UUID orderId) {
        Notification notification = notificationRepository.findByOrderId(orderId)
                .orElseThrow(() -> new NotificationNotFoundException("Notification not found"));
        return ResponseEntity.ok(notificationMapper.toResponse(notification));
    }
}

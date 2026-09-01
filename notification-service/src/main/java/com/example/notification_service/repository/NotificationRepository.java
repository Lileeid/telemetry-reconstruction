package com.example.notification_service.repository;

import com.example.notification_service.model.Notification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    Optional<Notification> findByOrderId(UUID orderId);

    List<Notification> findAllByOrderId(UUID orderId);

    boolean existsByOrderId(UUID orderId);

    boolean existsByReservationId(UUID reservationId);

    long countByOrderId(UUID orderId);
}

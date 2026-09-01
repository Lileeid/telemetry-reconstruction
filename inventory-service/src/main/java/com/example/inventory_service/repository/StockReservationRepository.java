package com.example.inventory_service.repository;

import com.example.inventory_service.model.StockReservation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface StockReservationRepository extends JpaRepository<StockReservation, UUID> {

    Optional<StockReservation> findByOrderId(UUID orderId);

    List<StockReservation> findAllByOrderId(UUID orderId);

    boolean existsByOrderId(UUID orderId);

    long countByOrderId(UUID orderId);
}

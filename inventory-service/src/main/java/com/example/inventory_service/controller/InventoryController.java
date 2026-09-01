package com.example.inventory_service.controller;

import com.example.inventory_service.dto.InventoryItemResponse;
import com.example.inventory_service.dto.StockReservationResponse;
import com.example.inventory_service.exception.InventoryItemNotFoundException;
import com.example.inventory_service.exception.StockReservationNotFoundException;
import com.example.inventory_service.mapper.InventoryMapper;
import com.example.inventory_service.model.InventoryItem;
import com.example.inventory_service.model.StockReservation;
import com.example.inventory_service.repository.InventoryItemRepository;
import com.example.inventory_service.repository.StockReservationRepository;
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
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryItemRepository inventoryItemRepository;
    private final StockReservationRepository stockReservationRepository;
    private final InventoryMapper inventoryMapper;

    @GetMapping("/{productId}")
    public ResponseEntity<InventoryItemResponse> getInventoryItem(@PathVariable String productId) {
        InventoryItem item = inventoryItemRepository.findById(productId)
                .orElseThrow(() -> new InventoryItemNotFoundException("Inventory item not found"));
        return ResponseEntity.ok(inventoryMapper.toItemResponse(item));
    }

    @GetMapping("/reservations/by-order/{orderId}")
    public ResponseEntity<StockReservationResponse> getReservationByOrderId(@PathVariable UUID orderId) {
        StockReservation reservation = stockReservationRepository.findByOrderId(orderId)
                .orElseThrow(() -> new StockReservationNotFoundException("Stock reservation not found"));
        return ResponseEntity.ok(inventoryMapper.toReservationResponse(reservation));
    }
}

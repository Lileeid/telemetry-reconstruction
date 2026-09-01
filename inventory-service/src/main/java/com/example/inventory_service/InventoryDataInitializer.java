package com.example.inventory_service;

import com.example.inventory_service.model.InventoryItem;
import com.example.inventory_service.repository.InventoryItemRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Slf4j
@Component
@RequiredArgsConstructor
public class InventoryDataInitializer implements CommandLineRunner {

    private final InventoryItemRepository inventoryItemRepository;

    @Override
    public void run(String... args) {
        for (int i = 1; i <= 8; i++) {
            seedProduct(String.format("prod-%03d", i), 1000);
        }
    }

    private void seedProduct(String productId, int availableQuantity) {
        if (inventoryItemRepository.findById(productId).isEmpty()) {
            InventoryItem item = InventoryItem.builder()
                    .productId(productId)
                    .availableQuantity(availableQuantity)
                    .reservedQuantity(0)
                    .updatedAt(Instant.now())
                    .build();
            inventoryItemRepository.save(item);
            log.info("Initialized inventory: productId={}, availableQuantity={}", productId, availableQuantity);
        }
    }
}

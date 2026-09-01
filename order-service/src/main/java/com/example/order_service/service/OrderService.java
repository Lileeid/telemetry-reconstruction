package com.example.order_service.service;

import com.example.order_service.dto.CreateOrderResponse;
import com.example.order_service.dto.OrderDetailsResponse;
import com.example.order_service.dto.OrderRequest;

import java.util.UUID;

public interface OrderService {

    CreateOrderResponse createOrder(OrderRequest request);

    OrderDetailsResponse getOrderById(UUID id);
}

package com.nexacart.order.repository;

import com.nexacart.order.entity.OrderItem;
import com.nexacart.order.entity.OrderStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface OrderItemRepository extends JpaRepository<OrderItem, UUID> {

    boolean existsByProductIdAndOrderUserIdAndOrderStatus(UUID productId, UUID userId, OrderStatus status);
}

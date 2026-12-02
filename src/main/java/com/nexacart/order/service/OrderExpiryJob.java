package com.nexacart.order.service;

import com.nexacart.common.exception.ApiException;
import com.nexacart.config.NexaCartProperties;
import com.nexacart.order.entity.OrderStatus;
import com.nexacart.order.repository.OrderRepository;
import com.nexacart.order.repository.OrderRepository.ExpiryCandidate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Slf4j
@Component
final class OrderExpiryJob {

    private static final int BATCH_SIZE = 100;

    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final int expirySeconds;
    private ExpiryCandidate cursor;

    OrderExpiryJob(OrderRepository orderRepository, OrderService orderService, NexaCartProperties properties) {
        this.orderRepository = orderRepository;
        this.orderService = orderService;
        this.expirySeconds = properties.getOrders().getUnpaidExpirySeconds();
        if (expirySeconds < 0) {
            throw new IllegalArgumentException("nexacart.orders.unpaid-expiry-seconds must be zero or positive");
        }
    }

    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
    void expireDueOrders() {
        expireBatch(Instant.now(), BATCH_SIZE);
    }

    void expireBatch(Instant now, int batchSize) {
        if (expirySeconds == 0) {
            return;
        }
        Instant cutoff = now.minusSeconds(expirySeconds);
        var page = PageRequest.ofSize(batchSize);
        var due = cursor == null
                ? orderRepository.findExpiryCandidates(OrderStatus.PENDING, cutoff, page)
                : orderRepository.findExpiryCandidatesAfter(
                        OrderStatus.PENDING, cutoff, cursor.getCreatedAt(), cursor.getId(), page);
        for (ExpiryCandidate candidate : due) {
            try {
                orderService.expirePendingOrder(candidate.getId(), cutoff);
            } catch (RuntimeException ex) {
                String failure = ex instanceof ApiException apiException ? apiException.getCode()
                        : ex.getClass().getSimpleName();
                log.warn("Unpaid order expiry failed for order {} ({})", candidate.getId(), failure);
            }
        }
        // Sweep past failed candidates, then revisit them on the next pass.
        cursor = due.size() < batchSize ? null : due.getLast();
    }
}

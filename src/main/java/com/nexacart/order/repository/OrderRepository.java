package com.nexacart.order.repository;

import com.nexacart.order.entity.Order;
import com.nexacart.order.entity.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID>, JpaSpecificationExecutor<Order> {

    @Query("select o from Order o left join fetch o.items where o.id = :id")
    Optional<Order> findByIdWithItems(@Param("id") UUID id);

    @Query("select o from Order o left join fetch o.items where o.id = :id and o.user.id = :userId")
    Optional<Order> findByIdAndUserIdWithItems(@Param("id") UUID id, @Param("userId") UUID userId);

    @EntityGraph(attributePaths = {"items"})
    Optional<Order> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") UUID id);

    @Query("""
            select o.id as id, o.createdAt as createdAt from Order o
            where o.status = :status and o.createdAt <= :cutoff
            order by o.createdAt, o.id
            """)
    List<ExpiryCandidate> findExpiryCandidates(OrderStatus status, Instant cutoff, Pageable pageable);

    @Query("""
            select o.id as id, o.createdAt as createdAt from Order o
            where o.status = :status and o.createdAt <= :cutoff
              and (o.createdAt > :afterCreatedAt or (o.createdAt = :afterCreatedAt and o.id > :afterId))
            order by o.createdAt, o.id
            """)
    List<ExpiryCandidate> findExpiryCandidatesAfter(
            OrderStatus status, Instant cutoff, Instant afterCreatedAt, UUID afterId, Pageable pageable);

    interface ExpiryCandidate {
        UUID getId();

        Instant getCreatedAt();
    }

    @Override
    @EntityGraph(attributePaths = {"user"})
    Page<Order> findAll(org.springframework.data.jpa.domain.Specification<Order> spec, Pageable pageable);
}

package com.example.notification_service.outbox;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    List<OutboxEvent> findTop50ByPublishedAtIsNullOrderByCreatedAtAsc();

    @Modifying
    @Query("update OutboxEvent o set o.publishedAt = :publishedAt where o.id = :id and o.publishedAt is null")
    int claim(@Param("id") UUID id, @Param("publishedAt") Instant publishedAt);

    @Modifying
    @Query("update OutboxEvent o set o.publishedAt = null where o.id = :id")
    void unclaim(@Param("id") UUID id);
}

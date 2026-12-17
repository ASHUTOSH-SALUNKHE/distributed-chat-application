package com.ashutosh.core_service.repository.jpa;

import com.ashutosh.core_service.entity.ProcessedMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ProcessedMessageRepository extends JpaRepository<ProcessedMessage, UUID> {

    Optional<ProcessedMessage> findBySenderIdAndIdempotencyKey(String senderId, String idempotencyKey);

    /**
     * Atomic claim of an idempotency key scoped by uk_processed_sender_idempotency (sender_id, idempotency_key).
     * Returns 1 if this request won the race, 0 if another request already claimed it.
     * Uses ON CONFLICT DO NOTHING (supported by both PostgreSQL and H2 PostgreSQL mode)
     * to avoid throwing an exception that would abort the JPA transaction.
     */
    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO processed_messages
              (id, idempotency_key, message_id, conversation_id, sender_id, sender_email,
               recipient_id, recipient_email, content, status, sent_at, created_at)
            VALUES
              (:#{#reservation.id}, :#{#reservation.idempotencyKey}, :#{#reservation.messageId},
               :#{#reservation.conversationId}, :#{#reservation.senderId}, :#{#reservation.senderEmail},
               :#{#reservation.recipientId}, :#{#reservation.recipientEmail}, :#{#reservation.content},
               :#{#reservation.status}, :#{#reservation.sentAt}, :#{#reservation.createdAt})
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("reservation") ProcessedMessage reservation);

    @Modifying
    @Transactional
    @Query("DELETE FROM ProcessedMessage p WHERE p.createdAt < :cutoff")
    int deleteByCreatedAtBefore(@Param("cutoff") Instant cutoff);
}

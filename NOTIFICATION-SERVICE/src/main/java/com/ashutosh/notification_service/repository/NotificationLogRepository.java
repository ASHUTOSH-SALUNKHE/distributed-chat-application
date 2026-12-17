package com.ashutosh.notification_service.repository;

import com.ashutosh.notification_service.entity.NotificationLogEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

/**
 * JPA repository for notification delivery audit logs and message deduplication.
 */
public interface NotificationLogRepository extends JpaRepository<NotificationLogEntity, UUID> {

    Optional<NotificationLogEntity> findByMessageId(UUID messageId);

    @Query("""
            SELECT n FROM NotificationLogEntity n
            WHERE (:userId IS NOT NULL AND :userId <> '' AND n.recipientId = :userId)
               OR (:email IS NOT NULL AND :email <> '' AND LOWER(n.recipientEmail) = LOWER(:email))
            """)
    Page<NotificationLogEntity> findForRecipient(
            @Param("userId") String userId,
            @Param("email") String email,
            Pageable pageable
    );
}

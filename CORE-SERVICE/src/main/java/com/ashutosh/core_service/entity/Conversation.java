package com.ashutosh.core_service.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
@Table(
        name = "conversations",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_conversation_participants",
                        columnNames = {"participant1_id", "participant2_id"}
                )
        },
        indexes = {
                @Index(name = "idx_conv_p1", columnList = "participant1_id"),
                @Index(name = "idx_conv_p2", columnList = "participant2_id"),
                @Index(name = "idx_conv_updated", columnList = "updated_at")
        }
)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Conversation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "participant1_id", nullable = false)
    private String participant1Id;

    @Column(name = "participant1_email", nullable = false)
    private String participant1Email;

    @Column(name = "participant2_id", nullable = false)
    private String participant2Id;

    @Column(name = "participant2_email", nullable = false)
    private String participant2Email;

    @Column(name = "last_message_content", length = 1000)
    private String lastMessageContent;

    @Column(name = "last_message_timestamp")
    private Instant lastMessageTimestamp;

    @Column(name = "participant1_unread_count", nullable = false)
    @Builder.Default
    private long participant1UnreadCount = 0L;

    @Column(name = "participant2_unread_count", nullable = false)
    @Builder.Default
    private long participant2UnreadCount = 0L;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = now;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }

    public boolean hasParticipant(String userId) {
        return userId != null && (userId.equals(participant1Id) || userId.equals(participant2Id));
    }

    public String getOtherParticipantId(String currentUserId) {
        if (participant1Id != null && participant1Id.equals(currentUserId)) {
            return participant2Id;
        }
        if (participant2Id != null && participant2Id.equals(currentUserId)) {
            return participant1Id;
        }
        throw new SecurityException("Access Denied: User is not a participant in this conversation");
    }

    public String getOtherParticipantEmail(String currentUserId) {
        if (participant1Id != null && participant1Id.equals(currentUserId)) {
            return participant2Email;
        }
        if (participant2Id != null && participant2Id.equals(currentUserId)) {
            return participant1Email;
        }
        throw new SecurityException("Access Denied: User is not a participant in this conversation");
    }

    public long getUnreadCountFor(String userId) {
        if (participant1Id != null && participant1Id.equals(userId)) {
            return participant1UnreadCount;
        }
        if (participant2Id != null && participant2Id.equals(userId)) {
            return participant2UnreadCount;
        }
        throw new SecurityException("Access Denied: User is not a participant in this conversation");
    }

    public void incrementUnreadFor(String userId) {
        if (participant1Id != null && participant1Id.equals(userId)) {
            participant1UnreadCount++;
            return;
        }
        if (participant2Id != null && participant2Id.equals(userId)) {
            participant2UnreadCount++;
            return;
        }
        throw new SecurityException("Access Denied: User is not a participant in this conversation");
    }

    public void decrementUnreadFor(String userId) {
        if (participant1Id != null && participant1Id.equals(userId)) {
            participant1UnreadCount = Math.max(0L, participant1UnreadCount - 1L);
            return;
        }
        if (participant2Id != null && participant2Id.equals(userId)) {
            participant2UnreadCount = Math.max(0L, participant2UnreadCount - 1L);
            return;
        }
        throw new SecurityException("Access Denied: User is not a participant in this conversation");
    }
}

package com.ashutosh.core_service.entity.cassandra;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.cassandra.core.mapping.Column;
import org.springframework.data.cassandra.core.mapping.PrimaryKey;
import org.springframework.data.cassandra.core.mapping.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * High-throughput wide-column table for storing chat message history in Apache Cassandra.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("messages_by_conversation")
public class ChatMessageCassandra {

    @PrimaryKey
    private MessageKey key;

    @Column("sender_id")
    private String senderId;

    @Column("sender_email")
    private String senderEmail;

    @Column("recipient_id")
    private String recipientId;

    @Column("recipient_email")
    private String recipientEmail;

    @Column("content")
    private String content;

    @Column("status")
    private String status; // SENT, DELIVERED, READ

    @Column("read_at")
    private Instant readAt;

    public UUID getConversationId() {
        return key != null ? key.getConversationId() : null;
    }

    public UUID getMessageId() {
        return key != null ? key.getMessageId() : null;
    }

    public Instant getSentAt() {
        return key != null ? key.getSentAt() : null;
    }
}

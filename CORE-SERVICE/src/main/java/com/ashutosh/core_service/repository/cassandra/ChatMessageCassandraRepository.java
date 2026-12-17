package com.ashutosh.core_service.repository.cassandra;

import com.ashutosh.core_service.entity.cassandra.ChatMessageCassandra;
import com.ashutosh.core_service.entity.cassandra.MessageKey;
import org.springframework.data.cassandra.repository.CassandraRepository;
import org.springframework.data.cassandra.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public interface ChatMessageCassandraRepository extends CassandraRepository<ChatMessageCassandra, MessageKey> {

    /**
     * Efficient sequential partition scan on conversation_id.
     */
    List<ChatMessageCassandra> findByKeyConversationId(UUID conversationId);

    @Query("SELECT * FROM messages_by_conversation WHERE conversation_id = ?0 ORDER BY sent_at DESC LIMIT ?1")
    List<ChatMessageCassandra> findLatestMessages(UUID conversationId, int limit);

    @Query("SELECT * FROM messages_by_conversation WHERE conversation_id = ?0 AND sent_at < ?1 ORDER BY sent_at DESC LIMIT ?2")
    List<ChatMessageCassandra> findMessagesBefore(UUID conversationId, Instant before, int limit);
}

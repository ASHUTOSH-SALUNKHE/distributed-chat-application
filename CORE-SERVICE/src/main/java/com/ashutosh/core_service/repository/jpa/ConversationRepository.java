package com.ashutosh.core_service.repository.jpa;

import com.ashutosh.core_service.entity.Conversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ConversationRepository extends JpaRepository<Conversation, UUID> {

    @Query("""
        SELECT c FROM Conversation c
        WHERE (c.participant1Id = :userA AND c.participant2Id = :userB)
           OR (c.participant1Id = :userB AND c.participant2Id = :userA)
    """)
    Optional<Conversation> findBetweenUsers(@Param("userA") String userA, @Param("userB") String userB);

    @Query("""
        SELECT c FROM Conversation c
        WHERE c.participant1Id = :userId OR c.participant2Id = :userId
        ORDER BY c.updatedAt DESC
    """)
    List<Conversation> findAllByParticipant(@Param("userId") String userId);
}

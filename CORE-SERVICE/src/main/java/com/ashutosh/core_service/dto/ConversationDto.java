package com.ashutosh.core_service.dto;

import com.ashutosh.core_service.entity.Conversation;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConversationDto {
    private UUID id;
    private String otherParticipantId;
    private String otherParticipantEmail;
    private String lastMessageContent;
    private Instant lastMessageTimestamp;
    private long unreadCount;
    private Instant createdAt;
    private Instant updatedAt;

    public static ConversationDto fromEntity(Conversation entity, String currentUserId, long unreadCount) {
        return ConversationDto.builder()
                .id(entity.getId())
                .otherParticipantId(entity.getOtherParticipantId(currentUserId))
                .otherParticipantEmail(entity.getOtherParticipantEmail(currentUserId))
                .lastMessageContent(entity.getLastMessageContent())
                .lastMessageTimestamp(entity.getLastMessageTimestamp())
                .unreadCount(unreadCount)
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }
}

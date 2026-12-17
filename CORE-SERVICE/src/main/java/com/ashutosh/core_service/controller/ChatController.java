package com.ashutosh.core_service.controller;

import com.ashutosh.core_service.dto.*;
import com.ashutosh.core_service.entity.Conversation;
import com.ashutosh.core_service.exception.ResourceNotFoundException;
import com.ashutosh.core_service.security.UserContext;
import com.ashutosh.core_service.security.UserPrincipal;
import com.ashutosh.core_service.service.ChatService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.handler.annotation.support.MethodArgumentNotValidException;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Validated
@RestController
@RequestMapping("/api/core/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    /**
     * Retrieve all conversations for the authenticated user.
     */
    @GetMapping("/conversations")
    public ResponseEntity<ApiResponse<List<ConversationDto>>> getConversations() {
        UserPrincipal currentUser = getCurrentUser();
        List<ConversationDto> conversations = chatService.getUserConversations(currentUser);
        return ResponseEntity.ok(ApiResponse.success("Conversations retrieved successfully", conversations));
    }

    /**
     * Start or retrieve a 1-on-1 conversation with a specific user.
     */
    @PostMapping("/conversations")
    public ResponseEntity<ApiResponse<ConversationDto>> startConversation(
            @Valid @RequestBody StartConversationRequest request) {
        UserPrincipal currentUser = getCurrentUser();
        Conversation conv = chatService.getOrCreateConversation(
                currentUser.getUserId(),
                currentUser.getEmail(),
                request.getRecipientId(),
                request.getRecipientEmail()
        );

        ConversationDto dto = ConversationDto.fromEntity(
                conv,
                currentUser.getUserId(),
                conv.getUnreadCountFor(currentUser.getUserId())
        );
        return ResponseEntity.ok(ApiResponse.success("Conversation retrieved/created successfully", dto));
    }

    /**
     * Retrieve paginated messages in a specific conversation (returned in chronological ASC order).
     */
    @GetMapping("/conversations/{conversationId}/messages")
    public ResponseEntity<ApiResponse<List<ChatMessageDto>>> getMessages(
            @PathVariable UUID conversationId,
            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit,
            @RequestParam(required = false) Instant before) {
        UserPrincipal currentUser = getCurrentUser();
        List<ChatMessageDto> messages = chatService.getConversationMessages(conversationId, currentUser, limit, before);
        return ResponseEntity.ok(ApiResponse.success("Messages retrieved successfully", messages));
    }

    /**
     * Mark a message as read.
     */
    @PatchMapping("/conversations/{conversationId}/messages/{messageId}/read")
    public ResponseEntity<ApiResponse<ChatMessageDto>> markAsRead(
            @PathVariable UUID conversationId,
            @PathVariable UUID messageId,
            @RequestParam Instant sentAt) {
        UserPrincipal currentUser = getCurrentUser();
        ChatMessageDto updated = chatService.markMessageAsRead(conversationId, sentAt, messageId, currentUser);
        return ResponseEntity.ok(ApiResponse.success("Message marked as read", updated));
    }

    /**
     * WebSocket STOMP endpoint for direct real-time message sending.
     * Destination: /app/chat.send
     */
    @MessageMapping("/chat.send")
    @SendToUser("/queue/message-sent")
    public ChatMessageDto sendWebSocketMessage(@Valid @Payload SendMessageRequest request, Principal principal) {
        UserPrincipal currentUser = getCurrentUser(principal);
        ChatMessageDto dto = chatService.sendMessage(currentUser, request);
        log.info("[ChatController WebSocket] User '{}' sent message {} via STOMP",
                currentUser.getEmail(), dto.getId());
        return dto;
    }

    @MessageExceptionHandler(MethodArgumentNotValidException.class)
    @SendToUser("/queue/errors")
    public ApiResponse<Void> handleWebSocketValidationException(MethodArgumentNotValidException ex) {
        String errors = ex.getBindingResult() != null
                ? ex.getBindingResult().getFieldErrors().stream()
                        .map(err -> err.getField() + ": " + err.getDefaultMessage())
                        .collect(Collectors.joining(", "))
                : ex.getMessage();
        log.warn("[ChatController WebSocket] Validation error: {}", errors);
        return ApiResponse.error("Validation error: " + errors);
    }

    @MessageExceptionHandler({IllegalArgumentException.class, SecurityException.class, ResourceNotFoundException.class})
    @SendToUser("/queue/errors")
    public ApiResponse<Void> handleWebSocketClientException(Exception ex) {
        log.warn("[ChatController WebSocket] Request rejected: {}", ex.getMessage());
        return ApiResponse.error(ex.getMessage());
    }

    @MessageExceptionHandler(Exception.class)
    @SendToUser("/queue/errors")
    public ApiResponse<Void> handleWebSocketGenericException(Exception ex) {
        log.error("[ChatController WebSocket] Unexpected error: {}", ex.getMessage(), ex);
        return ApiResponse.error("Failed to process message");
    }

    private UserPrincipal getCurrentUser() {
        UserPrincipal user = UserContext.get();
        if (user == null || user.getUserId() == null) {
            throw new SecurityException("Unauthorized: No authenticated user context found");
        }
        return user;
    }

    /** STOMP variant - the trusted user is installed by StompConnectAuthInterceptor. */
    private UserPrincipal getCurrentUser(Principal principal) {
        if (principal instanceof UserPrincipal user && user.getUserId() != null) {
            return user;
        }
        throw new SecurityException("Unauthorized: No authenticated WebSocket user context found");
    }
}

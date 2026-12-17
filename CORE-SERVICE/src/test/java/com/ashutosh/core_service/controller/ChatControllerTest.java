package com.ashutosh.core_service.controller;

import com.ashutosh.core_service.dto.ApiResponse;
import com.ashutosh.core_service.dto.ChatMessageDto;
import com.ashutosh.core_service.dto.ConversationDto;
import com.ashutosh.core_service.dto.SendMessageRequest;
import com.ashutosh.core_service.entity.Conversation;
import com.ashutosh.core_service.entity.MessageStatus;
import com.ashutosh.core_service.exception.ResourceNotFoundException;
import com.ashutosh.core_service.security.InternalGatewayFilter;
import com.ashutosh.core_service.security.UserPrincipal;
import com.ashutosh.core_service.service.ChatService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class ChatControllerTest {

    private MockMvc mockMvc;
    private static final String VALID_GATEWAY_SECRET = "dev-gateway-internal-secret-change-in-prod-2026";

    @Mock
    private ChatService chatService;

    @InjectMocks
    private ChatController chatController;

    private final String aliceId = "11111111-1111-1111-1111-111111111111";
    private final String bobId = "22222222-2222-2222-2222-222222222222";

    @BeforeEach
    void setUp() {
        InternalGatewayFilter filter = new InternalGatewayFilter();
        ReflectionTestUtils.setField(filter, "expectedInternalSecret", VALID_GATEWAY_SECRET);

        mockMvc = MockMvcBuilders.standaloneSetup(chatController)
                .setControllerAdvice(new GlobalExceptionHandler())
                .addFilters(filter)
                .build();
    }

    @Test
    @DisplayName("Direct access to chat API without gateway secret is blocked with 403 Forbidden")
    void directAccessToChatEndpointsShouldBeBlocked() throws Exception {
        mockMvc.perform(get("/api/core/chat/conversations"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));
    }

    @Test
    @DisplayName("Missing X-User-Email header returns 401 Unauthorized")
    void missingUserEmailHeaderReturns401() throws Exception {
        mockMvc.perform(get("/api/core/chat/conversations")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, aliceId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    @DisplayName("Send message via WebSocket STOMP should return ChatMessageDto")
    void sendWebSocketMessageShouldReturnDto() {
        SendMessageRequest request = SendMessageRequest.builder()
                .recipientId(bobId)
                .recipientEmail("bob@chat.com")
                .content("Hey Bob, check this out!")
                .build();

        UUID messageId = UUID.randomUUID();
        UUID convId = UUID.randomUUID();

        ChatMessageDto responseDto = ChatMessageDto.builder()
                .id(messageId)
                .conversationId(convId)
                .senderId(aliceId)
                .senderEmail("alice@chat.com")
                .recipientId(bobId)
                .recipientEmail("bob@chat.com")
                .content("Hey Bob, check this out!")
                .status(MessageStatus.SENT)
                .sentAt(Instant.now())
                .build();

        UserPrincipal alicePrincipal = UserPrincipal.builder()
                .userId(aliceId)
                .email("alice@chat.com")
                .role("ROLE_USER")
                .build();

        when(chatService.sendMessage(eq(alicePrincipal), any(SendMessageRequest.class)))
                .thenReturn(responseDto);

        ChatMessageDto result = chatController.sendWebSocketMessage(request, alicePrincipal);

        assertNotNull(result);
        assertEquals(messageId, result.getId());
        assertEquals("Hey Bob, check this out!", result.getContent());
        assertEquals("alice@chat.com", result.getSenderEmail());
        assertEquals("bob@chat.com", result.getRecipientEmail());
    }

    @Test
    @DisplayName("WebSocket MessageExceptionHandler returns ApiResponse error envelope")
    void webSocketExceptionHandlerReturnsApiResponseError() {
        ApiResponse<Void> clientErr = chatController.handleWebSocketClientException(
                new SecurityException("Recipient does not match conversation participant"));
        assertFalse(clientErr.isSuccess());
        assertEquals("Recipient does not match conversation participant", clientErr.getMessage());

        ApiResponse<Void> genericErr = chatController.handleWebSocketGenericException(
                new RuntimeException("internal Cassandra IP 10.0.0.5"));
        assertFalse(genericErr.isSuccess());
        assertEquals("Failed to process message", genericErr.getMessage());
    }

    @Test
    @DisplayName("Get conversations through gateway should return 200 OK")
    void getConversationsThroughGatewayShouldReturnOk() throws Exception {
        UUID convId = UUID.randomUUID();
        ConversationDto convDto = ConversationDto.builder()
                .id(convId)
                .otherParticipantId(bobId)
                .otherParticipantEmail("bob@chat.com")
                .lastMessageContent("Hello!")
                .lastMessageTimestamp(Instant.now())
                .unreadCount(2)
                .build();

        when(chatService.getUserConversations(any(UserPrincipal.class)))
                .thenReturn(List.of(convDto));

        mockMvc.perform(get("/api/core/chat/conversations")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, aliceId)
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].otherParticipantEmail").value("bob@chat.com"))
                .andExpect(jsonPath("$.data[0].unreadCount").value(2));
    }

    @Test
    @DisplayName("Start conversation returns real unread count and validates email format")
    void startConversationValidationAndSuccess() throws Exception {
        UUID convId = UUID.randomUUID();
        Conversation conv = Conversation.builder()
                .id(convId)
                .participant1Id(aliceId)
                .participant1Email("alice@chat.com")
                .participant2Id(bobId)
                .participant2Email("bob@chat.com")
                .participant1UnreadCount(4L)
                .build();

        when(chatService.getOrCreateConversation(aliceId, "alice@chat.com", bobId, "bob@chat.com"))
                .thenReturn(conv);

        mockMvc.perform(post("/api/core/chat/conversations")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, aliceId)
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipientId\":\"" + bobId + "\",\"recipientEmail\":\"bob@chat.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(4));

        // Invalid email triggers 400 validation error
        mockMvc.perform(post("/api/core/chat/conversations")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, aliceId)
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipientId\":\"" + bobId + "\",\"recipientEmail\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    @DisplayName("Get messages supports limit and before pagination params")
    void getMessagesWithPaginationParams() throws Exception {
        UUID convId = UUID.randomUUID();
        Instant before = Instant.parse("2026-12-01T12:00:00Z");
        ChatMessageDto msg = ChatMessageDto.builder()
                .id(UUID.randomUUID())
                .conversationId(convId)
                .senderId(aliceId)
                .recipientId(bobId)
                .content("Paged message")
                .status(MessageStatus.SENT)
                .sentAt(before.minusSeconds(10))
                .build();

        when(chatService.getConversationMessages(eq(convId), any(UserPrincipal.class), eq(25), eq(before)))
                .thenReturn(List.of(msg));

        mockMvc.perform(get("/api/core/chat/conversations/" + convId + "/messages")
                        .param("limit", "25")
                        .param("before", before.toString())
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, aliceId)
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].content").value("Paged message"));
    }

    @Test
    @DisplayName("GlobalExceptionHandler maps 404, 400, 403, 405, 409, and sanitized 500 properly")
    void globalExceptionHandlerStatusMappings() throws Exception {
        UUID convId = UUID.randomUUID();
        UUID msgId = UUID.randomUUID();

        // 404 Not Found
        when(chatService.getConversationMessages(eq(convId), any(), eq(50), eq(null)))
                .thenThrow(new ResourceNotFoundException("Conversation not found"));
        mockMvc.perform(get("/api/core/chat/conversations/" + convId + "/messages")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, aliceId)
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false));

        // 403 SecurityException
        when(chatService.getConversationMessages(eq(convId), any(), eq(50), eq(null)))
                .thenThrow(new SecurityException("Access Denied"));
        mockMvc.perform(get("/api/core/chat/conversations/" + convId + "/messages")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, aliceId)
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com"))
                .andExpect(status().isForbidden());

        // 400 TypeMismatch (invalid UUID)
        mockMvc.perform(get("/api/core/chat/conversations/not-a-uuid/messages")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, aliceId)
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com"))
                .andExpect(status().isBadRequest());

        // 400 MissingServletRequestParameter (missing sentAt)
        mockMvc.perform(patch("/api/core/chat/conversations/" + convId + "/messages/" + msgId + "/read")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, aliceId)
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com"))
                .andExpect(status().isBadRequest());

        // 400 HttpMessageNotReadable (malformed JSON)
        mockMvc.perform(post("/api/core/chat/conversations")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, aliceId)
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest());

        // 405 Method Not Allowed
        mockMvc.perform(delete("/api/core/chat/conversations")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, aliceId)
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com"))
                .andExpect(status().isMethodNotAllowed());

        // 409 Conflict
        when(chatService.getOrCreateConversation(any(), any(), any(), any()))
                .thenThrow(new DataIntegrityViolationException("uk_violation"));
        mockMvc.perform(post("/api/core/chat/conversations")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, aliceId)
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recipientId\":\"" + bobId + "\",\"recipientEmail\":\"bob@chat.com\"}"))
                .andExpect(status().isConflict());

        // 500 Sanitized Internal Server Error (no raw exception message leaked)
        when(chatService.getUserConversations(any()))
                .thenThrow(new RuntimeException("sensitive postgres host 10.0.1.99"));
        mockMvc.perform(get("/api/core/chat/conversations")
                        .header(InternalGatewayFilter.HEADER_INTERNAL_SECRET, VALID_GATEWAY_SECRET)
                        .header(InternalGatewayFilter.HEADER_USER_ID, aliceId)
                        .header(InternalGatewayFilter.HEADER_USER_EMAIL, "alice@chat.com"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("An unexpected internal error occurred"));
    }
}

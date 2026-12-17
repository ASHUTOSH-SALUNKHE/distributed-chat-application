package com.ashutosh.core_service.security;

import com.ashutosh.core_service.entity.Conversation;
import com.ashutosh.core_service.repository.jpa.ConversationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StompConnectAuthInterceptorTest {

    @Mock
    private ConversationRepository conversationRepository;

    @Mock
    private MessageChannel channel;

    private StompConnectAuthInterceptor interceptor;
    private UserPrincipal alice;

    @BeforeEach
    void setUp() {
        interceptor = new StompConnectAuthInterceptor(conversationRepository);
        alice = UserPrincipal.builder()
                .userId("11111111-1111-1111-1111-111111111111")
                .email("alice@chat.com")
                .role("ROLE_USER")
                .build();
    }

    @Test
    @DisplayName("CONNECT succeeds with valid UserPrincipal in handshake session attributes")
    void connectWithValidSessionUserSucceeds() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        Map<String, Object> sessionAttrs = new HashMap<>();
        sessionAttrs.put(WebSocketHandshakeAuthInterceptor.WS_USER_ATTRIBUTE, alice);
        accessor.setSessionAttributes(sessionAttrs);
        accessor.setLeaveMutable(true);

        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
        Message<?> result = interceptor.preSend(message, channel);

        assertNotNull(result);
        assertEquals(alice, accessor.getUser());
    }

    @Test
    @DisplayName("CONNECT fails when handshake user attribute is missing or has blank email")
    void connectWithoutValidUserRejected() {
        StompHeaderAccessor noSessionAccessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        Message<byte[]> noSessionMsg = MessageBuilder.createMessage(new byte[0], noSessionAccessor.getMessageHeaders());
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(noSessionMsg, channel));

        StompHeaderAccessor blankEmailAccessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        blankEmailAccessor.setSessionAttributes(Map.of(
                WebSocketHandshakeAuthInterceptor.WS_USER_ATTRIBUTE,
                UserPrincipal.builder().userId("u1").email(" ").build()
        ));
        Message<byte[]> blankEmailMsg = MessageBuilder.createMessage(new byte[0], blankEmailAccessor.getMessageHeaders());
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(blankEmailMsg, channel));
    }

    @Test
    @DisplayName("SUBSCRIBE allows /user/queue/* destinations for authenticated user")
    void subscribeAllowsStandardUserQueues() {
        for (String dest : new String[]{"/user/queue/messages", "/user/queue/message-sent", "/user/queue/errors"}) {
            Message<byte[]> msg = stompFrame(StompCommand.SUBSCRIBE, dest, alice);
            assertDoesNotThrow(() -> interceptor.preSend(msg, channel));
        }
    }

    @Test
    @DisplayName("SUBSCRIBE allows conversation topic and receipts when user is participant")
    void subscribeAllowsConversationTopicsForParticipant() {
        UUID convId = UUID.randomUUID();
        Conversation conv = Conversation.builder()
                .id(convId)
                .participant1Id(alice.getUserId())
                .participant1Email(alice.getEmail())
                .participant2Id("bob-id")
                .participant2Email("bob@chat.com")
                .build();
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(conv));

        assertDoesNotThrow(() -> interceptor.preSend(
                stompFrame(StompCommand.SUBSCRIBE, "/topic/conversations/" + convId, alice), channel));
        assertDoesNotThrow(() -> interceptor.preSend(
                stompFrame(StompCommand.SUBSCRIBE, "/topic/conversations/" + convId + "/receipts", alice), channel));
    }

    @Test
    @DisplayName("SUBSCRIBE rejects non-participant conversation topic and unknown/spoofed destinations")
    void subscribeRejectsNonParticipantAndDisallowedDestinations() {
        UUID convId = UUID.randomUUID();
        Conversation conv = Conversation.builder()
                .id(convId)
                .participant1Id("other-1")
                .participant1Email("other1@chat.com")
                .participant2Id("other-2")
                .participant2Email("other2@chat.com")
                .build();
        when(conversationRepository.findById(convId)).thenReturn(Optional.of(conv));

        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(
                stompFrame(StompCommand.SUBSCRIBE, "/topic/conversations/" + convId, alice), channel));
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(
                stompFrame(StompCommand.SUBSCRIBE, "/topic/conversations/" + convId + "/receipts", alice), channel));
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(
                stompFrame(StompCommand.SUBSCRIBE, "/user/bob-id/queue/messages", alice), channel));
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(
                stompFrame(StompCommand.SUBSCRIBE, "/topic/conversations/not-a-uuid", alice), channel));
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(
                stompFrame(StompCommand.SUBSCRIBE, "/topic/broadcast", alice), channel));
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(
                stompFrame(StompCommand.SUBSCRIBE, "/user/queue/messages", null), channel));
    }

    @Test
    @DisplayName("SEND allows only /app/* destinations and rejects direct broker sends")
    void sendAllowsOnlyAppDestinations() {
        assertDoesNotThrow(() -> interceptor.preSend(
                stompFrame(StompCommand.SEND, "/app/chat.send", alice), channel));

        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(
                stompFrame(StompCommand.SEND, "/topic/conversations/" + UUID.randomUUID(), alice), channel));
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(
                stompFrame(StompCommand.SEND, "/queue/messages", alice), channel));
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(
                stompFrame(StompCommand.SEND, "/user/bob/queue/messages", alice), channel));
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(
                stompFrame(StompCommand.SEND, "/app/", alice), channel));
        assertThrows(MessageDeliveryException.class, () -> interceptor.preSend(
                stompFrame(StompCommand.SEND, "/app/chat.send", null), channel));
    }

    private Message<byte[]> stompFrame(StompCommand command, String destination, UserPrincipal user) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(command);
        accessor.setDestination(destination);
        if (user != null) {
            accessor.setUser(user);
        }
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}

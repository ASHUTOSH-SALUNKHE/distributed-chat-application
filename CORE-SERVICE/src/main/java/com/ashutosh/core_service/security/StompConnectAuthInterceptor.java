package com.ashutosh.core_service.security;

import com.ashutosh.core_service.repository.jpa.ConversationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * STOMP-level guard enforcing authentication on CONNECT and destination authorization
 * on SUBSCRIBE and SEND frames.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class StompConnectAuthInterceptor implements ChannelInterceptor {

    private static final Set<String> ALLOWED_USER_QUEUES = Set.of(
            "/user/queue/messages",
            "/user/queue/message-sent",
            "/user/queue/errors"
    );
    private static final String TOPIC_CONVERSATIONS_PREFIX = "/topic/conversations/";
    private static final String RECEIPTS_SUFFIX = "/receipts";
    private static final String APP_PREFIX = "/app/";

    private final ConversationRepository conversationRepository;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        if (StompCommand.CONNECT.equals(command)) {
            handleConnect(accessor);
        } else if (StompCommand.SUBSCRIBE.equals(command)) {
            handleSubscribe(accessor);
        } else if (StompCommand.SEND.equals(command)) {
            handleSend(accessor);
        }

        return message;
    }

    private void handleConnect(StompHeaderAccessor accessor) {
        Map<String, Object> session = accessor.getSessionAttributes();
        Object user = session != null ? session.get(WebSocketHandshakeAuthInterceptor.WS_USER_ATTRIBUTE) : null;

        if (!(user instanceof UserPrincipal principal) || !isValidPrincipal(principal)) {
            throw new MessageDeliveryException(
                    "WebSocket CONNECT rejected: no authenticated gateway user context on this session");
        }

        accessor.setUser(principal);
        log.debug("[CORE-SERVICE WS] STOMP CONNECT accepted for user {}", principal.getEmail());
    }

    private void handleSubscribe(StompHeaderAccessor accessor) {
        UserPrincipal user = requireAuthenticatedUser(accessor, "SUBSCRIBE");
        String destination = accessor.getDestination();
        if (!StringUtils.hasText(destination)) {
            throw new MessageDeliveryException("WebSocket SUBSCRIBE rejected: destination is required");
        }

        if (ALLOWED_USER_QUEUES.contains(destination)) {
            return;
        }

        if (destination.startsWith(TOPIC_CONVERSATIONS_PREFIX)) {
            UUID conversationId = parseConversationTopicUuid(destination);
            boolean isParticipant = conversationRepository.findById(conversationId)
                    .map(c -> c.hasParticipant(user.getUserId()))
                    .orElse(false);

            if (!isParticipant) {
                log.warn("[CORE-SERVICE WS] Rejected SUBSCRIBE from user '{}' to unauthorized destination '{}'",
                        user.getUserId(), destination);
                throw new MessageDeliveryException(
                        "WebSocket SUBSCRIBE rejected: not a participant of conversation " + conversationId);
            }
            return;
        }

        log.warn("[CORE-SERVICE WS] Rejected SUBSCRIBE from user '{}' to disallowed destination '{}'",
                user.getUserId(), destination);
        throw new MessageDeliveryException("WebSocket SUBSCRIBE rejected: destination not permitted: " + destination);
    }

    private void handleSend(StompHeaderAccessor accessor) {
        UserPrincipal user = requireAuthenticatedUser(accessor, "SEND");
        String destination = accessor.getDestination();
        if (!StringUtils.hasText(destination)
                || !destination.startsWith(APP_PREFIX)
                || destination.length() <= APP_PREFIX.length()) {
            log.warn("[CORE-SERVICE WS] Rejected SEND from user '{}' to disallowed destination '{}'",
                    user.getUserId(), destination);
            throw new MessageDeliveryException(
                    "WebSocket SEND rejected: direct send to destination not permitted: " + destination);
        }
    }

    private UserPrincipal requireAuthenticatedUser(StompHeaderAccessor accessor, String commandName) {
        if (accessor.getUser() instanceof UserPrincipal user && isValidPrincipal(user)) {
            return user;
        }
        throw new MessageDeliveryException(
                "WebSocket " + commandName + " rejected: unauthenticated STOMP session");
    }

    private boolean isValidPrincipal(UserPrincipal principal) {
        return principal != null
                && StringUtils.hasText(principal.getUserId())
                && StringUtils.hasText(principal.getEmail());
    }

    private UUID parseConversationTopicUuid(String destination) {
        String remainder = destination.substring(TOPIC_CONVERSATIONS_PREFIX.length());
        if (remainder.endsWith(RECEIPTS_SUFFIX)) {
            remainder = remainder.substring(0, remainder.length() - RECEIPTS_SUFFIX.length());
        }
        if (!StringUtils.hasText(remainder) || remainder.contains("/")) {
            throw new MessageDeliveryException(
                    "WebSocket SUBSCRIBE rejected: invalid conversation topic destination: " + destination);
        }
        try {
            return UUID.fromString(remainder);
        } catch (IllegalArgumentException ex) {
            throw new MessageDeliveryException(
                    "WebSocket SUBSCRIBE rejected: invalid conversation ID in destination: " + destination);
        }
    }
}

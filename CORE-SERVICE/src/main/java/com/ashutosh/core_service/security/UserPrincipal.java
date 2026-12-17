package com.ashutosh.core_service.security;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.security.Principal;

/**
 * Authenticated user forwarded by the API Gateway.
 *
 * Implements Principal so it can be installed as the STOMP user. getName() returns
 * the userId because Spring's convertAndSendToUser(userId, ...) matches against
 * the Principal name to route 1-on-1 messages to the right browser.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserPrincipal implements Serializable, Principal {
    private String userId;
    private String email;
    private String role;

    @Override
    @JsonIgnore
    public String getName() {
        return userId != null ? userId : email;
    }
}

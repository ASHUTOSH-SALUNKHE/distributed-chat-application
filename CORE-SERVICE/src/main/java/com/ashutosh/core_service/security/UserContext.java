package com.ashutosh.core_service.security;

/**
 * Thread-safe context holder for the authenticated user details forwarded by API Gateway.
 */
public final class UserContext {

    private static final ThreadLocal<UserPrincipal> CURRENT_USER = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(UserPrincipal user) {
        CURRENT_USER.set(user);
    }

    public static UserPrincipal get() {
        return CURRENT_USER.get();
    }

    public static String getUserId() {
        UserPrincipal user = CURRENT_USER.get();
        return user != null ? user.getUserId() : null;
    }

    public static String getEmail() {
        UserPrincipal user = CURRENT_USER.get();
        return user != null ? user.getEmail() : null;
    }

    public static String getRole() {
        UserPrincipal user = CURRENT_USER.get();
        return user != null ? user.getRole() : null;
    }

    public static void clear() {
        CURRENT_USER.remove();
    }
}


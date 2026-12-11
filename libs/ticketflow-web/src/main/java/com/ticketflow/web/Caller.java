package com.ticketflow.web;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Who is calling, as established by the API gateway: it validates the
 * Keycloak JWT, maps the user to a TicketFlow customer, removes any identity
 * header sent by the client, and forwards:
 * <pre>
 * X-User-Id      the Keycloak subject (sub)
 * X-Customer-Id  the TicketFlow customer id of that user
 * X-User-Roles   comma-separated realm roles (CUSTOMER, STAFF, ADMIN)
 * </pre>
 * The business services are not reachable from outside the Docker network, so
 * these headers can only come from the gateway (see README, Security).
 * Declare a {@code Caller} parameter in a controller method to get it.
 */
public record Caller(String userId, Long customerId, Set<String> roles) {

    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String CUSTOMER_ID_HEADER = "X-Customer-Id";
    public static final String ROLES_HEADER = "X-User-Roles";

    public static final String CUSTOMER = "CUSTOMER";
    public static final String STAFF = "STAFF";
    public static final String ADMIN = "ADMIN";

    public static Caller anonymous() {
        return new Caller(null, null, Set.of());
    }

    public static Caller of(String userId, Long customerId, String... roles) {
        return new Caller(userId, customerId, Set.of(roles));
    }

    static Set<String> parseRoles(String header) {
        if (header == null || header.isBlank()) {
            return Set.of();
        }
        return Arrays.stream(header.split(",")).map(String::trim).filter(r -> !r.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    public boolean isAuthenticated() {
        return userId != null;
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }

    public boolean isAdmin() {
        return hasRole(ADMIN);
    }

    /** 401 if nobody is logged in; otherwise the caller's customer id (403 if it has none). */
    public Long requireCustomerId() {
        requireAuthenticated();
        if (customerId == null) {
            throw new ForbiddenException("no customer profile for this user");
        }
        return customerId;
    }

    public void requireAuthenticated() {
        if (!isAuthenticated()) {
            throw new AuthenticationRequiredException();
        }
    }

    /** 401 if anonymous, 403 unless the caller has one of the roles. */
    public void requireAnyRole(String... anyOf) {
        requireAuthenticated();
        for (String role : anyOf) {
            if (hasRole(role)) {
                return;
            }
        }
        throw new ForbiddenException("requires role " + String.join(" or ", anyOf));
    }

    /** The resource belongs to {@code ownerCustomerId}: only its owner or an ADMIN may see/change it. */
    public void requireOwnerOrAdmin(Long ownerCustomerId) {
        requireAuthenticated();
        if (isAdmin()) {
            return;
        }
        if (customerId == null || !customerId.equals(ownerCustomerId)) {
            throw new ForbiddenException("this resource belongs to another customer");
        }
    }

    /**
     * Whose data to list: an ADMIN may ask for any customer (or must name one);
     * anyone else only gets their own, whatever they asked for (403 if they
     * asked for someone else's).
     */
    public Long customerScope(Long requested) {
        if (isAdmin()) {
            if (requested == null) {
                throw new BadRequestException("customerId: is required");
            }
            return requested;
        }
        Long own = requireCustomerId();
        if (requested != null && !requested.equals(own)) {
            throw new ForbiddenException("you can only list your own data");
        }
        return own;
    }
}

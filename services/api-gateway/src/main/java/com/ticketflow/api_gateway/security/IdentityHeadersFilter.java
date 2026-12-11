package com.ticketflow.api_gateway.security;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Forwards WHO is calling to the services, as three headers they trust
 * (com.ticketflow.web.Caller):
 * <pre>
 * X-User-Id      JWT sub
 * X-Customer-Id  TicketFlow customer id (CustomerResolver)
 * X-User-Roles   TicketFlow realm roles, comma-separated
 * </pre>
 * The same headers coming FROM THE CLIENT are always removed first, on every
 * request, authenticated or not: nobody can claim an identity by sending them.
 */
@Component
public class IdentityHeadersFilter implements GlobalFilter, Ordered {

    public static final String USER_ID = "X-User-Id";
    public static final String CUSTOMER_ID = "X-Customer-Id";
    public static final String ROLES = "X-User-Roles";

    /** The realm roles TicketFlow knows; Keycloak's own (offline_access, ...) are not forwarded. */
    static final Set<String> TICKETFLOW_ROLES = Set.of("CUSTOMER", "STAFF", "ADMIN");

    private final CustomerResolver customers;

    public IdentityHeadersFilter(CustomerResolver customers) {
        this.customers = customers;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest stripped = exchange.getRequest().mutate()
                .headers(h -> {
                    h.remove(USER_ID);
                    h.remove(CUSTOMER_ID);
                    h.remove(ROLES);
                })
                .build();
        ServerWebExchange anonymous = exchange.mutate().request(stripped).build();

        return ReactiveSecurityContextHolder.getContext()
                .map(SecurityContext::getAuthentication)
                .filter(JwtAuthenticationToken.class::isInstance)
                .cast(JwtAuthenticationToken.class)
                .flatMap(auth -> withIdentity(anonymous, auth.getToken()))
                .defaultIfEmpty(anonymous)
                .flatMap(chain::filter);
    }

    private Mono<ServerWebExchange> withIdentity(ServerWebExchange exchange, Jwt jwt) {
        String roles = String.join(",", roles(jwt));
        return customers.customerId(jwt)
                .map(String::valueOf)
                .defaultIfEmpty("")
                .map(customerId -> exchange.mutate().request(exchange.getRequest().mutate().headers(h -> {
                    h.set(USER_ID, jwt.getSubject());
                    h.set(ROLES, roles);
                    if (!customerId.isEmpty()) {
                        h.set(CUSTOMER_ID, customerId);
                    }
                }).build()).build());
    }

    static Set<String> roles(Jwt jwt) {
        if (jwt.getClaims().get("realm_access") instanceof Map<?, ?> access
                && access.get("roles") instanceof Collection<?> roles) {
            return roles.stream().map(String::valueOf).filter(TICKETFLOW_ROLES::contains)
                    .collect(Collectors.toCollection(java.util.TreeSet::new));
        }
        return Set.of();
    }
}

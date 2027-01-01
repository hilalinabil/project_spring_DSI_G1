package com.ticketflow.api_gateway.security;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.loadbalancer.reactive.ReactorLoadBalancerExchangeFilterFunction;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

/**
 * Keycloak user (JWT sub) -> TicketFlow customer id, through customer-service's
 * internal API (creates the customer on the user's first request). Cached in
 * memory: the mapping never changes once made. Bounded (LRU) so the cache cannot
 * grow without limit.
 */
@Component
public class CustomerResolver {

    private static final Logger log = LoggerFactory.getLogger(CustomerResolver.class);
    private static final int MAX_CACHED = 10_000;
    private static final Duration TIMEOUT = Duration.ofSeconds(3);
    private static final Duration CONFLICT_RETRY_DELAY = Duration.ofMillis(100);

    record ResolveRequest(String subject, String email, String firstName, String lastName) {
    }

    record CustomerResponse(Long id) {
    }

    private final WebClient customerService;
    private final Map<String, Long> cache = Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > MAX_CACHED;
        }
    });

    /** http://customer-service is resolved through Eureka by Spring Cloud LoadBalancer's filter. */
    public CustomerResolver(ReactorLoadBalancerExchangeFilterFunction loadBalancer) {
        this.customerService = WebClient.builder().filter(loadBalancer).baseUrl("http://customer-service").build();
    }

    /** @return the customer id, or empty when it cannot be resolved (no email, conflict, service down) */
    public Mono<Long> customerId(Jwt jwt) {
        Long cached = cache.get(jwt.getSubject());
        if (cached != null) {
            return Mono.just(cached);
        }
        String email = jwt.getClaimAsString("email");
        if (email == null || email.isBlank()) {
            log.warn("User {} has no email claim: no customer profile", jwt.getSubject());
            return Mono.empty();
        }
        return customerService.post().uri("/internal/customers/resolve")
                .bodyValue(new ResolveRequest(jwt.getSubject(), email, jwt.getClaimAsString("given_name"),
                        jwt.getClaimAsString("family_name")))
                .retrieve()
                .bodyToMono(CustomerResponse.class)
                .timeout(TIMEOUT)
                // Two concurrent first requests of the same user race on the
                // unique subject/email: the loser gets 409, and the second try
                // finds the row the winner just created.
                .retryWhen(Retry.backoff(1, CONFLICT_RETRY_DELAY)
                        .filter(WebClientResponseException.Conflict.class::isInstance))
                .map(CustomerResponse::id)
                .doOnNext(id -> cache.put(jwt.getSubject(), id))
                .onErrorResume(e -> {
                    log.warn("Customer of user {} not resolved: {}", jwt.getSubject(), e.toString());
                    return Mono.empty();
                });
    }
}

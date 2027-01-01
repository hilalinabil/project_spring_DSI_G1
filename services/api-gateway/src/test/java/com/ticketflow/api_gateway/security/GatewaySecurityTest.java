package com.ticketflow.api_gateway.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

/**
 * The real gateway (routes, security chain, identity filter) in front of a stub
 * that plays every downstream service: it echoes the identity headers it
 * received, and answers customer-service's internal resolve call. Keycloak is
 * replaced by a mocked JWT decoder ("token-alice" -> a CUSTOMER, etc.).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class GatewaySecurityTest {

    static final AtomicReference<Map<String, String>> lastHeaders = new AtomicReference<>();
    static final AtomicInteger resolveCalls = new AtomicInteger();
    static final AtomicInteger raceConflicts = new AtomicInteger();
    static final HttpServer stub = startStub();

    @DynamicPropertySource
    static void downstream(DynamicPropertyRegistry registry) {
        String uri = "http://localhost:" + stub.getAddress().getPort();
        for (String service : List.of("customer-service", "event-service", "booking-service", "ticket-service")) {
            registry.add("spring.cloud.discovery.client.simple.instances." + service + "[0].uri", () -> uri);
        }
    }

    @AfterAll
    static void stop() {
        stub.stop(0);
    }

    @MockitoBean
    ReactiveJwtDecoder jwtDecoder;

    @Autowired
    WebTestClient client;

    private static Jwt jwt(String subject, String email, String... roles) {
        return Jwt.withTokenValue("t").header("alg", "RS256").subject(subject)
                .claim("email", email).claim("given_name", "Alice").claim("family_name", "Martin")
                .claim("realm_access", Map.of("roles", List.of(roles)))
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).build();
    }

    @BeforeEach
    void tokens() {
        lastHeaders.set(null);
        when(jwtDecoder.decode(anyString())).thenReturn(Mono.error(new BadJwtException("bad token")));
        when(jwtDecoder.decode("token-alice"))
                .thenReturn(Mono.just(jwt("alice-sub", "alice@example.com", "CUSTOMER", "offline_access")));
        when(jwtDecoder.decode("token-admin"))
                .thenReturn(Mono.just(jwt("admin-sub", "admin@example.com", "ADMIN", "CUSTOMER")));
        when(jwtDecoder.decode("token-staff")).thenReturn(Mono.just(jwt("staff-sub", "staff@example.com", "STAFF")));
        when(jwtDecoder.decode("token-race"))
                .thenReturn(Mono.just(jwt("race-sub", "race@example.com", "CUSTOMER")));
    }

    @Test
    void catalogueIsPublicAndSpoofedIdentityHeadersAreRemoved() {
        client.get().uri("/api/events")
                .header("X-User-Id", "evil").header("X-Customer-Id", "1").header("X-User-Roles", "ADMIN")
                .exchange()
                .expectStatus().isOk();

        assertThat(lastHeaders.get()).doesNotContainKeys("x-user-id", "x-customer-id", "x-user-roles");
    }

    @Test
    void protectedRoutesNeedAValidToken() {
        client.get().uri("/api/bookings").exchange().expectStatus().isUnauthorized();
        client.get().uri("/api/bookings").header("Authorization", "Bearer forged").exchange()
                .expectStatus().isUnauthorized();
        assertThat(lastHeaders.get()).isNull();
    }

    @Test
    void authenticatedRequestsCarryTheCallersIdentityResolvedOnce() {
        int before = resolveCalls.get();
        for (int i = 0; i < 3; i++) {
            client.get().uri("/api/bookings").header("Authorization", "Bearer token-alice")
                    .header("X-Customer-Id", "999") // spoof attempt, replaced
                    .exchange().expectStatus().isOk();
        }

        assertThat(lastHeaders.get()).containsEntry("x-user-id", "alice-sub")
                .containsEntry("x-customer-id", "42")
                .containsEntry("x-user-roles", "CUSTOMER"); // offline_access is not forwarded
        assertThat(resolveCalls.get() - before).isEqualTo(1); // cached after the first request
    }

    @Test
    void resolveConflictIsRetriedOnceAndThenCached() {
        raceConflicts.set(0);
        int before = resolveCalls.get();

        for (int i = 0; i < 2; i++) {
            client.get().uri("/api/bookings").header("Authorization", "Bearer token-race")
                    .exchange().expectStatus().isOk();
        }

        assertThat(lastHeaders.get()).containsEntry("x-customer-id", "77");
        assertThat(raceConflicts.get()).isEqualTo(1); // one 409, then success
        assertThat(resolveCalls.get() - before).isEqualTo(2); // 409 + retry on the first request, cached on the second
    }

    @Test
    void roleRules() {
        client.post().uri("/api/events").header("Authorization", "Bearer token-alice").exchange()
                .expectStatus().isForbidden();
        client.post().uri("/api/events").header("Authorization", "Bearer token-admin").exchange()
                .expectStatus().isOk();
        client.get().uri("/api/customers").header("Authorization", "Bearer token-alice").exchange()
                .expectStatus().isForbidden();
        client.get().uri("/api/customers/me").header("Authorization", "Bearer token-alice").exchange()
                .expectStatus().isOk();
        client.post().uri("/api/tickets/ABCDEFGHJKLM/check-in").header("Authorization", "Bearer token-alice")
                .exchange().expectStatus().isForbidden();
        client.post().uri("/api/tickets/ABCDEFGHJKLM/check-in").header("Authorization", "Bearer token-staff")
                .exchange().expectStatus().isOk();
        assertThat(lastHeaders.get()).containsEntry("x-user-roles", "STAFF");
    }

    @Test
    void routesAndActuatorDetailsAreAdminOnly() {
        client.get().uri("/actuator/health").exchange().expectStatus().isOk();
        client.get().uri("/internal/events/1").header("Authorization", "Bearer token-alice").exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void swaggerUiAndTheServicesOpenApiDocumentsArePublic() {
        client.get().uri("/v3/api-docs/swagger-config").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.urls[0].url").isEqualTo("/docs/booking-service/v3/api-docs");
        client.get().uri("/docs/booking-service/v3/api-docs").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.openapi").isEqualTo("3.1.0");
    }

    @Test
    void corsPreflightFromTheFrontEndIsAllowed() {
        client.options().uri("/api/bookings")
                .header("Origin", "http://localhost:4200")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("Access-Control-Allow-Origin", "http://localhost:4200");
    }

    private static HttpServer startStub() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/internal/customers/resolve", exchange -> {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                resolveCalls.incrementAndGet();
                if (body.contains("race@example.com") && raceConflicts.compareAndSet(0, 1)) {
                    reply(exchange, 409, "{\"message\":\"a customer with this email is already linked\"}");
                } else {
                    String id = body.contains("race@example.com") ? "77" : "42";
                    reply(exchange, 200, "{\"id\":" + id + "}");
                }
            });
            server.createContext("/v3/api-docs", exchange -> reply(exchange, 200, "{\"openapi\":\"3.1.0\"}"));
            server.createContext("/api/", exchange -> {
                exchange.getRequestBody().readAllBytes();
                Map<String, String> headers = new java.util.HashMap<>();
                exchange.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(), String.join(",", v)));
                lastHeaders.set(headers);
                reply(exchange, 200, "{}");
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}

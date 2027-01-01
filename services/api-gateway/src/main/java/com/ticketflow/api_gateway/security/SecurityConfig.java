package com.ticketflow.api_gateway.security;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

/**
 * The gateway is the security boundary: it validates the Keycloak access token
 * (signature via the realm's JWKS, issuer, audience "ticketflow-api", expiry)
 * and applies the coarse, role-based rules below. Ownership ("is this MY
 * booking?") is checked by each service, from the identity headers the
 * gateway forwards (see IdentityHeadersFilter).
 * <p>
 * Stateless: no session, no CSRF token (the token travels in the Authorization
 * header, never in a cookie).
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    @Bean
    SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http,
                                                  CorsConfigurationSource corsConfigurationSource) {
        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .authorizeExchange(auth -> auth
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .pathMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        // API documentation (Swagger UI + each service's OpenAPI document).
                        .pathMatchers(HttpMethod.GET, "/swagger-ui.html", "/swagger-ui/**", "/webjars/**",
                                "/v3/api-docs/swagger-config", "/docs/*/v3/api-docs").permitAll()
                        // The catalogue is public; managing it is for admins.
                        .pathMatchers(HttpMethod.GET, "/api/events", "/api/events/**").permitAll()
                        .pathMatchers("/api/events/**").hasRole("ADMIN")
                        // Customers: your own profile (/me, or your id: checked by
                        // customer-service); the rest is for admins.
                        .pathMatchers("/api/customers/me").authenticated()
                        .pathMatchers(HttpMethod.GET, "/api/customers").hasRole("ADMIN")
                        .pathMatchers(HttpMethod.POST, "/api/customers").hasRole("ADMIN")
                        .pathMatchers(HttpMethod.DELETE, "/api/customers/**").hasRole("ADMIN")
                        // At the venue's door.
                        .pathMatchers(HttpMethod.POST, "/api/tickets/*/check-in").hasAnyRole("STAFF", "ADMIN")
                        .pathMatchers("/api/**").authenticated()
                        // Routes / actuator gateway endpoint and anything else.
                        .anyExchange().hasRole("ADMIN"))
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.jwtAuthenticationConverter(
                        new ReactiveJwtAuthenticationConverterAdapter(new KeycloakRealmRolesConverter()))))
                .build();
    }

    /** The Angular front end (and other browser clients) run on other origins. */
    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${ticketflow.security.cors.allowed-origins:http://localhost:4200}") List<String> origins) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(origins);
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        cors.setExposedHeaders(List.of("Location"));
        cors.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    /**
     * Keycloak puts realm roles in {@code realm_access.roles}: each becomes a
     * ROLE_xxx authority (hasRole("ADMIN") matches ROLE_ADMIN).
     */
    static class KeycloakRealmRolesConverter implements Converter<Jwt, AbstractAuthenticationToken> {

        @Override
        public AbstractAuthenticationToken convert(Jwt jwt) {
            return new JwtAuthenticationToken(jwt, authorities(jwt), jwt.getSubject());
        }

        static Collection<GrantedAuthority> authorities(Jwt jwt) {
            Object realmAccess = jwt.getClaims().get("realm_access");
            if (!(realmAccess instanceof Map<?, ?> map) || !(map.get("roles") instanceof Collection<?> roles)) {
                return List.of();
            }
            return roles.stream()
                    .map(String::valueOf)
                    .filter(IdentityHeadersFilter.TICKETFLOW_ROLES::contains)
                    .map(role -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + role))
                    .toList();
        }
    }

}

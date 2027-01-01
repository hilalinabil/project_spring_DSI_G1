package com.ticketflow.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.security.OAuthFlow;
import io.swagger.v3.oas.models.security.OAuthFlows;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;

/**
 * Shapes every service's OpenAPI document for the gateway's Swagger UI:
 * <ul>
 * <li>only the public API (/api/**): /internal/** is service-to-service and
 * not routed by the gateway;</li>
 * <li>the server is the gateway itself ("/", relative to the Swagger UI);</li>
 * <li>{@link Caller} parameters are hidden: the identity comes from the token,
 * through the gateway, never from the client;</li>
 * <li>a "keycloak" OAuth2 scheme (authorization code + PKCE): the Authorize
 * button logs in with Keycloak and sends the token.</li>
 * </ul>
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(OpenApiCustomizer.class)
public class OpenApiAutoConfiguration {

    static final String SCHEME = "keycloak";

    static {
        SpringDocUtils.getConfig().addRequestWrapperToIgnore(Caller.class);
    }

    @Bean
    OpenApiCustomizer ticketflowOpenApiCustomizer(
            @Value("${spring.application.name:ticketflow}") String application,
            @Value("${ticketflow.openapi.oidc-url:http://localhost:8180/realms/ticketflow/protocol/openid-connect}")
            String oidcUrl) {
        return openApi -> {
            Paths publicPaths = new Paths();
            if (openApi.getPaths() != null) {
                openApi.getPaths().forEach((path, item) -> {
                    if (path.startsWith("/api/")) {
                        publicPaths.addPathItem(path, item);
                    }
                });
            }
            openApi.setPaths(publicPaths);
            openApi.setServers(List.of(new Server().url("/").description("API gateway")));
            openApi.getInfo().title("TicketFlow - " + application).version("v1");
            openApi.setComponents(components(openApi).addSecuritySchemes(SCHEME, new SecurityScheme()
                    .type(SecurityScheme.Type.OAUTH2)
                    .description("Keycloak, realm ticketflow (client ticketflow-web, PKCE)")
                    .flows(new OAuthFlows().authorizationCode(new OAuthFlow()
                            .authorizationUrl(oidcUrl + "/auth")
                            .tokenUrl(oidcUrl + "/token")))));
            openApi.setSecurity(List.of(new SecurityRequirement().addList(SCHEME)));
        };
    }

    private static Components components(OpenAPI openApi) {
        if (openApi.getComponents() == null) {
            openApi.setComponents(new Components());
        }
        return openApi.getComponents();
    }
}

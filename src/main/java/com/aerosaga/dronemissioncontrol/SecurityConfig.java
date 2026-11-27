package com.aerosaga.dronemissioncontrol;

import java.util.Collection;
import java.util.HashSet;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.authority.mapping.GrantedAuthoritiesMapper;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.util.matcher.RequestMatcher;

@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            @Value("${aerosaga.security.oidc.enabled:false}") boolean oidcEnabled,
            @Value("${aerosaga.telemetry.api-key:}") String telemetryApiKey,
            GrantedAuthoritiesMapper oidcAuthoritiesMapper)
            throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .authorizeHttpRequests(authorize -> authorize
                        .anyRequest().permitAll())
                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessHandler((request, response, authentication) ->
                                response.setStatus(HttpStatus.NO_CONTENT.value())));

        if (oidcEnabled) {
            http.oauth2Login(oauth2 -> oauth2
                    .userInfoEndpoint(userInfo -> userInfo
                            .userAuthoritiesMapper(oidcAuthoritiesMapper))
                    .defaultSuccessUrl("/", true));
        }

        return http.build();
    }

    @Bean
    GrantedAuthoritiesMapper oidcAuthoritiesMapper(
            @Value("${aerosaga.security.azure.operator-role:AeroSaga.Operator}")
            String operatorRole) {
        if (operatorRole.isBlank()) {
            throw new IllegalStateException(
                    "AEROSAGA_AZURE_OPERATOR_ROLE must not be blank.");
        }

        return authorities -> {
            var mapped = new HashSet<GrantedAuthority>(authorities);
            boolean operator = authorities.stream()
                    .filter(OidcUserAuthority.class::isInstance)
                    .map(OidcUserAuthority.class::cast)
                    .anyMatch(authority ->
                            hasRole(authority, operatorRole));
            if (operator) {
                mapped.add(new SimpleGrantedAuthority(
                        "ROLE_AEROSAGA_OPERATOR"));
            }
            return mapped;
        };
    }

    private boolean hasRole(
            OidcUserAuthority authority, String expectedRole) {
        OidcIdToken idToken = authority.getIdToken();
        if (idToken != null
                && hasRole(idToken.getClaims(), expectedRole)) {
            return true;
        }

        OidcUserInfo userInfo = authority.getUserInfo();
        return userInfo != null
                && hasRole(userInfo.getClaims(), expectedRole);
    }

    private boolean hasRole(
            java.util.Map<String, Object> claims, String expectedRole) {
        Object rolesClaim = claims.get("roles");
        if (rolesClaim instanceof Collection<?> roles) {
            return roles.stream().anyMatch(expectedRole::equals);
        }
        return expectedRole.equals(rolesClaim);
    }

    private RequestMatcher apiAndWebSocketMatcher() {
        return request -> {
            String path = request.getServletPath();
            return path.equals("/api")
                    || path.startsWith("/api/")
                    || path.equals("/ws")
                    || path.startsWith("/ws/");
        };
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "aerosaga.security.oidc",
            name = "enabled",
            havingValue = "true")
    ClientRegistrationRepository azureClientRegistrationRepository(
            @Value("${aerosaga.security.azure.tenant-id:}") String tenantId,
            @Value("${aerosaga.security.azure.client-id:}") String clientId,
            @Value("${aerosaga.security.azure.client-secret:}") String clientSecret,
            @Value("${aerosaga.security.azure.redirect-uri:}") String redirectUri) {
        if (tenantId.isBlank()
                || clientId.isBlank()
                || clientSecret.isBlank()
                || redirectUri.isBlank()) {
            throw new IllegalStateException(
                    "Azure OIDC is enabled but tenant ID, client ID, client secret, or redirect URI is missing.");
        }
        try {
            UUID.fromString(tenantId);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "AEROSAGA_AZURE_TENANT_ID must be a tenant UUID.", exception);
        }

        String tenantEndpoint =
                "https://login.microsoftonline.com/" + tenantId;
        ClientRegistration registration = ClientRegistration
                .withRegistrationId("azure")
                .clientId(clientId)
                .clientSecret(clientSecret)
                .clientAuthenticationMethod(
                        ClientAuthenticationMethod.CLIENT_SECRET_POST)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri(redirectUri)
                .scope("openid", "profile", "email")
                .authorizationUri(
                        tenantEndpoint + "/oauth2/v2.0/authorize")
                .tokenUri(tenantEndpoint + "/oauth2/v2.0/token")
                .userInfoUri("https://graph.microsoft.com/oidc/userinfo")
                .userNameAttributeName("sub")
                .jwkSetUri(
                        tenantEndpoint + "/discovery/v2.0/keys")
                .issuerUri(tenantEndpoint + "/v2.0")
                .clientName("Azure Entra ID")
                .build();

        return new InMemoryClientRegistrationRepository(registration);
    }
}

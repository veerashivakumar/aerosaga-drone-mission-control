package com.aerosaga.dronemissioncontrol;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.mapping.GrantedAuthoritiesMapper;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;

class SecurityConfigTests {

    @Test
    void mapsOnlyTheConfiguredEntraOperatorAppRole() {
        GrantedAuthoritiesMapper mapper =
                new SecurityConfig().oidcAuthoritiesMapper(
                        "AeroSaga.Operator");
        OidcUserAuthority operator = authority(
                List.of("AeroSaga.Operator"));
        OidcUserAuthority viewer = authority(List.of("AeroSaga.Viewer"));

        assertTrue(hasAuthority(
                mapper.mapAuthorities(Set.of(operator)),
                "ROLE_AEROSAGA_OPERATOR"));
        assertFalse(hasAuthority(
                mapper.mapAuthorities(Set.of(viewer)),
                "ROLE_AEROSAGA_OPERATOR"));
    }

    private OidcUserAuthority authority(List<String> roles) {
        Instant issuedAt = Instant.now();
        OidcIdToken idToken = new OidcIdToken(
                "test-token",
                issuedAt,
                issuedAt.plusSeconds(60),
                Map.of(
                        "sub", "operator-id",
                        "roles", roles));
        return new OidcUserAuthority(idToken);
    }

    private boolean hasAuthority(
            Iterable<? extends GrantedAuthority> authorities,
            String expected) {
        for (GrantedAuthority authority : authorities) {
            if (expected.equals(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }
}

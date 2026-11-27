package com.aerosaga.dronemissioncontrol;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.List;

class TelemetryApiKeyFilterTests {

    private final TelemetryApiKeyFilter filter =
            new TelemetryApiKeyFilter("expected-key");

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatesOnlyTheTelemetryRequestWithTheConfiguredKey()
            throws Exception {
        MockHttpServletRequest request =
                new MockHttpServletRequest("POST", "/api/telemetry");
        request.setServletPath("/api/telemetry");
        request.addHeader(
                TelemetryApiKeyFilter.HEADER_NAME, "expected-key");

        filter.doFilter(
                request,
                new MockHttpServletResponse(),
                (servletRequest, servletResponse) -> assertTrue(
                        SecurityContextHolder.getContext()
                                .getAuthentication().isAuthenticated()));
    }

    @Test
    void rejectsWrongKeyAndOtherPaths() throws Exception {
        MockHttpServletRequest wrongKeyRequest =
                new MockHttpServletRequest("POST", "/api/telemetry");
        wrongKeyRequest.setServletPath("/api/telemetry");
        wrongKeyRequest.addHeader(
                TelemetryApiKeyFilter.HEADER_NAME, "wrong-key");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "operator",
                        null,
                        List.of(new SimpleGrantedAuthority(
                                "ROLE_AEROSAGA_OPERATOR"))));
        filter.doFilter(
                wrongKeyRequest,
                new MockHttpServletResponse(),
                (servletRequest, servletResponse) -> {
                    var authentication = SecurityContextHolder.getContext()
                            .getAuthentication();
                    assertTrue(authentication != null);
                    assertFalse(authentication.getAuthorities().stream()
                            .anyMatch(authority -> "ROLE_TELEMETRY_GENERATOR"
                                    .equals(authority.getAuthority())));
                });
        SecurityContextHolder.clearContext();

        MockHttpServletRequest otherPathRequest =
                new MockHttpServletRequest("POST", "/api/missions");
        otherPathRequest.setServletPath("/api/missions");
        otherPathRequest.addHeader(
                TelemetryApiKeyFilter.HEADER_NAME, "expected-key");
        filter.doFilter(
                otherPathRequest,
                new MockHttpServletResponse(),
                (servletRequest, servletResponse) -> assertFalse(
                        SecurityContextHolder.getContext()
                                .getAuthentication() != null));
    }
}

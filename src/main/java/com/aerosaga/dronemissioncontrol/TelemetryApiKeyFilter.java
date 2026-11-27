package com.aerosaga.dronemissioncontrol;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.io.IOException;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

final class TelemetryApiKeyFilter extends OncePerRequestFilter {

    static final String HEADER_NAME = "X-AeroSaga-Telemetry-Key";

    private final String configuredApiKey;

    TelemetryApiKeyFilter(String configuredApiKey) {
        this.configuredApiKey = configuredApiKey;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if ("POST".equals(request.getMethod())
                && "/api/telemetry".equals(request.getServletPath())
                && !configuredApiKey.isBlank()
                && matches(configuredApiKey, request.getHeader(HEADER_NAME))) {
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(new UsernamePasswordAuthenticationToken(
                    "telemetry-generator",
                    null,
                    List.of(new SimpleGrantedAuthority(
                            "ROLE_TELEMETRY_GENERATOR"))));
            SecurityContextHolder.setContext(context);
        }

        filterChain.doFilter(request, response);
    }

    private boolean matches(String expected, String provided) {
        return provided != null && MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }
}

package com.aerosaga.dronemissioncontrol;

import java.util.Map;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;

@RestController
public class AuthController {

    private final boolean oidcEnabled;
    private final boolean demoEnabled;
    private final String demoUsername;
    private final String demoPassword;

    public AuthController(
            @Value("${aerosaga.security.oidc.enabled:false}") boolean oidcEnabled,
            @Value("${aerosaga.security.demo.enabled:true}") boolean demoEnabled,
            @Value("${aerosaga.security.demo.username:operator@aerosaga.demo}") String demoUsername,
            @Value("${aerosaga.security.demo.password:demo-password}") String demoPassword) {
        this.oidcEnabled = oidcEnabled;
        this.demoEnabled = demoEnabled;
        this.demoUsername = demoUsername;
        this.demoPassword = demoPassword;
    }

    @GetMapping("/api/auth/status")
    public Map<String, Boolean> getAuthStatus() {
        return Map.of(
                "oidcEnabled", false,
                "demoEnabled", true);
    }

    @PostMapping("/api/auth/demo")
    public ResponseEntity<Map<String, String>> enterDemo(
            @RequestBody(required = false) Map<String, String> credentials,
            HttpServletRequest request) {
        var authorities = java.util.List.of(
                new SimpleGrantedAuthority("ROLE_AEROSAGA_OPERATOR"));
        var authentication = new UsernamePasswordAuthenticationToken(
                "demo-operator",
                null,
                authorities);
        authentication.setDetails("Demo-only local operator session");
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        request.getSession(true).setAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                context);

        return ResponseEntity.ok(Map.of(
                "username", "demo-operator",
                "displayName", "Demo Operator",
                "authenticationMode", "DEMO"));
    }

    @GetMapping("/api/auth/me")
    public Map<String, String> getCurrentUser(Authentication authentication) {
        if (authentication == null || authentication.getName() == null) {
            return Map.of(
                    "username", "demo-operator",
                    "displayName", "Demo Operator");
        }
        Object principal = authentication.getPrincipal();
        String displayName = principal instanceof OidcUser oidcUser
                ? oidcUser.getFullName()
                : authentication.getName();
        return Map.of(
                "username", authentication.getName(),
                "displayName", displayName == null
                        ? authentication.getName()
                        : displayName);
    }

    @GetMapping("/api/auth/csrf")
    public Map<String, String> getCsrfToken(HttpServletRequest request) {
        CsrfToken token = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        return Map.of("token", token != null ? token.getToken() : "demo-csrf-token");
    }
}

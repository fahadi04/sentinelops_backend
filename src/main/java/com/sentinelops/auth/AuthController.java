package com.sentinelops.auth;

import com.sentinelops.security.AuthenticationRateLimiter;
import com.sentinelops.security.RequestOriginGuard;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService authService;
    private final RequestOriginGuard originGuard;
    private final AuthenticationRateLimiter rateLimiter;
    private final String cookieName;
    private final String cookiePath;
    private final boolean cookieSecure;

    public AuthController(AuthService authService, RequestOriginGuard originGuard, AuthenticationRateLimiter rateLimiter,
                          @Value("${sentinelops.auth.refresh-cookie-name}") String cookieName,
                          @Value("${sentinelops.auth.refresh-cookie-path}") String cookiePath,
                          @Value("${sentinelops.auth.refresh-cookie-secure}") boolean cookieSecure) {
        this.authService = authService;
        this.originGuard = originGuard;
        this.rateLimiter = rateLimiter;
        this.cookieName = cookieName;
        this.cookiePath = cookiePath;
        this.cookieSecure = cookieSecure;
    }

    @PostMapping("/register")
    ResponseEntity<AuthDtos.AuthResponse> register(@Valid @RequestBody AuthDtos.RegisterRequest body,
                                                   HttpServletRequest request, HttpServletResponse response) {
        originGuard.requireAllowed(request);
        rateLimiter.check("register:" + request.getRemoteAddr());
        AuthDtos.SessionResult session = authService.register(body);
        setRefreshCookie(response, session.refreshToken(), authService.refreshLifetimeSeconds());
        return ResponseEntity.status(201).body(session.response());
    }

    @PostMapping("/login")
    ResponseEntity<AuthDtos.AuthResponse> login(@Valid @RequestBody AuthDtos.LoginRequest body,
                                                HttpServletRequest request, HttpServletResponse response) {
        originGuard.requireAllowed(request);
        rateLimiter.check("login:" + request.getRemoteAddr());
        AuthDtos.SessionResult session = authService.login(body);
        setRefreshCookie(response, session.refreshToken(), authService.refreshLifetimeSeconds());
        return ResponseEntity.ok(session.response());
    }

    @PostMapping("/refresh")
    ResponseEntity<AuthDtos.AccessTokenResponse> refresh(@CookieValue(name = "sentinelops_refresh", required = false) String cookie,
                                                          HttpServletRequest request, HttpServletResponse response) {
        originGuard.requireAllowed(request);
        if (cookie == null) return ResponseEntity.status(401).build();
        try {
            AuthDtos.RefreshResult result = authService.refresh(cookie);
            setRefreshCookie(response, result.refreshToken(), authService.refreshLifetimeSeconds());
            return ResponseEntity.ok(result.response());
        } catch (com.sentinelops.common.ApiException exception) {
            clearRefreshCookie(response);
            throw exception;
        }
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(@CookieValue(name = "sentinelops_refresh", required = false) String cookie,
                                HttpServletRequest request, HttpServletResponse response) {
        originGuard.requireAllowed(request);
        authService.logout(cookie);
        clearRefreshCookie(response);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    AuthDtos.CurrentUserResponse me(Authentication authentication) {
        Jwt jwt = (Jwt) authentication.getPrincipal();
        return authService.currentUser(UUID.fromString(jwt.getSubject()), UUID.fromString(jwt.getClaimAsString("org_id")));
    }

    private void setRefreshCookie(HttpServletResponse response, String token, long maxAge) {
        ResponseCookie cookie = ResponseCookie.from(cookieName, token).httpOnly(true).secure(cookieSecure)
                .sameSite("Strict").path(cookiePath).maxAge(maxAge).build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void clearRefreshCookie(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(cookieName, "").httpOnly(true).secure(cookieSecure)
                .sameSite("Strict").path(cookiePath).maxAge(0).build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}

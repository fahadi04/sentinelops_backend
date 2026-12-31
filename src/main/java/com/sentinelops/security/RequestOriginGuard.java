package com.sentinelops.security;

import com.sentinelops.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Arrays;

@Component
public class RequestOriginGuard {
    private final String allowedOrigins;
    public RequestOriginGuard(@Value("${sentinelops.cors.allowed-origins}") String allowedOrigins) { this.allowedOrigins = allowedOrigins; }

    public void requireAllowed(HttpServletRequest request) {
        String origin = request.getHeader("Origin");
        boolean allowed = origin != null && Arrays.stream(allowedOrigins.split(","))
                .map(String::trim).anyMatch(origin::equals);
        if (!allowed) throw new ApiException(HttpStatus.FORBIDDEN, "ORIGIN_NOT_ALLOWED", "Request origin is not allowed");
    }
}

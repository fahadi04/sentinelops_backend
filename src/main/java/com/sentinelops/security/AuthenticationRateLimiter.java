package com.sentinelops.security;

import com.sentinelops.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class AuthenticationRateLimiter {
    private static final int LIMIT = 10;
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public void check(String key) {
        Instant now = Instant.now();
        Window window = windows.compute(key, (ignored, current) -> current == null || current.startedAt().plus(WINDOW).isBefore(now)
                ? new Window(now, 1) : new Window(current.startedAt(), current.count() + 1));
        if (window.count() > LIMIT) throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "AUTH_RATE_LIMITED", "Too many authentication attempts");
        if (windows.size() > 10_000) windows.entrySet().removeIf(entry -> entry.getValue().startedAt().plus(WINDOW).isBefore(now));
    }

    private record Window(Instant startedAt, int count) { }
}

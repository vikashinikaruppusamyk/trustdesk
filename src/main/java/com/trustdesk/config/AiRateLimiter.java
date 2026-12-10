package com.trustdesk.config;

import com.trustdesk.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Per-user sliding-window limit on endpoints that call the model, so one user or a looping script cannot
 * exhaust the AI budget for everyone. In memory, so the limit is per instance; behind a load balancer the
 * same rule belongs in the gateway or a shared store.
 */
public class AiRateLimiter implements HandlerInterceptor {

    private static final long WINDOW_MS = 60_000;

    private final int limit;
    private final Clock clock;
    private final Map<String, Deque<Long>> hits = new ConcurrentHashMap<>();

    public AiRateLimiter(int limit, Clock clock) {
        this.limit = limit;
        this.clock = clock;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (limit <= 0 || !"POST".equals(request.getMethod())) {
            return true;
        }
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String user = auth == null ? request.getRemoteAddr() : auth.getName();
        long retryAfterSeconds = tryAcquire(user);
        if (retryAfterSeconds > 0) {
            response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "rate_limited",
                    "Too many AI requests; limit is " + limit + " per minute", Map.of("retry_after_seconds", retryAfterSeconds));
        }
        return true;
    }

    /** @return 0 when allowed, otherwise seconds until the next request would be allowed */
    long tryAcquire(String user) {
        long now = clock.millis();
        Deque<Long> window = hits.computeIfAbsent(user, k -> new ArrayDeque<>());
        synchronized (window) {
            while (!window.isEmpty() && now - window.peekFirst() >= WINDOW_MS) {
                window.pollFirst();
            }
            if (window.size() >= limit) {
                return Math.max(1, (window.peekFirst() + WINDOW_MS - now + 999) / 1000);
            }
            window.addLast(now);
            return 0;
        }
    }
}

package com.haynespro.assessment.mmt.config;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class RateLimitingInterceptor implements HandlerInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RateLimitingInterceptor.class);

    /** One bucket per authenticated principal (JWT subject). */
    private final ConcurrentMap<String, TokenBucket> buckets = new ConcurrentHashMap<>();

    @Value("${rate.limit.requests-per-minute:60}")
    private int requestsPerMinute;

    @Override
    public boolean preHandle(HttpServletRequest request,
                             HttpServletResponse response,
                             Object handler) throws Exception {

        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()
                || "anonymousUser".equals(auth.getPrincipal())) {
            // Unauthenticated traffic is handled upstream by Spring Security.
            return true;
        }

        String principal = auth.getName();
        TokenBucket bucket = buckets.computeIfAbsent(
                principal, k -> new TokenBucket(requestsPerMinute));

        response.addHeader("X-Rate-Limit-Limit", String.valueOf(requestsPerMinute));

        if (bucket.tryConsume()) {
            response.addHeader("X-Rate-Limit-Remaining",
                    String.valueOf(bucket.availableTokens()));
            return true;
        }

        log.warn("Rate limit exceeded for user '{}' on {} {}",
                principal, request.getMethod(), request.getRequestURI());

        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(
                "{\"error\":\"Too many requests\"," +
                "\"message\":\"Rate limit of " + requestsPerMinute + " req/min exceeded." +
                " Please cache results on your side or reduce request frequency.\"," +
                "\"retryAfterSeconds\":60}");
        return false;
    }

    static final class TokenBucket {

        private final long capacity;           // max tokens (= requests-per-minute)
        private long available;                // current token count
        private long lastRefillMs;             // wall-clock ms of last refill

        TokenBucket(long capacityPerMinute) {
            this.capacity    = capacityPerMinute;
            this.available   = capacityPerMinute; // start full
            this.lastRefillMs = System.currentTimeMillis();
        }

        synchronized boolean tryConsume() {
            refill();
            if (available > 0) {
                available--;
                return true;
            }
            return false;
        }

        synchronized long availableTokens() {
            refill();
            return available;
        }


        private void refill() {
            long now     = System.currentTimeMillis();
            long elapsed = now - lastRefillMs;
            if (elapsed <= 0) return;
            // tokensToAdd = capacity * elapsed / 60_000
            long tokensToAdd = (capacity * elapsed) / 60_000L;
            if (tokensToAdd > 0) {
                available     = Math.min(capacity, available + tokensToAdd);
                lastRefillMs  = now;
            }
        }
    }
}

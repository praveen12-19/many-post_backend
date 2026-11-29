package com.manypost.auth.service;

import com.manypost.common.config.AppProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

@Service
public class LoginRateLimiter {

    private final int maxAttempts;
    private final int windowMinutes;
    private final Clock clock;
    private final Map<String, Deque<Instant>> attemptsByIp = new ConcurrentHashMap<>();

    public LoginRateLimiter(AppProperties props, Clock clock) {
        this.maxAttempts = props.auth() != null && props.auth().loginMaxAttempts() > 0
                ? props.auth().loginMaxAttempts()
                : 5;
        this.windowMinutes = props.auth() != null && props.auth().loginWindowMinutes() > 0
                ? props.auth().loginWindowMinutes()
                : 15;
        this.clock = clock;
    }

    public boolean isBlocked(String clientIp) {
        Deque<Instant> timestamps = attemptsByIp.get(clientIp);
        if (timestamps == null) {
            return false;
        }
        Instant cutoff = clock.instant().minus(windowMinutes, ChronoUnit.MINUTES);
        synchronized (timestamps) {
            pruneOld(timestamps, cutoff);
            return timestamps.size() >= maxAttempts;
        }
    }

    public void recordFailure(String clientIp) {
        Instant now = clock.instant();
        Instant cutoff = now.minus(windowMinutes, ChronoUnit.MINUTES);
        Deque<Instant> timestamps = attemptsByIp.computeIfAbsent(clientIp, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            pruneOld(timestamps, cutoff);
            timestamps.addLast(now);
        }
    }

    public void reset(String clientIp) {
        attemptsByIp.remove(clientIp);
    }

    private void pruneOld(Deque<Instant> timestamps, Instant cutoff) {
        while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
            timestamps.removeFirst();
        }
    }
}

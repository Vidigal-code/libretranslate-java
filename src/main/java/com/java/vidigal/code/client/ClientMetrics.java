package com.java.vidigal.code.client;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.stream.Collectors;

/**
 * Thread-safe counters describing the requests issued by a client.
 */
final class ClientMetrics {

    private static final double NANOS_PER_MILLI = 1_000_000.0;

    private final LongAdder successCount = new LongAdder();
    private final LongAdder failureCount = new LongAdder();
    private final LongAdder totalLatencyNanos = new LongAdder();
    private final Map<String, LongAdder> errorTypeCounts = new ConcurrentHashMap<>();

    void recordSuccess(long latencyNanos) {
        successCount.increment();
        totalLatencyNanos.add(latencyNanos);
    }

    void recordFailure(String errorType, long latencyNanos) {
        failureCount.increment();
        totalLatencyNanos.add(latencyNanos);
        errorTypeCounts.computeIfAbsent(errorType, key -> new LongAdder()).increment();
    }

    long successCount() {
        return successCount.sum();
    }

    long failureCount() {
        return failureCount.sum();
    }

    double averageLatencyMillis() {
        long requests = successCount.sum() + failureCount.sum();
        return requests == 0 ? 0.0 : totalLatencyNanos.sum() / (requests * NANOS_PER_MILLI);
    }

    Map<String, Long> errorTypeCounts() {
        return errorTypeCounts.entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().sum()));
    }
}

package com.java.vidigal.code.test.cache;

import com.java.vidigal.code.request.Translation;
import com.java.vidigal.code.request.TranslationRequest;
import com.java.vidigal.code.request.TranslationResponse;
import com.java.vidigal.code.test.support.MutableClock;
import com.java.vidigal.code.utilities.cache.TranslationCache;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TranslationCacheTest {

    private static final long TTL_MILLIS = 1_000;
    private static final long MAINTENANCE_INTERVAL_MILLIS = 3_600_000;

    private final MutableClock clock = new MutableClock();

    @TempDir
    private Path directory;

    private TranslationCache cache(int maxSize) {
        return new TranslationCache(TTL_MILLIS, maxSize, MAINTENANCE_INTERVAL_MILLIS, null, clock);
    }

    private TranslationCache persistentCache(Path file) {
        return new TranslationCache(TTL_MILLIS, 10, MAINTENANCE_INTERVAL_MILLIS, file.toString(), clock);
    }

    private static TranslationRequest request(String... texts) {
        return new TranslationRequest(List.of(texts), "es", "en");
    }

    private static TranslationResponse response(String text) {
        return new TranslationResponse(List.of(new Translation(text, "en")));
    }

    @Test
    void returnsWhatWasCached() {
        try (TranslationCache cache = cache(10)) {
            cache.put(request("Hello"), response("Hola"));

            assertEquals(Optional.of(response("Hola")), cache.get(request("Hello")));
            assertEquals(1, cache.getCacheHits());
            assertEquals(1, cache.getCacheSize());
            assertEquals(10, cache.getMaxCacheSize());
        }
    }

    @Test
    void missesAnUnknownRequest() {
        try (TranslationCache cache = cache(10)) {
            cache.put(request("Hello"), response("Hola"));

            assertTrue(cache.get(request("Bye")).isEmpty());
            assertTrue(cache.get(new TranslationRequest(List.of("Hello"), "fr", "en")).isEmpty());
            assertTrue(cache.get(new TranslationRequest(List.of("Hello"), "es", "de")).isEmpty());
            assertEquals(3, cache.getCacheMisses());
        }
    }

    @Test
    void keepsRequestsWithDifferentSegmentationApart() {
        try (TranslationCache cache = cache(10)) {
            cache.put(request("ab", "c"), response("first"));

            assertTrue(cache.get(request("a", "bc")).isEmpty());
        }
    }

    @Test
    void expiresEntriesAfterTheTimeToLive() {
        try (TranslationCache cache = cache(10)) {
            cache.put(request("Hello"), response("Hola"));

            clock.advance(Duration.ofMillis(TTL_MILLIS));
            assertTrue(cache.get(request("Hello")).isPresent());

            clock.advance(Duration.ofMillis(1));
            assertTrue(cache.get(request("Hello")).isEmpty());
            assertEquals(0, cache.getCacheSize());
        }
    }

    @Test
    void neverExpiresEntriesWhenTheTimeToLiveIsZero() {
        try (TranslationCache cache = new TranslationCache(0, 10)) {
            cache.put(request("Hello"), response("Hola"));
            cache.evictExpiredEntries();

            assertTrue(cache.get(request("Hello")).isPresent());
        }
    }

    @Test
    void evictsExpiredEntriesOnDemand() {
        try (TranslationCache cache = cache(10)) {
            cache.put(request("old"), response("viejo"));
            clock.advance(Duration.ofMillis(TTL_MILLIS + 1));
            cache.put(request("new"), response("nuevo"));

            cache.evictExpiredEntries();

            assertEquals(List.of(response("nuevo")),
                    cache.getAllCache().stream().map(TranslationCache.CacheEntry::response).toList());
        }
    }

    @Test
    void evictsTheLeastRecentlyUsedEntryWhenFull() {
        try (TranslationCache cache = cache(2)) {
            cache.put(request("one"), response("uno"));
            cache.put(request("two"), response("dos"));
            cache.get(request("one"));

            cache.put(request("three"), response("tres"));

            assertTrue(cache.get(request("one")).isPresent());
            assertTrue(cache.get(request("two")).isEmpty());
            assertTrue(cache.get(request("three")).isPresent());
            assertEquals(2, cache.getCacheSize());
        }
    }

    @Test
    void computesTheHitRatio() {
        try (TranslationCache cache = cache(10)) {
            assertEquals(0.0, cache.getCacheHitRatio());
            cache.put(request("Hello"), response("Hola"));

            cache.get(request("Hello"));
            cache.get(request("Hello"));
            cache.get(request("Hello"));
            cache.get(request("Bye"));

            assertEquals(0.75, cache.getCacheHitRatio());
        }
    }

    @Test
    void staysUsableAfterBeingCleared() {
        try (TranslationCache cache = cache(10)) {
            cache.put(request("Hello"), response("Hola"));
            cache.get(request("Hello"));

            cache.clear();

            assertEquals(0, cache.getCacheSize());
            assertEquals(0, cache.getCacheHits());
            cache.put(request("Bye"), response("Adios"));
            assertTrue(cache.get(request("Bye")).isPresent());
        }
    }

    @Test
    void survivesConcurrentAccess() {
        try (TranslationCache cache = cache(1_000)) {
            try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                IntStream.range(0, 500).forEach(i -> executor.submit(() -> {
                    cache.put(request("text-" + i), response("texto-" + i));
                    cache.get(request("text-" + i));
                }));
            }

            assertEquals(500, cache.getCacheSize());
            assertEquals(500, cache.getCacheHits());
        }
    }

    @Test
    void restoresPersistedEntriesInANewCache() {
        Path file = directory.resolve("nested").resolve("cache.json");
        try (TranslationCache cache = persistentCache(file)) {
            cache.put(request("Hello", "World"), response("Hola"));
        }

        try (TranslationCache restored = persistentCache(file)) {
            assertEquals(Optional.of(response("Hola")), restored.get(request("Hello", "World")));
        }
    }

    @Test
    void writesToDiskOnlyWhenFlushed() {
        Path file = directory.resolve("cache.json");
        try (TranslationCache cache = persistentCache(file)) {
            cache.put(request("Hello"), response("Hola"));
            assertFalse(Files.exists(file));

            cache.flush();

            assertTrue(Files.exists(file));
        }
    }

    @Test
    void doesNotRestoreExpiredEntries() {
        Path file = directory.resolve("cache.json");
        try (TranslationCache cache = persistentCache(file)) {
            cache.put(request("Hello"), response("Hola"));
        }
        clock.advance(Duration.ofMillis(TTL_MILLIS + 1));

        try (TranslationCache restored = persistentCache(file)) {
            assertEquals(0, restored.getCacheSize());
        }
    }

    @Test
    void deletesThePersistentFileWhenCleared() {
        Path file = directory.resolve("cache.json");
        try (TranslationCache cache = persistentCache(file)) {
            cache.put(request("Hello"), response("Hola"));
            cache.flush();

            cache.clear();

            assertFalse(Files.exists(file));
        }
    }

    @Test
    void ignoresACorruptedPersistentFile() throws IOException {
        Path file = directory.resolve("cache.json");
        Files.writeString(file, "{ not a cache");

        try (TranslationCache cache = persistentCache(file)) {
            assertEquals(0, cache.getCacheSize());
        }
    }

    @Test
    void rejectsInvalidSettings() {
        assertThrows(IllegalArgumentException.class, () -> new TranslationCache(-1, 10));
        assertThrows(IllegalArgumentException.class, () -> new TranslationCache(1_000, 0));
        assertThrows(IllegalArgumentException.class, () -> new TranslationCache(1_000, 10, 999, null, clock));
        assertThrows(IllegalArgumentException.class, () -> new TranslationCache(1_000, 10, 1_000, " ", clock));
    }
}

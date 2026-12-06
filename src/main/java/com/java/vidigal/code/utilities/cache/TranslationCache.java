package com.java.vidigal.code.utilities.cache;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.vidigal.code.request.TranslationRequest;
import com.java.vidigal.code.request.TranslationResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/**
 * A thread-safe cache of translation responses keyed by the full {@link TranslationRequest}.
 * <p>
 * Entries expire after a time-to-live and the least recently used entry is evicted in O(1) when
 * the cache is full. Optionally the cache is persisted as JSON: it is loaded on creation and
 * written by a background maintenance task, by {@link #flush()} and by {@link #close()}, so a
 * crash loses at most the entries added since the last maintenance run.
 * </p>
 */
public final class TranslationCache implements AutoCloseable {

    private static final Logger logger = LoggerFactory.getLogger(TranslationCache.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<PersistedEntry>> PERSISTED_TYPE = new TypeReference<>() {
    };
    private static final long MIN_MAINTENANCE_INTERVAL_MILLIS = 1_000;
    private static final float LOAD_FACTOR = 0.75f;

    private final ReentrantLock lock = new ReentrantLock();
    private final ReentrantLock flushLock = new ReentrantLock();
    private final Map<TranslationRequest, CacheEntry> entries;
    private final AtomicLong cacheHits = new AtomicLong();
    private final AtomicLong cacheMisses = new AtomicLong();
    private final AtomicBoolean dirty = new AtomicBoolean();
    private final long ttlMillis;
    private final int maxCacheSize;
    private final Path persistentCachePath;
    private final Clock clock;
    private final ScheduledExecutorService maintenanceScheduler;

    /**
     * Creates an in-memory cache.
     *
     * @param ttlMillis    the time-to-live in milliseconds; 0 disables expiration
     * @param maxCacheSize the maximum number of entries, must be positive
     * @throws IllegalArgumentException if any parameter is invalid
     */
    public TranslationCache(long ttlMillis, int maxCacheSize) {
        this(ttlMillis, maxCacheSize, defaultMaintenanceInterval(ttlMillis), null, Clock.systemUTC());
    }

    /**
     * Creates a cache with full control over maintenance, persistence and time source.
     *
     * @param ttlMillis                 the time-to-live in milliseconds; 0 disables expiration
     * @param maxCacheSize              the maximum number of entries, must be positive
     * @param maintenanceIntervalMillis how often expired entries are evicted and the cache is
     *                                  flushed to disk, at least 1000
     * @param persistentCachePath       the cache file, or {@code null} to keep the cache in memory only
     * @param clock                     the time source
     * @throws IllegalArgumentException if any parameter is invalid
     */
    public TranslationCache(long ttlMillis, int maxCacheSize, long maintenanceIntervalMillis,
                            String persistentCachePath, Clock clock) {
        if (ttlMillis < 0) {
            throw new IllegalArgumentException("TTL must be non-negative");
        }
        if (maxCacheSize <= 0) {
            throw new IllegalArgumentException("Maximum cache size must be positive");
        }
        if (maintenanceIntervalMillis < MIN_MAINTENANCE_INTERVAL_MILLIS) {
            throw new IllegalArgumentException(
                    "Maintenance interval must be at least " + MIN_MAINTENANCE_INTERVAL_MILLIS + " ms");
        }
        if (persistentCachePath != null && persistentCachePath.isBlank()) {
            throw new IllegalArgumentException("Persistent cache path must not be blank");
        }
        this.ttlMillis = ttlMillis;
        this.maxCacheSize = maxCacheSize;
        this.persistentCachePath = persistentCachePath == null ? null : Path.of(persistentCachePath);
        this.clock = Objects.requireNonNull(clock, "clock");
        this.entries = new LinkedHashMap<>(16, LOAD_FACTOR, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<TranslationRequest, CacheEntry> eldest) {
                return size() > TranslationCache.this.maxCacheSize;
            }
        };
        loadFromDisk();
        this.maintenanceScheduler = startMaintenance(maintenanceIntervalMillis);
    }

    private static long defaultMaintenanceInterval(long ttlMillis) {
        return Math.max(ttlMillis / 2, MIN_MAINTENANCE_INTERVAL_MILLIS);
    }

    /**
     * Looks up the cached response of a request.
     *
     * @param request the translation request
     * @return the cached response, or empty if absent or expired
     */
    public Optional<TranslationResponse> get(TranslationRequest request) {
        Objects.requireNonNull(request, "request");
        CacheEntry entry;
        lock.lock();
        try {
            entry = entries.get(request);
            if (entry != null && isExpired(entry, clock.millis())) {
                entries.remove(request);
                dirty.set(true);
                entry = null;
            }
        } finally {
            lock.unlock();
        }
        if (entry == null) {
            cacheMisses.incrementAndGet();
            return Optional.empty();
        }
        cacheHits.incrementAndGet();
        return Optional.of(entry.response());
    }

    /**
     * Caches the response of a request, evicting the least recently used entry if the cache is full.
     *
     * @param request  the translation request
     * @param response the response to cache
     */
    public void put(TranslationRequest request, TranslationResponse response) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(response, "response");
        lock.lock();
        try {
            entries.put(request, new CacheEntry(response, clock.millis()));
        } finally {
            lock.unlock();
        }
        dirty.set(true);
    }

    /**
     * Removes every entry, resets the statistics and deletes the persistent cache file.
     * The cache remains usable afterwards.
     */
    public void clear() {
        lock.lock();
        try {
            entries.clear();
        } finally {
            lock.unlock();
        }
        cacheHits.set(0);
        cacheMisses.set(0);
        dirty.set(false);
        deletePersistentFile();
    }

    /**
     * Removes the entries whose time-to-live has elapsed.
     */
    public void evictExpiredEntries() {
        if (ttlMillis == 0) {
            return;
        }
        long now = clock.millis();
        lock.lock();
        try {
            if (entries.values().removeIf(entry -> isExpired(entry, now))) {
                dirty.set(true);
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Writes the cache to the persistent file if persistence is enabled and there are unsaved changes.
     *
     * @throws UncheckedIOException if the file cannot be written
     */
    public void flush() {
        if (persistentCachePath == null || !dirty.compareAndSet(true, false)) {
            return;
        }
        flushLock.lock();
        try {
            writeToDisk(snapshot());
        } catch (IOException e) {
            dirty.set(true);
            throw new UncheckedIOException("Failed to save persistent cache to " + persistentCachePath, e);
        } finally {
            flushLock.unlock();
        }
    }

    /**
     * Stops the maintenance task and flushes the cache to disk. Entries stay readable.
     */
    @Override
    public void close() {
        if (maintenanceScheduler != null) {
            maintenanceScheduler.shutdownNow();
        }
        try {
            flush();
        } catch (UncheckedIOException e) {
            logger.error("Failed to flush the persistent cache on close", e);
        }
    }

    /**
     * @return an immutable snapshot of the cache entries, least recently used first
     */
    public List<CacheEntry> getAllCache() {
        lock.lock();
        try {
            return List.copyOf(entries.values());
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return the ratio of hits to lookups, or 0.0 if there was no lookup
     */
    public double getCacheHitRatio() {
        long hits = cacheHits.get();
        long total = hits + cacheMisses.get();
        return total == 0 ? 0.0 : (double) hits / total;
    }

    /**
     * @return the number of lookups answered from the cache
     */
    public long getCacheHits() {
        return cacheHits.get();
    }

    /**
     * @return the number of lookups that found no usable entry
     */
    public long getCacheMisses() {
        return cacheMisses.get();
    }

    /**
     * @return the current number of entries
     */
    public int getCacheSize() {
        lock.lock();
        try {
            return entries.size();
        } finally {
            lock.unlock();
        }
    }

    /**
     * @return the maximum number of entries
     */
    public int getMaxCacheSize() {
        return maxCacheSize;
    }

    private boolean isExpired(CacheEntry entry, long now) {
        return ttlMillis > 0 && now - entry.timestamp() > ttlMillis;
    }

    private ScheduledExecutorService startMaintenance(long intervalMillis) {
        if (ttlMillis == 0 && persistentCachePath == null) {
            return null;
        }
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().daemon().name("libretranslate-cache-maintenance").factory());
        scheduler.scheduleWithFixedDelay(this::runMaintenance, intervalMillis, intervalMillis, TimeUnit.MILLISECONDS);
        return scheduler;
    }

    private void runMaintenance() {
        try {
            evictExpiredEntries();
            flush();
        } catch (UncheckedIOException e) {
            logger.error("Cache maintenance failed", e);
        }
    }

    private List<PersistedEntry> snapshot() {
        lock.lock();
        try {
            return entries.entrySet().stream()
                    .map(entry -> new PersistedEntry(entry.getKey(), entry.getValue().response(), entry.getValue().timestamp()))
                    .toList();
        } finally {
            lock.unlock();
        }
    }

    private void writeToDisk(List<PersistedEntry> snapshot) throws IOException {
        Path directory = persistentCachePath.toAbsolutePath().getParent();
        Files.createDirectories(directory);
        Path temporaryFile = Files.createTempFile(directory, "translation-cache", ".tmp");
        try {
            MAPPER.writeValue(temporaryFile.toFile(), snapshot);
            Files.move(temporaryFile, persistentCachePath, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporaryFile);
        }
        logger.debug("Saved {} cache entries to {}", snapshot.size(), persistentCachePath);
    }

    private void loadFromDisk() {
        if (persistentCachePath == null || !Files.isRegularFile(persistentCachePath)) {
            return;
        }
        try {
            List<PersistedEntry> persisted = MAPPER.readValue(persistentCachePath.toFile(), PERSISTED_TYPE);
            long now = clock.millis();
            for (PersistedEntry entry : persisted) {
                CacheEntry cacheEntry = new CacheEntry(entry.response(), entry.timestamp());
                if (!isExpired(cacheEntry, now)) {
                    entries.put(entry.request(), cacheEntry);
                }
            }
            logger.info("Loaded {} entries from persistent cache at {}", entries.size(), persistentCachePath);
        } catch (IOException e) {
            logger.warn("Ignoring unreadable persistent cache at {}", persistentCachePath, e);
        }
    }

    private void deletePersistentFile() {
        if (persistentCachePath == null) {
            return;
        }
        flushLock.lock();
        try {
            Files.deleteIfExists(persistentCachePath);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to delete persistent cache at " + persistentCachePath, e);
        } finally {
            flushLock.unlock();
        }
    }

    /**
     * A cached response.
     *
     * @param response  the cached translation response
     * @param timestamp when the entry was stored, in epoch milliseconds
     */
    public record CacheEntry(TranslationResponse response, long timestamp) {
    }

    /**
     * On-disk representation of a cache entry.
     */
    record PersistedEntry(TranslationRequest request, TranslationResponse response, long timestamp) {
    }
}

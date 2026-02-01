package dev.nano.sbot.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Service for caching LLM responses to reduce latency and cost.
 * Implements LRU cache with configurable TTL for frequently asked questions.
 * 
 * @author vvarakavi
 * @since 1.0
 */
@Service
public class ResponseCacheService {

    private static final Logger log = LoggerFactory.getLogger(ResponseCacheService.class);
    
    // Default cache settings
    private static final int MAX_CACHE_SIZE = 100;
    private static final long CACHE_TTL_SECONDS = 3600; // 1 hour
    
    // LRU Cache implementation
    private final Map<String, CacheEntry> cache;
    
    // Cache statistics
    private final ConcurrentHashMap<String, Long> stats = new ConcurrentHashMap<>();

    public ResponseCacheService() {
        // LRU cache that removes oldest entries when full
        this.cache = new LinkedHashMap<>(MAX_CACHE_SIZE, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                boolean shouldRemove = size() > MAX_CACHE_SIZE;
                if (shouldRemove) {
                    log.debug("Evicting cache entry: {}", eldest.getKey().substring(0, Math.min(50, eldest.getKey().length())));
                }
                return shouldRemove;
            }
        };
        
        stats.put("hits", 0L);
        stats.put("misses", 0L);
        stats.put("evictions", 0L);
    }

    /**
     * Generate a cache key from question and context
     */
    public String generateCacheKey(String question, String username, int documentCount) {
        // Normalize the question for better cache hits
        String normalizedQuestion = question.trim().toLowerCase()
            .replaceAll("\\s+", " ")
            .replaceAll("[^a-z0-9\\s]", "");
        
        // Include document count to invalidate cache when documents change
        return String.format("%s|%s|%d", normalizedQuestion, username != null ? username : "anon", documentCount);
    }

    /**
     * Get cached response if available and not expired
     */
    public Optional<String> get(String cacheKey) {
        synchronized (cache) {
            CacheEntry entry = cache.get(cacheKey);
            
            if (entry == null) {
                stats.merge("misses", 1L, Long::sum);
                log.debug("Cache MISS for key: {}", cacheKey.substring(0, Math.min(50, cacheKey.length())));
                return Optional.empty();
            }
            
            // Check if entry has expired
            if (entry.isExpired()) {
                cache.remove(cacheKey);
                stats.merge("misses", 1L, Long::sum);
                log.debug("Cache entry EXPIRED for key: {}", cacheKey.substring(0, Math.min(50, cacheKey.length())));
                return Optional.empty();
            }
            
            stats.merge("hits", 1L, Long::sum);
            log.info("Cache HIT for key: {} (age: {}s)", 
                cacheKey.substring(0, Math.min(50, cacheKey.length())),
                entry.getAgeSeconds());
            
            return Optional.of(entry.getResponse());
        }
    }

    /**
     * Store response in cache
     */
    public void put(String cacheKey, String response) {
        if (response == null || response.isEmpty()) {
            return;
        }
        
        synchronized (cache) {
            cache.put(cacheKey, new CacheEntry(response, CACHE_TTL_SECONDS));
            log.debug("Cached response for key: {} (size: {} chars)", 
                cacheKey.substring(0, Math.min(50, cacheKey.length())),
                response.length());
        }
    }

    /**
     * Store response with custom TTL
     */
    public void put(String cacheKey, String response, long ttlSeconds) {
        if (response == null || response.isEmpty()) {
            return;
        }
        
        synchronized (cache) {
            cache.put(cacheKey, new CacheEntry(response, ttlSeconds));
        }
    }

    /**
     * Invalidate all cache entries (e.g., when new documents are added)
     */
    public void invalidateAll() {
        synchronized (cache) {
            int size = cache.size();
            cache.clear();
            log.info("Invalidated all {} cache entries", size);
        }
    }

    /**
     * Invalidate cache entries for a specific user
     */
    public void invalidateForUser(String username) {
        synchronized (cache) {
            cache.entrySet().removeIf(entry -> entry.getKey().contains("|" + username + "|"));
            log.info("Invalidated cache entries for user: {}", username);
        }
    }

    /**
     * Get cache statistics
     */
    public Map<String, Object> getStats() {
        Map<String, Object> result = new LinkedHashMap<>();
        synchronized (cache) {
            result.put("size", cache.size());
            result.put("maxSize", MAX_CACHE_SIZE);
            result.put("ttlSeconds", CACHE_TTL_SECONDS);
        }
        result.put("hits", stats.get("hits"));
        result.put("misses", stats.get("misses"));
        
        long total = stats.get("hits") + stats.get("misses");
        double hitRate = total > 0 ? (double) stats.get("hits") / total * 100 : 0;
        result.put("hitRate", String.format("%.2f%%", hitRate));
        
        return result;
    }

    /**
     * Internal cache entry with TTL
     */
    private static class CacheEntry {
        private final String response;
        private final Instant createdAt;
        private final long ttlSeconds;

        public CacheEntry(String response, long ttlSeconds) {
            this.response = response;
            this.createdAt = Instant.now();
            this.ttlSeconds = ttlSeconds;
        }

        public String getResponse() {
            return response;
        }

        public boolean isExpired() {
            return Instant.now().isAfter(createdAt.plusSeconds(ttlSeconds));
        }

        public long getAgeSeconds() {
            return Instant.now().getEpochSecond() - createdAt.getEpochSecond();
        }
    }
}

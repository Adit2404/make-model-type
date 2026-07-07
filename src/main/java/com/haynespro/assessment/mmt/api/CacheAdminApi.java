package com.haynespro.assessment.mmt.api;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentMap;

import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCache;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.haynespro.assessment.mmt.service.IdentificationService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/v1/admin/cache")
@SecurityRequirement(name = "Bearer Authentication")
@Tag(
        name = "Cache Management",
        description = "Inspect cache entry counts and evict entries at runtime."
)
public class CacheAdminApi {

    private final CacheManager cacheManager;
    private final IdentificationService identificationService;

    public CacheAdminApi(CacheManager cacheManager,
                         IdentificationService identificationService) {
        this.cacheManager = cacheManager;
        this.identificationService = identificationService;
    }

    @Operation(summary = "Get cache entry counts",
               description = "Returns the number of entries currently held in each cache. "
                           + "Upgrade to Caffeine to get hit/miss/eviction statistics.")
    @GetMapping(value = "/stats", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> getStats() {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String name : cacheManager.getCacheNames()) {
            Cache cache = cacheManager.getCache(name);
            if (cache instanceof ConcurrentMapCache cmc) {
                ConcurrentMap<Object, Object> store = cmc.getNativeCache();
                result.put(name, Map.of(
                        "entryCount", store.size(),
                        "keys", store.keySet()
                ));
            } else if (cache != null) {
                result.put(name, Map.of("info", cache.getClass().getSimpleName()));
            }
        }
        return ResponseEntity.ok(result);
    }

    @Operation(summary = "List all cache names")
    @GetMapping(value = "/names", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Iterable<String>> getCacheNames() {
        return ResponseEntity.ok(cacheManager.getCacheNames());
    }

    @Operation(summary = "Evict a specific cache",
               description = "Clears all entries in the named cache. "
                           + "Valid names: makes, make, models, model, types, type.")
    @DeleteMapping(value = "/{cacheName}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> evictCache(@PathVariable String cacheName) {
        Cache cache = cacheManager.getCache(cacheName);
        if (cache == null) {
            return ResponseEntity.notFound().build();
        }
        cache.clear();
        return ResponseEntity.ok("\"Cache '" + cacheName + "' evicted. Next request will reload from DB.\"");
    }

    @Operation(summary = "Evict all caches",
               description = "Clears every cache entry. The service will reload "
                           + "data from the database on the next request for each key.")
    @DeleteMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> evictAllCaches() {
        identificationService.evictAllCaches();
        return ResponseEntity.ok("\"All caches evicted successfully.\"");
    }
}

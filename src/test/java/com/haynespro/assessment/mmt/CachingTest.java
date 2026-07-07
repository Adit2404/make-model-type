package com.haynespro.assessment.mmt;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;

import com.haynespro.assessment.mmt.config.CacheConfiguration;
import com.haynespro.assessment.mmt.model.Make;
import com.haynespro.assessment.mmt.repository.MakeRepository;
import com.haynespro.assessment.mmt.service.IdentificationService;


@SpringBootTest
class CachingTest {

    @Autowired private IdentificationService identificationService;
    @Autowired private CacheManager cacheManager;
    @Autowired private MakeRepository makeRepository;

    @BeforeEach
    void clearCachesBeforeEach() {
        identificationService.evictAllCaches();
    }

    @Test
    @DisplayName("getAllMakes() populates the 'makes' cache on first call")
    void firstCallPopulatesCache() {
        Cache makesCache = cacheManager.getCache(CacheConfiguration.CACHE_MAKES);
        assertNotNull(makesCache);
        assertNull(makesCache.get("allMakes"), "Cache should be empty before first call");

        List<Make> result = identificationService.getAllMakes();
        assertFalse(result.isEmpty(), "Should return at least one make");

        Cache.ValueWrapper cached = makesCache.get("allMakes");
        assertNotNull(cached, "Cache should be populated after first call");
        assertEquals(result, cached.get(), "Cached value must match the returned value");
    }

    @Test
    @DisplayName("Second call to getAllMakes() returns equal results (served from cache)")
    void secondCallServedFromCache() {
        List<Make> firstCall  = identificationService.getAllMakes();
        List<Make> secondCall = identificationService.getAllMakes();
        assertEquals(firstCall, secondCall, "Second call should return equal cached results");
    }

    @Test
    @DisplayName("getMakeById() populates the 'make' cache keyed by id")
    void getMakeByIdPopulatesCache() {
        int id = makeRepository.findAll().getFirst().getId();

        Make result = identificationService.getMakeById(id);
        assertNotNull(result);

        Cache makeCache = cacheManager.getCache(CacheConfiguration.CACHE_MAKE);
        assertNotNull(makeCache);
        Cache.ValueWrapper cached = makeCache.get(id);
        assertNotNull(cached, "make cache should contain entry for id=" + id);
        assertEquals(result, cached.get());
    }

    @Test
    @DisplayName("evictAllCaches() removes every entry from every cache")
    void evictAllCachesRemovesEntries() {
        // Warm up.
        identificationService.getAllMakes();
        int makeId = makeRepository.findAll().getFirst().getId();
        identificationService.getMakeById(makeId);
        identificationService.getModelsByMakeId(makeId);

        identificationService.evictAllCaches();

        Cache makesCache = cacheManager.getCache(CacheConfiguration.CACHE_MAKES);
        assertNotNull(makesCache);
        assertNull(makesCache.get("allMakes"), "Cache should be empty after eviction");

        Cache makeCache = cacheManager.getCache(CacheConfiguration.CACHE_MAKE);
        assertNotNull(makeCache);
        assertNull(makeCache.get(makeId), "Individual make cache should be empty after eviction");
    }

    @Test
    @DisplayName("getModelsByMakeId() caches results per makeId")
    void modelsAreCachedPerMakeId() {
        int makeId = makeRepository.findAll().getFirst().getId();

        var first  = identificationService.getModelsByMakeId(makeId);
        var second = identificationService.getModelsByMakeId(makeId);
        assertEquals(first, second, "Same makeId should return equal cached models");

        Cache modelsCache = cacheManager.getCache(CacheConfiguration.CACHE_MODELS);
        assertNotNull(modelsCache);
        assertNotNull(modelsCache.get(makeId), "models cache should hold an entry for makeId=" + makeId);
    }

    @Test
    @DisplayName("getTypesByModelId() caches results per modelId")
    void typesAreCachedPerModelId() {
        int makeId  = makeRepository.findAll().getFirst().getId();
        int modelId = identificationService.getModelsByMakeId(makeId).getFirst().getId();

        var first  = identificationService.getTypesByModelId(modelId);
        var second = identificationService.getTypesByModelId(modelId);
        assertEquals(first, second, "Same modelId should return equal cached types");

        Cache typesCache = cacheManager.getCache(CacheConfiguration.CACHE_TYPES);
        assertNotNull(typesCache);
        assertNotNull(typesCache.get(modelId));
    }
}

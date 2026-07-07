package com.haynespro.assessment.mmt.config;

import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;


@Configuration
@EnableCaching
public class CacheConfiguration {

    public static final String CACHE_MAKES  = "makes";
    public static final String CACHE_MAKE   = "make";
    public static final String CACHE_MODELS = "models";
    public static final String CACHE_MODEL  = "model";
    public static final String CACHE_TYPES  = "types";
    public static final String CACHE_TYPE   = "type";

    @Bean
    public CacheManager cacheManager() {
        return new ConcurrentMapCacheManager(
                CACHE_MAKES, CACHE_MAKE,
                CACHE_MODELS, CACHE_MODEL,
                CACHE_TYPES, CACHE_TYPE);
    }
}

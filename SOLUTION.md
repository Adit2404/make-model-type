# Solution: Caching & Rate Limiting for the Make/Model/Type Identification Service

## Problem Summary

| Symptom | Root Cause |
|---|---|
| "Services are slow at times" | Every HTTP request executes a live DB query |
| 20–30 identical requests per minute from a single client | Third-party JS/Python/PHP clients do not cache responses |
| Seemingly random, high-volume requests | Number-plate lookup services drive unpredictable query patterns |
| Database cannot keep up | No layer exists between the HTTP handler and the DB connection pool |

---

## Implemented Solution (this branch)

Two complementary mechanisms are introduced with **zero new Maven dependencies** — everything runs on top of the libraries already on the classpath via `spring-boot-starter-web`.

### 1. Application-Level Response Caching (`@Cacheable`)

**Files changed / created:**
- `config/CacheConfiguration.java` — defines a `CacheManager` bean
- `service/IdentificationService.java` — annotated with `@Cacheable` / `@CacheEvict`
- `api/CacheAdminApi.java` — runtime cache inspection & eviction endpoints

**How it works:**

```
Client → HTTP request
    → Spring AOP intercepts service call
    → Cache HIT?  → return stored value immediately
    → Cache MISS? → execute DB query, store result, return value
```

Every read method in `IdentificationService` is annotated:

```java
@Cacheable(value = "makes", key = "'allMakes'")
public List<Make> getAllMakes() { ... }

@Cacheable(value = "models", key = "#makeId")
public List<Model> getModelsByMakeId(int makeId) { ... }

@Cacheable(value = "types", key = "#modelId")
public List<Type> getTypesByModelId(int modelId) { ... }
```

Vehicle make/model/type data is **essentially static** (it changes only when new manuals are released), so a long-lived cache is safe. The first request for a given key hits the database; every subsequent request for the same key is answered in microseconds from the in-process `ConcurrentHashMap`.

**Cache Manager in use:** `ConcurrentMapCacheManager` (ships inside `spring-context`, no extra jar).

**Limitations of `ConcurrentMapCacheManager`:**
- No TTL — entries live until explicitly evicted or the JVM restarts.
- No maximum size — unbounded growth if the dataset is very large.
- Local per-JVM — two instances of the service have independent caches.

These limitations are addressed in the **Production Upgrade** sections below.

**Cache Admin API** (all require JWT):
```
GET    /v1/admin/cache/stats          # entry count per cache
GET    /v1/admin/cache/names          # list of cache names
DELETE /v1/admin/cache/{cacheName}    # evict one cache (e.g. after a data import)
DELETE /v1/admin/cache               # evict all caches
```

---

### 2. Per-User Rate Limiting (Token Bucket)

**Files changed / created:**
- `config/RateLimitingInterceptor.java` — Spring MVC `HandlerInterceptor`
- `config/WebMvcConfiguration.java` — registers the interceptor on `/v1/identification/**`

**How it works:**

Each authenticated JWT subject (username) owns a `TokenBucket`. The bucket starts full with `rate.limit.requests-per-minute` tokens (default: 60). Tokens refill continuously at 1 token/second. A request that finds an empty bucket receives **HTTP 429** immediately — no thread is blocked.

```
Request arrives → authenticate (Spring Security)
    → interceptor looks up / creates bucket for user
    → bucket has tokens? → consume 1, set X-Rate-Limit-Remaining header, continue
    → bucket empty?      → return HTTP 429 with Retry-After guidance
```

Response headers on every request:
```
X-Rate-Limit-Limit: 60
X-Rate-Limit-Remaining: 47
```

HTTP 429 body (JSON):
```json
{
  "error": "Too many requests",
  "message": "Rate limit of 60 req/min exceeded. Please cache results on your side or reduce request frequency.",
  "retryAfterSeconds": 60
}
```

This directly addresses clients doing 20–30 identical requests per minute — they exhaust their bucket and receive 429s, with a clear message telling them to cache on their side.

**Configuration** (`application.properties`):
```properties
# Cache
cache.ttl.hours=1           # Not used by ConcurrentMapCacheManager; placeholder for Caffeine upgrade
cache.max.size=5000         # Same

# Rate limiting
rate.limit.requests-per-minute=60
```

---

### 3. Tests

`CachingTest.java` contains **6 integration tests** run with the full Spring context:

| Test | Validates |
|---|---|
| `firstCallPopulatesCache` | DB is queried on cache miss and result is stored |
| `secondCallServedFromCache` | Second call returns equal result (served from cache) |
| `getMakeByIdPopulatesCache` | Single-entity cache keyed by ID works |
| `evictAllCachesRemovesEntries` | `evictAllCaches()` truly clears every cache |
| `modelsAreCachedPerMakeId` | List-by-makeId is cached correctly |
| `typesAreCachedPerModelId` | List-by-modelId is cached correctly |

Run with:
```bash
# Requires Maven 3.9+ and Java 21 (set JAVA_HOME)
export JAVA_HOME=/path/to/jdk-21
mvn test
```

---

## Production Upgrade — Option A: Caffeine (local, bounded, TTL)

Caffeine is a high-performance, near-optimal caching library for the JVM. It replaces `ConcurrentMapCacheManager` with no annotation changes.

**Step 1 — add dependencies to `pom.xml`:**
```xml
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-cache</artifactId>
</dependency>
<dependency>
    <groupId>com.github.ben-manes.caffeine</groupId>
    <artifactId>caffeine</artifactId>
</dependency>
```

**Step 2 — update `CacheConfiguration.java`:**
```java
@Bean
public Caffeine<Object, Object> caffeineConfig() {
    return Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofHours(1))  // TTL = 1 hour
            .maximumSize(5000)                       // LRU eviction
            .recordStats();                          // exposes hit/miss metrics
}

@Bean
public CacheManager cacheManager(Caffeine<Object, Object> caffeine) {
    CaffeineCacheManager manager = new CaffeineCacheManager(
            "makes", "make", "models", "model", "types", "type");
    manager.setCaffeine(caffeine);
    return manager;
}
```

**Step 3 — expose Caffeine stats in `CacheAdminApi`:**
```java
if (cache instanceof CaffeineCache cc) {
    var stats = cc.getNativeCache().stats();
    // hitRate(), missCount(), evictionCount(), averageLoadPenalty()
}
```

**Benefit over `ConcurrentMapCacheManager`:** automatic TTL expiry, bounded size (LRU), and rich hit-rate statistics.

---

## AWS Future Scope

### A) AWS ElastiCache (Redis) — Distributed, Shared Cache

When the service runs as **multiple instances** behind a load balancer, each JVM has its own in-process cache. This means:
- The first request to each instance hits the DB (cold start after deployment).
- A cache eviction on instance A does not affect instance B.

**AWS ElastiCache (Redis)** solves this with a shared cache:

```
┌──────────────────────────────────────────────────────────┐
│  ALB                                                      │
│   ├── EC2 / ECS instance A  ──┐                          │
│   └── EC2 / ECS instance B  ──┼──► ElastiCache (Redis)  │
│                                │   Single shared cache    │
│                                │   TTL, max-memory policy │
└──────────────────────────────────────────────────────────┘
```

**Implementation changes:**

1. Add to `pom.xml`:
   ```xml
   <dependency>
       <groupId>org.springframework.boot</groupId>
       <artifactId>spring-boot-starter-data-redis</artifactId>
   </dependency>
   ```

2. `application.properties`:
   ```properties
   spring.data.redis.host=<elasticache-endpoint>.cache.amazonaws.com
   spring.data.redis.port=6379
   spring.cache.type=redis
   spring.cache.redis.time-to-live=3600000   # 1 hour in ms
   ```

3. `CacheConfiguration.java` — replace `ConcurrentMapCacheManager` with `RedisCacheManager`:
   ```java
   @Bean
   public RedisCacheManager cacheManager(RedisConnectionFactory factory) {
       var config = RedisCacheConfiguration.defaultCacheConfig()
               .entryTtl(Duration.ofHours(1))
               .serializeValuesWith(
                   RedisSerializationContext.SerializationPair
                       .fromSerializer(new GenericJackson2JsonRedisSerializer()));
       return RedisCacheManager.builder(factory)
               .cacheDefaults(config)
               .build();
   }
   ```

4. All `@Cacheable` / `@CacheEvict` annotations in `IdentificationService` remain **unchanged**.

**Note:** Domain objects (`Make`, `Model`, `Type`) must implement `Serializable` or be serialised to JSON for Redis transport.

---

### B) AWS API Gateway — Edge Throttling & Caching

**Rate limiting at the application level** (our `RateLimitingInterceptor`) protects a single instance but cannot stop a flood from reaching the JVM at all. AWS API Gateway enforces limits **before the request hits the network interface** of the service.

```
Internet
   │
   ▼
AWS API Gateway  ──► throttle (burst / rate per API key)
                 ──► cache GET responses (TTL configurable per route)
                 ──► forward only un-throttled, un-cached requests
   │
   ▼
ALB → EC2 / ECS (Spring Boot service)
```

**Configuration in API Gateway:**

| Setting | Recommended Value |
|---|---|
| Default throttling rate | 60 req/s per stage |
| Default burst | 100 req |
| Per-route throttling (`GET /v1/identification/makes`) | 10 req/s |
| Cache TTL for GET `/makes` | 3 600 s (1 hour) |
| Cache TTL for GET `/models/{makeId}` | 3 600 s |

**Effect on the codebase:** `RateLimitingInterceptor` can be **removed** because API Gateway becomes the single rate-limiting layer.

---
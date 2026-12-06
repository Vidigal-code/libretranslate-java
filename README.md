# LibreTranslate API Java Library

[![Maven Central](https://img.shields.io/maven-central/v/io.github.vidigal-code/libretranslate-java)](https://central.sonatype.com/artifact/io.github.vidigal-code/libretranslate-java)
[![Release](https://github.com/Vidigal-code/libretranslate-java/actions/workflows/release.yml/badge.svg)](https://github.com/Vidigal-code/libretranslate-java/actions/workflows/release.yml)

A resilient Java 21 client for the [LibreTranslate](https://libretranslate.com/) translation API: synchronous
and asynchronous translations, batches, language validation, caching, rate limiting, retries with backoff,
a circuit breaker and monitoring statistics.

## Features

- **Sync and async translations** — `CompletableFuture` backed by virtual threads.
- **Batch translation** — several texts in a single API call, results in the same order.
- **Language validation** — case-insensitive codes resolved to the exact code the API expects
  (`pt-br` → `pt-BR`), from a registry that can be loaded from the instance's `/languages` endpoint.
- **Cache** — thread-safe, TTL expiration, O(1) LRU eviction, optional JSON persistence. Cached
  translations keep being served while the API is down.
- **Rate limiting** — token bucket, plus an automatic pause when the API answers `429`.
- **Retries** — network errors and HTTP 429/500/502/503/504 are retried with exponential backoff;
  other API errors (400, 403, ...) fail immediately.
- **Circuit breaker** — stops calling an unhealthy API and probes it again after a timeout.
- **Monitoring** — success/failure counts, average latency, error breakdown, cache and rate limiter statistics.

## Requirements

- Java 21 or later
- Maven 3.9+

Runtime dependencies: Jackson Databind and the SLF4J API. The library ships no logging
configuration: add the SLF4J binding of your choice to see its logs.

## Installation

The library is published on Maven Central. Replace `2.0.1` with the latest version shown in the badge above.

Maven:

```xml
<dependency>
    <groupId>io.github.vidigal-code</groupId>
    <artifactId>libretranslate-java</artifactId>
    <version>2.0.1</version>
</dependency>
```

Gradle:

```kotlin
implementation("io.github.vidigal-code:libretranslate-java:2.0.1")
```

## Usage

`apiUrl` accepts either the instance base URL (`https://host`) or its translate endpoint
(`https://host/translate`). The API key is optional: pass `null` for instances that do not require one.

### Basic translation

```java
try (LibreTranslatePlugin plugin = new LibreTranslatePlugin("https://libretranslate.example.com", apiKey)) {
    String spanish = plugin.translateText("Hello, world!", "es", "en");
    String detected = plugin.translateText("Bonjour le monde", "en"); // source language detected by the API
}
```

### Batch translation

```java
List<String> results = plugin.translateBatch(List.of("Hello", "World"), "es", "en"); // at most 50 texts
```

### Asynchronous translation

```java
plugin.translateTextAsync("Hello, world!", "fr")
      .thenAccept(System.out::println)
      .join();
```

A failed asynchronous translation completes the future exceptionally with a `LibreTranslateException` as cause.

### Custom configuration

```java
LibreTranslateConfig config = LibreTranslateConfig.builder()
        .apiUrl("https://libretranslate.example.com")
        .apiKey(System.getenv("LIBRETRANSLATE_API_KEY"))
        .connectionTimeout(5_000)
        .socketTimeout(10_000)
        .maxRequestsPerSecond(10)
        .maxRetries(3)
        .enableCache(true)
        .enablePersistentCache(true, "/var/data/libretranslate-cache.json")
        .cacheTtlMillis(3_600_000)
        .build();

try (LibreTranslatePlugin plugin = new LibreTranslatePlugin(config)) {
    // ...
}
```

### Configuration from the environment

`LibreTranslateConfig.fromProperties()` reads system properties first and environment variables second.
The property `libretranslate.api.url` maps to the environment variable `LIBRETRANSLATE_API_URL`, and so on.

```bash
export LIBRETRANSLATE_API_URL="https://libretranslate.example.com"
export LIBRETRANSLATE_API_KEY="your-api-key"
export LIBRETRANSLATE_CACHE_ENABLED="true"
```

```java
try (LibreTranslatePlugin plugin = new LibreTranslatePlugin(LibreTranslateConfig.fromProperties())) {
    // ...
}
```

### Supported languages

The registry starts with the languages of the public LibreTranslate models (see the `Language` enum).
A self-hosted instance may serve a different set, which can be loaded at startup:

```java
plugin.getLanguageRegistry().fetchFromApi("https://libretranslate.example.com").join();
```

Languages can also be managed manually with `addLanguage`, `removeLanguage` and `resetToDefaults`.

### Monitoring

```java
LibreTranslateClientImpl.MonitoringStats stats = plugin.getMonitoringStats();
stats.successCount();
stats.failureCount();
stats.averageLatencyMillis();
stats.errorTypeCounts();          // e.g. {HTTP_503=2, HttpTimeoutException=1}
stats.circuitBreakerState();      // CLOSED, OPEN or HALF_OPEN
stats.rateLimiterStats();
stats.cacheStats();               // null when caching is disabled
```

## Configuration options

| Builder method                      | Property (`libretranslate.` prefix)       | Description                                                   | Default            |
|-------------------------------------|-------------------------------------------|---------------------------------------------------------------|--------------------|
| `apiUrl`                            | `api.url`                                 | Instance base URL or translate endpoint                       | required           |
| `apiKey`                            | `api.key`                                 | API key, sent as `api_key`                                    | none               |
| `connectionTimeout`                 | `connection.timeout`                      | Connection timeout (ms), 100–30000                            | 5000               |
| `socketTimeout`                     | `socket.timeout`                          | Timeout per request (ms), 100–60000                           | 10000              |
| `maxRequestsPerSecond`              | `max.requests.per.second`                 | Client-side rate limit, 1–100                                 | 10                 |
| `rateLimitCooldown`                 | `rate.limit.cooldown`                     | Pause after a `429` response (ms), 0–60000                    | 5000               |
| `enableRetry`                       | `retry.enabled`                           | Retry transient failures                                      | true               |
| `maxRetries`                        | `max.retries`                             | Retries after the first attempt, 0–5                          | 3                  |
| `retryStrategy`                     | —                                         | Delay between retries                                         | 1 s × 2ⁿ, max 30 s |
| `enableCache`                       | `cache.enabled`                           | In-memory cache                                               | false              |
| `maxCacheSize`                      | `cache.max.size`                          | Maximum number of cached translations                         | 1000               |
| `cacheTtlMillis`                    | `cache.ttl.millis`                        | Time-to-live of cache entries (ms), 0 = never expire          | 3600000            |
| `cleanupIntervalMillis`             | `cleanup.interval.millis`                 | Interval of eviction and disk flush (ms), at least 1000       | 1800000            |
| `enablePersistentCache`             | `persistent.cache.enabled` / `.path`      | Persist the cache to a JSON file                              | false              |
| `circuitBreakerFailureThreshold`    | `circuit.breaker.failure.threshold`       | Consecutive failures that open the circuit                    | 5                  |
| `circuitBreakerResetTimeoutMillis`  | `circuit.breaker.reset.timeout.millis`    | Time the circuit stays open before a probe (ms)               | 30000              |
| `closedThreadAuto`                  | `closed.thread.auto`                      | Close the client from a JVM shutdown hook                     | false              |

The persistent cache is written by the maintenance task, by `TranslationCache.flush()` and when the
client is closed, so always close the plugin. Prefer closing it explicitly (try-with-resources or your
container's lifecycle) over `closedThreadAuto` in managed environments such as Spring or Jakarta EE.

## Error handling

| Exception                    | Meaning                                                                            |
|------------------------------|------------------------------------------------------------------------------------|
| `IllegalArgumentException`   | Invalid argument: blank text, blank target language, batch too large               |
| `LibreTranslateException`    | Unsupported language, network failure, interruption or open circuit breaker        |
| `LibreTranslateApiException` | The API answered with an error; `getStatusCode()` returns the HTTP status          |

## Project structure

| Package                                     | Responsibility                                        |
|---------------------------------------------|-------------------------------------------------------|
| `com.java.vidigal.code`                     | `LibreTranslatePlugin`, the facade                    |
| `com.java.vidigal.code.client`              | Client, HTTP gateway, circuit breaker, metrics        |
| `com.java.vidigal.code.request`             | Request and response value objects                    |
| `com.java.vidigal.code.builder`             | Fluent request builder                                |
| `com.java.vidigal.code.language`            | Language enum and registry                            |
| `com.java.vidigal.code.exception`           | Exception hierarchy                                   |
| `com.java.vidigal.code.utilities.cache`     | Translation cache                                     |
| `com.java.vidigal.code.utilities.config`    | Configuration, endpoints and retry strategies         |
| `com.java.vidigal.code.utilities.ratelimit` | Token bucket rate limiter                             |

## Testing

```bash
mvn verify
```

The tests need no network access: they run the client against an in-process HTTP server that behaves
like LibreTranslate. A JaCoCo coverage report is written to `target/site/jacoco`.

To analyse the project with SonarQube:

```bash
mvn verify sonar:sonar -Dsonar.host.url=http://localhost:9000 -Dsonar.token=$SONAR_TOKEN
```

## Releasing

Releases are automated. Every push to `main` that changes `src/` or `pom.xml` runs the
[Release workflow](.github/workflows/release.yml), which tests the project, publishes it to Maven Central
and creates the GitHub release with generated notes.

The version is chosen automatically: the patch number of the latest release is incremented
(`2.0.1` → `2.0.2`). To release a new minor or major version, set that version in `pom.xml`; it is used
as long as it is ahead of the latest release.

The workflow needs these repository secrets: `CENTRAL_TOKEN_USERNAME` and `CENTRAL_TOKEN_PASSWORD`
(a Central Portal user token), `GPG_PRIVATE_KEY` and `GPG_PASSPHRASE` (the key that signs the artifacts,
whose public key must be on a public key server).

To upload a bundle manually instead (requires a GPG key and the Central Portal token in
`~/.m2/settings.xml` under the server id `central`), run `mvn -Prelease clean deploy` and approve it on
the Central Portal.

`LibreTranslateExample` (under `src/test`) is a runnable tour of the library against a real instance
configured through `LIBRETRANSLATE_API_URL`.

## Migrating from 1.0

- The Maven coordinates are now `io.github.vidigal-code:libretranslate-java`. The Java packages are unchanged.
- The API key is now sent to the API and is optional.
- `Translation`, `TranslationRequest` and `TranslationResponse` are records: use `text()`,
  `translations()`, `texts()` instead of `getText()`, `getTranslations()`, `getTextSegments()`.
- `LanguageRegistry.fetchFromApi(apiUrl)` no longer takes an API key (the endpoint is public).
- `Language.ALBANESE` was renamed to `Language.ALBANIAN`.
- `trackInstances` was removed: `closedThreadAuto(true)` alone registers the shutdown hook.
- `LibreTranslateClientImpl.getCache()` returns an `Optional`.
- `TranslationCache` and `TokenBucketRateLimiter` have new constructors.
- The system property for the key is `libretranslate.api.key` (`libretranslate.auth.key` is still read).

## Contributing

Contributions are welcome. Please open an issue or a pull request, include tests and keep `mvn verify` green.

## License

MIT — see [License.mit](License.mit).

## Credits

- **Creator**: Kauan Vidigal
- **Translation API**: [LibreTranslate](https://libretranslate.com/) —
  [documentation](https://libretranslate.com/docs/), [source](https://github.com/LibreTranslate/LibreTranslate)

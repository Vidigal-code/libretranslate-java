package com.java.vidigal.code.example;

import com.java.vidigal.code.LibreTranslatePlugin;
import com.java.vidigal.code.client.LibreTranslateClientImpl.MonitoringStats;
import com.java.vidigal.code.exception.LibreTranslateException;
import com.java.vidigal.code.utilities.config.LibreTranslateConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Runnable tour of the library against a real LibreTranslate instance.
 * <p>
 * The instance is read from the environment: set {@code LIBRETRANSLATE_API_URL} and, if the
 * instance requires one, {@code LIBRETRANSLATE_API_KEY} before running {@link #main(String[])}.
 * </p>
 */
public final class LibreTranslateExample {

    private static final Logger logger = LoggerFactory.getLogger(LibreTranslateExample.class);

    private LibreTranslateExample() {
    }

    public static void main(String[] args) throws LibreTranslateException {
        LibreTranslateConfig config = LibreTranslateConfig.fromProperties();

        try (LibreTranslatePlugin plugin = new LibreTranslatePlugin(config)) {
            plugin.getLanguageRegistry().fetchFromApi(config.getApiUrl()).join();

            logger.info("Single text: {}", plugin.translateText("Hello, world!", "es", "en"));
            logger.info("Detected source: {}", plugin.translateText("Bonjour le monde", "en"));
            logger.info("Batch: {}", plugin.translateBatch(List.of("Hello", "Good morning"), "pt", "en"));
            logger.info("Async: {}", plugin.translateTextAsync("Hello", "fr").thenApply(String::toUpperCase).join());

            MonitoringStats stats = plugin.getMonitoringStats();
            logger.info("Requests: {} succeeded, {} failed, {} ms on average",
                    stats.successCount(), stats.failureCount(), stats.averageLatencyMillis());
        }
    }
}

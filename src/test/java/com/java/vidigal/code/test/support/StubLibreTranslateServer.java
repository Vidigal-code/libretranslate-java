package com.java.vidigal.code.test.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * An in-process HTTP server that behaves like a LibreTranslate instance.
 * <p>
 * By default {@code /translate} answers every text with {@code "[target] text"}. Scripted
 * responses, served in order before falling back to the default, simulate failures.
 * </p>
 */
public final class StubLibreTranslateServer implements AutoCloseable {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpServer server;
    private final Queue<StubResponse> scriptedTranslateResponses = new ConcurrentLinkedQueue<>();
    private final List<JsonNode> translateRequests = new CopyOnWriteArrayList<>();
    private final AtomicInteger languagesRequestCount = new AtomicInteger();
    private volatile StubResponse languagesResponse = new StubResponse(200, "[]");
    private final CountDownLatch translateResponsesReleased = new CountDownLatch(1);
    private volatile boolean holdingTranslateResponses;

    public StubLibreTranslateServer() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/translate", this::handleTranslate);
        server.createContext("/languages", this::handleLanguages);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /**
     * Scripts the response of the next unanswered {@code /translate} call.
     */
    public StubLibreTranslateServer enqueueTranslateResponse(int status, String body) {
        scriptedTranslateResponses.add(new StubResponse(status, body));
        return this;
    }

    public void setLanguagesResponse(int status, String body) {
        languagesResponse = new StubResponse(status, body);
    }

    /**
     * Makes every {@code /translate} call hang until the server is closed, to simulate a slow API.
     */
    public void holdTranslateResponses() {
        holdingTranslateResponses = true;
    }

    public List<JsonNode> translateRequests() {
        return List.copyOf(translateRequests);
    }

    public int translateRequestCount() {
        return translateRequests.size();
    }

    public int languagesRequestCount() {
        return languagesRequestCount.get();
    }

    @Override
    public void close() {
        translateResponsesReleased.countDown();
        server.stop(0);
    }

    private void handleTranslate(HttpExchange exchange) throws IOException {
        JsonNode request = MAPPER.readTree(exchange.getRequestBody().readAllBytes());
        translateRequests.add(request);
        if (holdingTranslateResponses) {
            awaitRelease();
        }
        StubResponse scripted = scriptedTranslateResponses.poll();
        respond(exchange, scripted != null ? scripted : echo(request));
    }

    private void handleLanguages(HttpExchange exchange) throws IOException {
        languagesRequestCount.incrementAndGet();
        respond(exchange, languagesResponse);
    }

    private static StubResponse echo(JsonNode request) {
        String target = request.path("target").asText();
        boolean detect = "auto".equals(request.path("source").asText());
        ObjectNode body = MAPPER.createObjectNode();
        ArrayNode translated = body.putArray("translatedText");
        ArrayNode detected = detect ? body.putArray("detectedLanguage") : null;
        for (JsonNode text : request.path("q")) {
            translated.add("[" + target + "] " + text.asText());
            if (detected != null) {
                detected.addObject().put("confidence", 90.0).put("language", "en");
            }
        }
        return new StubResponse(200, body.toString());
    }

    private static void respond(HttpExchange exchange, StubResponse response) throws IOException {
        byte[] bytes = response.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(response.status(), bytes.length == 0 ? -1 : bytes.length);
        try (exchange) {
            if (bytes.length > 0) {
                exchange.getResponseBody().write(bytes);
            }
        }
    }

    private void awaitRelease() {
        try {
            translateResponsesReleased.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private record StubResponse(int status, String body) {
    }
}

package com.example.ecommerce.support;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.awaitility.Awaitility;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Small client for the Mailpit HTTP API.
 */
public final class Mailpit {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();
    private final String baseUrl;

    public Mailpit(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public record Message(String from, List<String> to, String subject, String text) {
    }

    public void deleteAll() {
        send(HttpRequest.newBuilder(URI.create(baseUrl + "/api/v1/messages")).DELETE().build());
    }

    /** All messages to the given address, newest first. */
    public List<Message> messagesTo(String address) {
        List<Message> result = new ArrayList<>();
        for (JsonNode summary : get("/api/v1/messages?limit=200").path("messages")) {
            JsonNode full = get("/api/v1/message/" + summary.path("ID").asString());
            List<String> to = new ArrayList<>();
            full.path("To").forEach(recipient -> to.add(recipient.path("Address").asString()));
            if (to.contains(address)) {
                result.add(new Message(full.path("From").path("Address").asString(), to,
                        full.path("Subject").asString(), full.path("Text").asString()));
            }
        }
        return result;
    }

    /** Waits up to 10 seconds until at least {@code count} messages have arrived for the address. */
    public List<Message> awaitMessagesTo(String address, int count) {
        return Awaitility.await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(100))
                .until(() -> messagesTo(address), messages -> messages.size() >= count);
    }

    private JsonNode get(String path) {
        return json.readTree(send(HttpRequest.newBuilder(URI.create(baseUrl + path)).GET().build()));
    }

    private String send(HttpRequest request) {
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("Mailpit answered " + response.statusCode());
            }
            return response.body();
        } catch (IOException e) {
            throw new IllegalStateException("Mailpit is not reachable", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}

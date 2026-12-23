package com.knowledge.app.model;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** A free model that Ollama runs on this PC, so nothing is billed and no text leaves it. */
@Component
public class LocalModel {
    /** The message is meant for the user and starts in lower case, to follow a colon. */
    public static class ModelException extends RuntimeException {
        ModelException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final RestClient http;
    private final String model;
    private final JsonMapper json;
    /** Text and pictures take turns, because a small graphics card cannot hold both models. */
    private final ReentrantLock graphicsCard = new ReentrantLock(true);
    private volatile Instant lastUsed = Instant.EPOCH;

    public LocalModel(@Value("${knowledge.model.url}") String url, @Value("${knowledge.model.name}") String model,
                      JsonMapper json) {
        this.model = model;
        this.json = json;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofMinutes(10));   // slow on a PC without a graphics card
        http = RestClient.builder().requestFactory(factory).baseUrl(url).build();
    }

    /**
     * @param schema JSON schema the answer must follow, matching the type
     * @param temperature 0 for the same answer every time, higher for more variety
     */
    public <A> A ask(String instructions, String input, Map<String, Object> schema, Class<A> type,
                     double temperature, int maxTokens) {
        graphicsCard.lock();
        try {
            JsonNode answer = http.post().uri("/api/chat").body(Map.of(
                    "model", model, "stream", false, "think", false, "format", schema,
                    // The same context size for every task, or Ollama loads the model again when it changes.
                    "options", Map.of("num_ctx", 8192, "num_predict", maxTokens, "temperature", temperature,
                            "presence_penalty", 0),
                    "messages", List.of(Map.of("role", "system", "content", instructions),
                            Map.of("role", "user", "content", input))))
                    .retrieve().body(JsonNode.class);
            return json.readValue(answer.path("message").path("content").asString(), type);
        } catch (HttpClientErrorException.NotFound e) {
            throw new ModelException("the model " + model + " is not installed in Ollama.", e);
        } catch (RestClientException e) {
            throw new ModelException("Ollama is not running on the PC, or did not answer.", e);
        } catch (JacksonException e) {
            throw new ModelException("the model's answer could not be read. Try again.", e);
        } finally {
            lastUsed = Instant.now();
            graphicsCard.unlock();
        }
    }

    public boolean idleFor(Duration time) {
        return Instant.now().isAfter(lastUsed.plus(time));
    }

    /** Runs something else that needs the graphics card, with this model out of its memory. */
    public <T> T withGraphicsCard(Supplier<T> work) {
        graphicsCard.lock();
        try {
            try {
                http.post().uri("/api/generate").body(Map.of("model", model, "keep_alive", 0)).retrieve().toBodilessEntity();
            } catch (RestClientException e) {
                // Not running, so it holds no memory either.
            }
            return work.get();
        } finally {
            graphicsCard.unlock();
        }
    }
}

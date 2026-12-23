package com.knowledge.app.model;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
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
        public ModelException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final RestClient http;
    private final String model;
    private final String embeddingModel;
    private final JsonMapper json;
    /** Text and pictures take turns, because a small graphics card cannot hold both models. */
    private final ReentrantLock graphicsCard = new ReentrantLock(true);
    private volatile Instant lastUsed = Instant.EPOCH;

    public LocalModel(@Value("${knowledge.model.url}") String url, @Value("${knowledge.model.name}") String model,
                      @Value("${knowledge.model.embedding}") String embeddingModel, JsonMapper json) {
        this.model = model;
        this.embeddingModel = embeddingModel;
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
            throw notInstalled(model, e);
        } catch (RestClientException e) {
            throw notRunning(e);
        } catch (JacksonException e) {
            throw new ModelException("the model's answer could not be read. Try again.", e);
        } finally {
            lastUsed = Instant.now();
            graphicsCard.unlock();
        }
    }

    /**
     * Hands over the answer piece by piece while it is written.
     * @param onText may throw to stop the model, for example when nobody is listening any more
     */
    public void stream(String instructions, String input, double temperature, int maxTokens, Consumer<String> onText) {
        graphicsCard.lock();
        try {
            http.post().uri("/api/chat").body(Map.of(
                    "model", model, "stream", true, "think", false,
                    "options", Map.of("num_ctx", 8192, "num_predict", maxTokens, "temperature", temperature,
                            "presence_penalty", 0),
                    "messages", List.of(Map.of("role", "system", "content", instructions),
                            Map.of("role", "user", "content", input))))
                    .exchange((request, response) -> {
                        if (response.getStatusCode() == HttpStatus.NOT_FOUND) throw notInstalled(model, null);
                        if (response.getStatusCode().isError()) throw notRunning(null);
                        try (var lines = new BufferedReader(new InputStreamReader(response.getBody(), StandardCharsets.UTF_8))) {
                            for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                                JsonNode part = json.readTree(line);
                                if (part.has("error")) throw notRunning(null);
                                String text = part.path("message").path("content").asString("");
                                if (!text.isEmpty()) onText.accept(text);
                            }
                        }
                        return null;
                    });
        } catch (RestClientException e) {
            throw notRunning(e);
        } finally {
            lastUsed = Instant.now();
            graphicsCard.unlock();
        }
    }

    /**
     * The meaning of each text as numbers of length 1, in the same order. Runs on the processor, so it needs no turn
     * on the graphics card and does not push the other model out of it.
     */
    public List<float[]> embed(List<String> texts) {
        record Answer(List<float[]> embeddings) {}
        if (texts.isEmpty()) return List.of();
        try {
            return http.post().uri("/api/embed").body(Map.of("model", embeddingModel, "input", texts,
                    "options", Map.of("num_gpu", 0))).retrieve().body(Answer.class).embeddings();
        } catch (HttpClientErrorException.NotFound e) {
            throw notInstalled(embeddingModel, e);
        } catch (RestClientException e) {
            throw notRunning(e);
        }
    }

    public String embeddingModel() {
        return embeddingModel;
    }

    /** Whether a new request would have to wait, for example for a picture. */
    public boolean busy() {
        return graphicsCard.isLocked();
    }

    private static ModelException notInstalled(String name, Exception cause) {
        return new ModelException("the model " + name + " is not installed in Ollama.", cause);
    }

    private static ModelException notRunning(Exception cause) {
        return new ModelException("Ollama is not running on the PC, or did not answer.", cause);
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

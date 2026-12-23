package com.knowledge.app.speech;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Optional: used only when the user has entered their own key. It is billed by the character and
 * receives the text it reads. Without it, the browser reads aloud for free.
 */
@Component
class ElevenLabs {
    private final String key;
    private final String voice;
    private final String model;
    private final RestClient http;

    ElevenLabs(@Value("${knowledge.speech.elevenlabs-key}") String key, @Value("${knowledge.speech.url}") String url,
               @Value("${knowledge.speech.voice}") String voice, @Value("${knowledge.speech.model}") String model) {
        this.key = key.strip();
        this.voice = voice;
        this.model = model;
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(60));
        http = RestClient.builder().requestFactory(factory).baseUrl(url).build();
    }

    boolean available() {
        return !key.isEmpty();
    }

    /** Changes whenever the same text would sound different. */
    String sound() {
        return voice + "/" + model;
    }

    /** @return an MP3 */
    byte[] speak(String text) {
        return http.post().uri("/v1/text-to-speech/{voice}?output_format=mp3_44100_64", voice)
                .header("xi-api-key", key).body(Map.of("text", text, "model_id", model))
                .retrieve().body(byte[].class);
    }
}

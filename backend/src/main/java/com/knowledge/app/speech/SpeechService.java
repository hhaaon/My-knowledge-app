package com.knowledge.app.speech;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import com.knowledge.app.account.CurrentAccount;
import com.knowledge.app.common.NotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Service
class SpeechService {
    private static final Logger log = LoggerFactory.getLogger(SpeechService.class);
    /** Longer texts are left to the free voice, so that one note cannot use up a month of credits. */
    private static final int MAX_PAID_CHARACTERS = 3000;

    private final JdbcClient db;
    private final ElevenLabs voice;
    private final Path recordings;

    SpeechService(JdbcClient db, ElevenLabs voice, @Value("${knowledge.speech.recordings}") Path recordings) {
        this.db = db;
        this.voice = voice;
        this.recordings = recordings;
    }

    boolean hasRecordedVoice() {
        return voice.available() && CurrentAccount.isOwner();   // whose key it is
    }

    /** What is read aloud, without Markdown signs and web addresses. */
    String text(String kind, long id) {
        String sql = switch (kind) {
            case "principle" -> "select title || E'.\\n\\n' || statement from principle where id = :id";
            case "expression" -> """
                    select coalesce(n.name || E'.\\n\\n', '') || e.text
                    from expression e left join person n on n.id = e.person_id where e.id = :id""";
            case "profile" -> "select summary from person_profile where person_id = :id and summary is not null";
            default -> throw new NotFoundException("Text", id);
        };
        return plain(db.sql(sql).param("id", id).query(String.class).optional()
                .orElseThrow(() -> new NotFoundException("Text", id)));
    }

    /** The recording of a text, made the first time and kept. One at a time, so that nothing is paid for twice. */
    synchronized Path recording(String kind, long id) {
        String text = text(kind, id);
        if (!hasRecordedVoice()) throw unavailable("No ElevenLabs key is set");
        Path file = recordings.resolve(hash(voice.sound() + "\n" + text) + ".mp3");
        if (Files.exists(file)) return file;
        if (text.length() > MAX_PAID_CHARACTERS) throw unavailable("This text is too long for ElevenLabs");
        try {
            byte[] audio = voice.speak(text);
            if (audio == null || audio.length == 0) throw unavailable("ElevenLabs returned nothing");
            Files.createDirectories(recordings);
            Path partial = Files.write(recordings.resolve("partial"), audio);
            return Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (RestClientException e) {
            log.warn("ElevenLabs could not read aloud: {}", e.getMessage());
            throw unavailable("ElevenLabs did not answer, or has no credits left");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String plain(String markdown) {
        return markdown
                .replaceAll("!?\\[([^\\]]*)]\\([^)]*\\)", "$1")
                .replaceAll("https?://\\S+", "")
                .replaceAll("(?m)^[ \\t]*(#{1,6}|>|[-*+])\\s+", "")
                .replaceAll("[*`]|(?<!\\w)_|_(?!\\w)", "")
                .replaceAll("([.!?])\\.(\\s|$)", "$1$2")
                .strip();
    }

    private static ResponseStatusException unavailable(String reason) {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, reason);
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

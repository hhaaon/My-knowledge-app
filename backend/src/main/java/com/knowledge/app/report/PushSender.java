package com.knowledge.app.report;

import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Notifications through the browser makers (Web Push, RFC 8030 and 8292). Messages are empty: what they show is written
 * in sw.js, so that Apple, Google, Microsoft and Mozilla learn nothing but that there is something new.
 */
@Component
class PushSender {
    private record Keys(String privateKey, String publicKey) {}
    private record Token(String text, Instant until) {}

    private static final Logger log = LoggerFactory.getLogger(PushSender.class);
    /** Who sends. Apple insists on a real address or mail; this one says nothing about the owner. */
    private static final String SENDER = "https://github.com/hhaaon/My-knowledge-app";
    private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();
    /** How long the browser maker keeps trying while the phone is off. */
    private static final Duration KEEP = Duration.ofDays(3);

    private final JdbcClient db;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    /** Apple asks not to make a new one for each message. */
    private final Map<String, Token> tokens = new ConcurrentHashMap<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("push").factory());

    PushSender(JdbcClient db) {
        this.db = db;
    }

    String publicKey() {
        return keys().publicKey();
    }

    /** In the background, because the one who sent the feedback should not wait for it. */
    void tellOwner() {
        worker.execute(() -> {
            try {
                List<String> devices = db.sql("select endpoint from push_device order by created_at, endpoint").query(String.class).list();
                for (String device : devices) send(device);
            } catch (RuntimeException e) {
                log.warn("No notification", e);
            }
        });
    }

    /** @return whether the browser maker accepted it. A device that no longer exists is forgotten. */
    boolean send(String device) {
        try {
            URI address = URI.create(device);
            HttpRequest request = HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(10))
                    .header("TTL", String.valueOf(KEEP.toSeconds()))
                    .header("Authorization", "vapid t=" + token(address.getScheme() + "://" + address.getAuthority()) + ", k=" + publicKey())
                    .POST(HttpRequest.BodyPublishers.noBody()).build();
            int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status == 404 || status == 410) db.sql("delete from push_device where endpoint = :device").param("device", device).update();
            if (status >= 300) log.warn("{} refused a notification: {}", address.getHost(), status);
            return status < 300;
        } catch (IOException e) {
            log.warn("No notification: {}", e.toString());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private String token(String audience) {
        return tokens.compute(audience, (a, old) -> {
            if (old != null && Instant.now().isBefore(old.until().minus(Duration.ofHours(1)))) return old;
            Instant until = Instant.now().plus(Duration.ofHours(12));
            String content = encode("{\"typ\":\"JWT\",\"alg\":\"ES256\"}") + "."
                    + encode("{\"aud\":\"%s\",\"exp\":%d,\"sub\":\"%s\"}".formatted(audience, until.getEpochSecond(), SENDER));
            try {
                Signature signature = Signature.getInstance("SHA256withECDSAinP1363Format");
                signature.initSign(KeyFactory.getInstance("EC").generatePrivate(
                        new PKCS8EncodedKeySpec(Base64.getUrlDecoder().decode(keys().privateKey()))));
                signature.update(content.getBytes(StandardCharsets.UTF_8));
                return new Token(content + "." + BASE64.encodeToString(signature.sign()), until);
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException(e);
            }
        }).text();
    }

    private Keys keys() {
        return db.sql("select private_key, public_key from push_key").query(Keys.class).optional().orElseGet(() -> {
            Keys made = newKeys();
            db.sql("insert into push_key (private_key, public_key) values (:private, :public) on conflict do nothing")
                    .param("private", made.privateKey()).param("public", made.publicKey()).update();
            return db.sql("select private_key, public_key from push_key").query(Keys.class).single();
        });
    }

    private static Keys newKeys() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            KeyPair pair = generator.generateKeyPair();
            var point = ((ECPublicKey) pair.getPublic()).getW();
            byte[] open = new byte[65];   // 4, then both coordinates, as browsers want it
            open[0] = 4;
            put(point.getAffineX(), open, 1);
            put(point.getAffineY(), open, 33);
            return new Keys(BASE64.encodeToString(pair.getPrivate().getEncoded()), BASE64.encodeToString(open));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** As exactly 32 bytes; BigInteger adds a zero in front or leaves some out. */
    private static void put(BigInteger number, byte[] target, int start) {
        byte[] bytes = number.toByteArray();
        int length = Math.min(32, bytes.length);
        System.arraycopy(bytes, bytes.length - length, target, start + 32 - length, length);
    }

    private static String encode(String text) {
        return BASE64.encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}

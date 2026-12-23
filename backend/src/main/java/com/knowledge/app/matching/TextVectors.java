package com.knowledge.app.matching;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.knowledge.app.model.LocalModel;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The meaning of the library's texts as numbers. Kept in the database, because making them takes minutes in a large library. */
@Component
public class TextVectors {
    private static final int BATCH = 16;

    private final JdbcClient db;
    private final LocalModel model;
    private final Map<String, float[]> cache = new ConcurrentHashMap<>();

    TextVectors(JdbcClient db, LocalModel model) {
        this.db = db;
        this.model = model;
    }

    /** Those that are ready, by text. */
    public Map<String, float[]> ready(Collection<String> texts) {
        if (cache.isEmpty()) {
            db.sql("select hash, vector from embedding where model = :model").param("model", model.embeddingModel())
                    .query((rs, row) -> Map.entry(rs.getString(1), floats((Float[]) rs.getArray(2).getArray()))).list()
                    .forEach(e -> cache.put(e.getKey(), e.getValue()));
        }
        Map<String, float[]> found = new HashMap<>();
        for (String text : texts) {
            float[] vector = cache.get(hash(text));
            if (vector != null) found.put(text, vector);
        }
        return found;
    }

    /** Makes those that are missing, at most this many. */
    public void prepare(Collection<String> texts, int limit) {
        Map<String, float[]> ready = ready(texts);
        List<String> missing = texts.stream().distinct().filter(t -> !ready.containsKey(t)).limit(limit).toList();
        for (int i = 0; i < missing.size(); i += BATCH) {
            List<String> batch = missing.subList(i, Math.min(missing.size(), i + BATCH));
            List<float[]> vectors = model.embed(batch);
            if (vectors.size() < batch.size()) return;   // tried again later
            for (int j = 0; j < batch.size(); j++) {
                String hash = hash(batch.get(j));
                db.sql("insert into embedding (model, hash, vector) values (:model, :hash, :vector) on conflict do nothing")
                        .param("model", model.embeddingModel()).param("hash", hash).param("vector", vectors.get(j)).update();
                cache.put(hash, vectors.get(j));
            }
        }
    }

    /** Removes what belongs to texts that were changed or deleted, or to another model. */
    public void keepOnly(Collection<String> texts) {
        Set<String> wanted = new HashSet<>();
        texts.forEach(t -> wanted.add(hash(t)));
        cache.keySet().stream().filter(h -> !wanted.contains(h)).toList().forEach(hash -> {
            db.sql("delete from embedding where hash = :hash").param("hash", hash).update();
            cache.remove(hash);
        });
        db.sql("delete from embedding where model <> :model").param("model", model.embeddingModel()).update();
    }

    /** From 0 for unrelated to 1 for the same. */
    public static double similarity(float[] a, float[] b) {
        double sum = 0;
        for (int i = 0; i < a.length; i++) sum += a[i] * b[i];
        return sum;
    }

    private static float[] floats(Float[] values) {
        float[] result = new float[values.length];
        for (int i = 0; i < values.length; i++) result[i] = values[i];
        return result;
    }

    private static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

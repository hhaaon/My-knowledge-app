package com.knowledge.app.matching;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.knowledge.app.account.Accounts;
import com.knowledge.app.account.CurrentAccount;
import com.knowledge.app.model.LocalModel;
import com.knowledge.app.model.LocalModel.ModelException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Finds principles by meaning and in any language: those that may help with a question, or say the same as an idea. */
@Component
public class LibrarySearch {
    public record Quote(String text, String person) {}
    /** @param labels category and tags */
    public record Idea(long id, String title, String statement, String labels, List<Quote> quotes) {
        /** What is compared with the question. A long text is judged by its beginning. */
        public List<String> texts() {
            List<String> texts = new ArrayList<>();
            texts.add(shorten(title + ". " + statement + (labels.isEmpty() ? "" : " (" + labels + ")"), 1000));
            quotes.forEach(q -> texts.add(shorten(q.text(), 1000)));
            return texts;
        }
    }
    /** @param closeness from 0 to 1, or 1 when only words could be compared */
    public record Match(Idea idea, double closeness) {}

    /** @param quote the wording that is closest, or null when that is the principle's own */
    public record Near(long id, String title, String statement, Quote quote) {}
    /**
     * @param byMeaning false when only words could be compared
     * @param waiting principles with a text that is still too new to be compared, so a better one may be missing
     */
    public record Closest(boolean byMeaning, long waiting, List<Near> principles) {}

    private static final Logger log = LoggerFactory.getLogger(LibrarySearch.class);
    /** Themes named by the model are less certain than the question itself. */
    private static final double THEME_PENALTY = 0.03;
    /** What a question waits for when many ideas are new; the background worker does the rest. */
    private static final int PREPARE_NOW = 32;

    private final JdbcClient db;
    private final Accounts accounts;
    private final LocalModel model;
    private final TextVectors vectors;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("vectors").factory());

    LibrarySearch(JdbcClient db, Accounts accounts, LocalModel model, TextVectors vectors) {
        this.accounts = accounts;
        this.db = db;
        this.model = model;
        this.vectors = vectors;
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        worker.scheduleWithFixedDelay(() -> {
            try {
                prepare();
            } catch (ModelException e) {
                log.debug("Ideas cannot be compared by meaning yet: {}", e.getMessage());
            } catch (RuntimeException e) {
                log.error("Preparing the search failed", e);   // thrown further, it would end the schedule
            }
        }, 10, 60, TimeUnit.SECONDS);
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }

    public void prepare() {
        // Of everybody at once, or one library would push out the others.
        List<String> texts = accounts.all().stream().flatMap(a -> CurrentAccount.call(a, () -> texts(all())).stream()).toList();
        vectors.keepOnly(texts);
        vectors.prepare(texts, Integer.MAX_VALUE);
    }

    /** Best first. */
    public List<Match> find(String question, Collection<String> themes) {
        List<Idea> ideas = all();
        if (ideas.isEmpty()) return List.of();
        try {
            List<String> wanted = new ArrayList<>(List.of(question, question + " " + String.join(", ", themes)));
            wanted.addAll(themes);
            List<float[]> asked = model.embed(wanted);
            vectors.prepare(texts(ideas), PREPARE_NOW);
            Map<String, float[]> ready = vectors.ready(texts(ideas));
            return ideas.stream().map(idea -> new Match(idea, closeness(idea, asked, ready)))
                    .sorted(Comparator.comparingDouble(Match::closeness).reversed()).toList();
        } catch (ModelException e) {
            log.warn("Comparing by words only: {}", e.getMessage());
            Set<String> words = Words.of(question + " " + String.join(" ", themes));
            return ideas.stream()
                    .sorted(Comparator.comparingLong((Idea i) -> Words.shared(words, String.join(" ", i.texts()))).reversed())
                    .map(idea -> new Match(idea, 1)).toList();
        }
    }

    /**
     * The principles most like an idea, best first. They are never called the same: in trials with 36 sayings the right
     * one was among the first five 23 times out of 24, but no degree of closeness told the same idea from a similar one.
     *
     * @param texts the idea in one or more wordings
     * @param except a principle to leave out, or null
     */
    public Closest closest(List<String> texts, Long except, int limit) {
        List<Idea> ideas = all().stream().filter(i -> except == null || i.id() != except).toList();
        if (ideas.isEmpty() || texts.isEmpty()) return new Closest(true, 0, List.of());
        record Scored(Idea idea, int text, double score) {}
        List<Scored> scored = new ArrayList<>();
        boolean byMeaning = true;
        long waiting = 0;
        try {
            List<float[]> asked = model.embed(texts.stream().map(t -> shorten(t, 1000)).toList());
            vectors.prepare(texts(ideas), PREPARE_NOW);
            Map<String, float[]> ready = vectors.ready(texts(ideas));
            waiting = ideas.stream().filter(idea -> !ready.keySet().containsAll(idea.texts())).count();
            for (Idea idea : ideas) {
                for (int i = 0; i < idea.texts().size(); i++) {
                    float[] vector = ready.get(idea.texts().get(i));
                    if (vector == null) continue;
                    double best = asked.stream().mapToDouble(a -> TextVectors.similarity(vector, a)).max().orElse(0);
                    scored.add(new Scored(idea, i, best));
                }
            }
        } catch (ModelException e) {
            log.warn("Comparing by words only: {}", e.getMessage());
            byMeaning = false;
            Set<String> asked = Words.of(String.join(" ", texts));
            Map<String, Integer> uses = new HashMap<>();
            ideas.forEach(idea -> Words.of(String.join(" ", idea.texts())).forEach(w -> uses.merge(w, 1, Integer::sum)));
            for (Idea idea : ideas) {
                for (int i = 0; i < idea.texts().size(); i++) {
                    // A word found in many principles says little about any of them.
                    double score = Words.of(idea.texts().get(i)).stream().filter(asked::contains)
                            .mapToDouble(w -> 1.0 / uses.get(w)).sum();
                    if (score > 0) scored.add(new Scored(idea, i, score));
                }
            }
        }
        Map<Long, Scored> best = new LinkedHashMap<>();
        scored.stream().sorted(Comparator.comparingDouble(Scored::score).reversed())
                .forEach(s -> best.putIfAbsent(s.idea().id(), s));
        return new Closest(byMeaning, waiting, best.values().stream().limit(limit).map(s -> new Near(s.idea().id(), s.idea().title(),
                s.idea().statement(), s.text() == 0 ? null : s.idea().quotes().get(s.text() - 1))).toList());
    }

    /** The best of its statement and all its quotes counts, so new quotes make an idea easier to find. */
    private static double closeness(Idea idea, List<float[]> asked, Map<String, float[]> ready) {
        double best = 0;
        for (String text : idea.texts()) {
            float[] vector = ready.get(text);
            if (vector == null) continue;
            for (int i = 0; i < asked.size(); i++) {
                best = Math.max(best, TextVectors.similarity(vector, asked.get(i)) - (i < 2 ? 0 : THEME_PENALTY));
            }
        }
        return best;
    }

    private static List<String> texts(List<Idea> ideas) {
        return ideas.stream().flatMap(i -> i.texts().stream()).toList();
    }

    private List<Idea> all() {
        Map<Long, Idea> ideas = new LinkedHashMap<>();
        db.sql("""
                select p.id, p.title, p.statement, concat_ws(', ', c.name,
                       (select string_agg(t.name, ', ' order by t.name) from principle_tag pt join tag t on t.id = pt.tag_id
                        where pt.principle_id = p.id)) as labels
                from principle p left join category c on c.id = p.category_id order by p.id""")
                .query((rs, row) -> new Idea(rs.getLong("id"), rs.getString("title"), rs.getString("statement"),
                        rs.getString("labels"), new ArrayList<>())).list().forEach(i -> ideas.put(i.id(), i));
        db.sql("select e.principle_id, e.text, p.name from expression e left join person p on p.id = e.person_id order by e.id")
                .query(rs -> {
                    Idea idea = ideas.get(rs.getLong(1));
                    if (idea != null) idea.quotes().add(new Quote(rs.getString(2), rs.getString(3)));
                });
        return List.copyOf(ideas.values());
    }

    public static String shorten(String text, int length) {
        String line = text.replaceAll("\\s+", " ").strip();
        return line.length() <= length ? line : line.substring(0, length) + "…";
    }
}

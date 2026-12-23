package com.knowledge.app.advice;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.knowledge.app.account.Accounts;
import com.knowledge.app.account.CurrentAccount;
import com.knowledge.app.matching.TextVectors;
import com.knowledge.app.model.LocalModel;
import com.knowledge.app.model.LocalModel.ModelException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Finds the principles that may help with a question, by meaning and in any language. */
@Component
class LibrarySearch {
    record Quote(String text, String person) {}
    /** @param labels category and tags */
    record Idea(long id, String title, String statement, String labels, List<Quote> quotes) {
        /** What is compared with the question. A long text is judged by its beginning. */
        List<String> texts() {
            List<String> texts = new ArrayList<>();
            texts.add(shorten(title + ". " + statement + (labels.isEmpty() ? "" : " (" + labels + ")"), 1000));
            quotes.forEach(q -> texts.add(shorten(q.text(), 1000)));
            return texts;
        }
    }
    /** @param closeness from 0 to 1, or 1 when only words could be compared */
    record Match(Idea idea, double closeness) {}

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

    void prepare() {
        // Of everybody at once, or one library would push out the others.
        List<String> texts = accounts.all().stream().flatMap(a -> CurrentAccount.call(a, () -> texts(all())).stream()).toList();
        vectors.keepOnly(texts);
        vectors.prepare(texts, Integer.MAX_VALUE);
    }

    /** Best first. */
    List<Match> find(String question, Collection<String> themes) {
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

    static String shorten(String text, int length) {
        String line = text.replaceAll("\\s+", " ").strip();
        return line.length() <= length ? line : line.substring(0, length) + "…";
    }
}

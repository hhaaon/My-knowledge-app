package com.knowledge.app.picture;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import com.knowledge.app.account.Accounts;
import com.knowledge.app.account.CurrentAccount;
import com.knowledge.app.account.CurrentAccount.Account;
import com.knowledge.app.common.NotFoundException;
import com.knowledge.app.model.LocalModel;
import com.knowledge.app.model.LocalModel.ModelException;
import com.knowledge.app.picture.PictureEngine.PictureException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Draws one picture at a time in the background: first those the user asked for, then principles that never had one.
 * What is waiting is kept in the database, so closing the app loses nothing.
 */
@Service
class PictureService {
    /** @param version changes with every new picture; null without one */
    record Picture(long principleId, String status, Long version, String error) {}
    record Overview(boolean available, Long drawing, List<Picture> pictures) {}
    private record Drawing(long account, long principle) {}
    private record Idea(long id, String title, String statement) {}

    private static final Logger log = LoggerFactory.getLogger(PictureService.class);
    /** So that pictures nobody is waiting for do not slow down someone using the text model. */
    private static final Duration IDLE = Duration.ofSeconds(60);
    /** A new principle is often still being changed. */
    private static final int SETTLE_SECONDS = 20;
    private static final Duration PAUSE_AFTER_FAILURE = Duration.ofMinutes(10);

    private final JdbcClient db;
    private final Accounts accounts;
    private final PictureEngine engine;
    private final SceneWriter scenes;
    private final LocalModel model;
    private final boolean automatic;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("pictures").factory());
    private volatile Drawing drawing;
    private int turn;
    private volatile Instant pausedUntil = Instant.EPOCH;

    PictureService(JdbcClient db, Accounts accounts, PictureEngine engine, SceneWriter scenes, LocalModel model,
                   @Value("${knowledge.pictures.automatic}") boolean automatic) {
        this.db = db;
        this.accounts = accounts;
        this.engine = engine;
        this.scenes = scenes;
        this.model = model;
        this.automatic = automatic;
    }

    Overview overview() {
        Drawing now = drawing;
        return new Overview(engine.installed(), now != null && now.account() == CurrentAccount.get().id() ? now.principle() : null, db.sql("""
                select principle_id, status, error,
                       case when jpeg is not null then (extract(epoch from updated_at) * 1000)::bigint end as version
                from principle_picture order by principle_id""").query(Picture.class).list());
    }

    byte[] jpeg(long principleId) {
        return db.sql("select jpeg from principle_picture where principle_id = :id and jpeg is not null")
                .param("id", principleId).query(byte[].class).optional()
                .orElseThrow(() -> new NotFoundException("Picture", principleId));
    }

    /** Keeps the present picture until the new one is ready. */
    void request(long principleId) {
        if (!engine.installed()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Pictures are not set up on the PC yet. See \"Pictures\" in docs/guide.md.");
        }
        int found = db.sql("""
                insert into principle_picture (principle_id, status) select id, 'WAITING' from principle where id = :id
                on conflict (principle_id) do update set status = 'WAITING', error = null""")
                .param("id", principleId).update();
        if (found == 0) throw new NotFoundException("Principle", principleId);
    }

    /** Remembered, so that no other picture is drawn by itself. */
    void remove(long principleId) {
        db.sql("""
                update principle_picture set status = 'REMOVED', jpeg = null, scene = null, error = null, updated_at = now()
                where principle_id = :id""").param("id", principleId).update();
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        worker.scheduleWithFixedDelay(() -> {
            try {
                drawNext();
            } catch (RuntimeException e) {
                log.error("Pictures failed", e);   // thrown further, it would end the schedule
            }
        }, 3, 3, TimeUnit.SECONDS);
    }

    synchronized void drawNext() {
        if (!engine.installed()) return;
        List<Account> inTurn = accounts.all();
        Collections.rotate(inTurn, turn++);   // so that nobody waits behind all pictures of another
        for (Account account : inTurn) {
            if (CurrentAccount.call(account, this::drawAsked)) return;
        }
        if (!automatic) return;
        for (Account account : inTurn) {
            if (Instant.now().isBefore(pausedUntil) || !model.idleFor(IDLE)) return;
            if (CurrentAccount.call(account, this::drawMissing)) return;
        }
    }

    private boolean drawAsked() {
        Optional<Idea> asked = db.sql("""
                select p.id, p.title, p.statement from principle p join principle_picture i on i.principle_id = p.id
                where i.status = 'WAITING' order by i.updated_at limit 1""").query(Idea.class).optional();
        asked.ifPresent(idea -> draw(idea, true));
        return asked.isPresent();
    }

    private boolean drawMissing() {
        Optional<Idea> missing = db.sql("""
                select p.id, p.title, p.statement from principle p
                where p.updated_at < now() - make_interval(secs => :settle)
                  and not exists (select from principle_picture i where i.principle_id = p.id)
                order by p.id desc limit 1""").param("settle", SETTLE_SECONDS).query(Idea.class).optional();
        missing.ifPresent(idea -> draw(idea, false));
        return missing.isPresent();
    }

    private void draw(Idea idea, boolean asked) {
        drawing = new Drawing(CurrentAccount.get().id(), idea.id());
        try {
            String scene = scenes.scene(idea.title(), idea.statement());
            byte[] jpeg = model.withGraphicsCard(() -> engine.draw(scene));
            // Not if it was removed or its principle deleted in the meantime.
            db.sql("""
                    insert into principle_picture (principle_id, status, scene, jpeg)
                    select id, 'DONE', :scene, :jpeg from principle where id = :id
                    on conflict (principle_id) do update
                    set status = 'DONE', scene = excluded.scene, jpeg = excluded.jpeg, error = null, updated_at = now()
                    where principle_picture.status = 'WAITING'""")
                    .param("scene", scene).param("jpeg", jpeg).param("id", idea.id()).update();
        } catch (ModelException e) {
            // Usually Ollama is only not running: try again later, unless somebody is waiting for this one.
            pausedUntil = Instant.now().plus(PAUSE_AFTER_FAILURE);
            if (asked) fail(idea.id(), "No picture: " + e.getMessage());
        } catch (PictureException e) {
            log.warn("No picture for principle {}: {}", idea.id(), e.getMessage(), e.getCause());
            pausedUntil = Instant.now().plus(PAUSE_AFTER_FAILURE);
            fail(idea.id(), e.getMessage());
        } finally {
            drawing = null;
        }
    }

    private void fail(long id, String error) {
        db.sql("""
                insert into principle_picture (principle_id, status, error) select id, 'FAILED', :error from principle where id = :id
                on conflict (principle_id) do update set status = 'FAILED', error = excluded.error
                where principle_picture.status = 'WAITING'""").param("id", id).param("error", error).update();
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }
}

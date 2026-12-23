package com.knowledge.app.daily;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;

import com.knowledge.app.daily.WikiquoteOfTheDay.Quote;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A quote to read each day: one of the user's own, or one from Wikiquote. */
@RestController
@RequestMapping("/api/daily")
class DailyController {
    record Own(long expressionId, String text, Long personId, String person, long principleId, String principle) {}
    /**
     * @param clientId the same for the same quote, so that it is captured only once
     * @param saved    whether it has been captured before
     */
    record World(String text, String person, String url, UUID clientId, boolean saved) {}

    private final JdbcClient db;
    private final WikiquoteOfTheDay wikiquote;

    DailyController(JdbcClient db, WikiquoteOfTheDay wikiquote) {
        this.db = db;
        this.wikiquote = wikiquote;
    }

    /** Empty (204) while the library has no quotes. */
    @GetMapping
    ResponseEntity<Own> own() {
        LocalDate today = LocalDate.now();
        db.sql("""
                insert into daily_quote (day, expression_id)
                select :day, e.id from expression e left join daily_quote d on d.expression_id = e.id
                where not exists (select from daily_quote where day = :day)
                group by e.id order by max(d.day) nulls first, random() limit 1
                on conflict (day) do nothing""").param("day", today).update();
        return db.sql("""
                select e.id as expression_id, e.text, n.id as person_id, n.name as person,
                       p.id as principle_id, p.title as principle
                from daily_quote d join expression e on e.id = d.expression_id
                join principle p on p.id = e.principle_id left join person n on n.id = e.person_id
                where d.day = :day""").param("day", today).query(Own.class).optional()
                .map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/world")
    World world() {
        Quote quote = wikiquote.on(LocalDate.now());
        UUID id = UUID.nameUUIDFromBytes((quote.person() + "\n" + quote.text()).getBytes(StandardCharsets.UTF_8));
        boolean saved = db.sql("select exists (select from inbox_item where client_id = :id)").param("id", id)
                .query(Boolean.class).single();
        return new World(quote.text(), quote.person(), quote.url(), id, saved);
    }
}

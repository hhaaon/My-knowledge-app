package com.knowledge.app.principle;

import com.knowledge.app.common.NotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Turns two principles that say the same into one, without losing any text. Only ever asked for by the user. */
@Service
class PrincipleMerger {
    private record Old(String title, String statement) {
        String text() {
            return statement.isBlank() ? title : title + "\n\n" + statement;
        }
    }

    private final JdbcClient db;

    PrincipleMerger(JdbcClient db) {
        this.db = db;
    }

    /** Moves everything from the one that goes to the one that stays, which keeps its own title, statement and category. */
    @Transactional
    void merge(long keep, long gone) {
        if (keep == gone) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose two different principles");
        // Always in the same order, so that two merges at once cannot wait for each other.
        Old first = lock(Math.min(keep, gone));
        Old second = lock(Math.max(keep, gone));
        Old kept = keep < gone ? first : second;
        Old old = keep < gone ? second : first;
        String reason = db.sql("select note from principle_connection where a_id = :a and b_id = :b")
                .param("a", Math.min(keep, gone)).param("b", Math.max(keep, gone))
                .query(String.class).optional().orElse("");

        change("update expression set principle_id = :keep where principle_id = :gone", keep, gone);
        if (!old.equals(kept) || !reason.isBlank()) {
            db.sql("""
                    insert into expression (principle_id, text, comment, created_at)
                    select :keep, :text, :comment, created_at from principle where id = :gone""")
                    .param("keep", keep).param("gone", gone).param("text", old.text())
                    .param("comment", "From a principle that was merged into this one."
                            + (reason.isBlank() ? "" : " The two were connected: " + reason)).update();
        }
        change("""
                insert into principle_tag (principle_id, tag_id) select :keep, tag_id from principle_tag
                where principle_id = :gone on conflict do nothing""", keep, gone);
        // Where both were connected to the same principle, both reasons are kept.
        change("""
                insert into principle_connection (a_id, b_id, note, created_at)
                select least(:keep, other), greatest(:keep, other), note, created_at from (
                    select case when a_id = :gone then b_id else a_id end as other, note, created_at
                    from principle_connection where a_id = :gone or b_id = :gone) c
                where other <> :keep
                on conflict (a_id, b_id) do update set note = case
                    when excluded.note in ('', principle_connection.note) then principle_connection.note
                    when principle_connection.note = '' then excluded.note
                    else principle_connection.note || chr(10) || excluded.note end""", keep, gone);
        change("""
                update principle_picture set principle_id = :keep where principle_id = :gone and status = 'DONE'
                and not exists (select from principle_picture where principle_id = :keep)""", keep, gone);
        change("""
                update principle p set updated_at = now(), category_id = coalesce(p.category_id, g.category_id)
                from principle g where p.id = :keep and g.id = :gone""", keep, gone);
        db.sql("delete from principle where id = :gone").param("gone", gone).update();
    }

    /** Nothing can be filed under a locked principle, so nothing can be added to one that is about to go. */
    private Old lock(long id) {
        return db.sql("select title, statement from principle where id = :id for update").param("id", id)
                .query(Old.class).optional().orElseThrow(() -> new NotFoundException("Principle", id));
    }

    private void change(String sql, long keep, long gone) {
        db.sql(sql).param("keep", keep).param("gone", gone).update();
    }
}

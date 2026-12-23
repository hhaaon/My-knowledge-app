package com.knowledge.app.connection;

import java.util.List;

import com.knowledge.app.common.Text;
import com.knowledge.app.principle.PrincipleService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Connections between principles, made only by the user. The order of the two ids does not matter. */
@RestController
@RequestMapping("/api/connections")
class ConnectionController {
    record Connection(long a, long b, String note) {}
    record NoteInput(String note) {}

    private final JdbcClient db;
    private final PrincipleService principles;

    ConnectionController(JdbcClient db, PrincipleService principles) {
        this.db = db;
        this.principles = principles;
    }

    @GetMapping
    List<Connection> all() {
        return db.sql("select a_id as a, b_id as b, note from principle_connection order by created_at, a_id, b_id")
                .query(Connection.class).list();
    }

    /** Connects two principles, or changes the note of an existing connection. */
    @PutMapping("/{a}/{b}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void save(@PathVariable long a, @PathVariable long b, @RequestBody NoteInput input) {
        if (a == b) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A principle cannot be connected to itself");
        principles.find(a);
        principles.find(b);
        db.sql("""
                insert into principle_connection (a_id, b_id, note) values (:a, :b, :note)
                on conflict (a_id, b_id) do update set note = excluded.note""")
                .param("a", Math.min(a, b)).param("b", Math.max(a, b))
                .param("note", Text.nullToEmpty(input.note())).update();
    }

    @DeleteMapping("/{a}/{b}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long a, @PathVariable long b) {
        db.sql("delete from principle_connection where a_id = :a and b_id = :b")
                .param("a", Math.min(a, b)).param("b", Math.max(a, b)).update();
    }
}

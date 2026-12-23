package com.knowledge.app.suggestion;

import java.util.List;

import com.knowledge.app.common.NotFoundException;
import com.knowledge.app.model.LocalModel.ModelException;
import com.knowledge.app.suggestion.ConnectionFinder.Found;
import com.knowledge.app.suggestion.ConnectionFinder.Idea;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class ConnectionSuggestionController {
    private final JdbcClient db;
    private final ConnectionFinder finder;

    ConnectionSuggestionController(JdbcClient db, ConnectionFinder finder) {
        this.db = db;
        this.finder = finder;
    }

    /** Only suggests; nothing is saved. In a large library each request looks at another random part. */
    @PostMapping("/api/principles/{id}/connection-suggestions")
    List<Found> suggest(@PathVariable long id) {
        Idea idea = db.sql("select id, title, statement from principle where id = :id").param("id", id)
                .query(Idea.class).optional().orElseThrow(() -> new NotFoundException("Principle", id));
        List<Idea> others = db.sql("""
                select id, title, statement from principle p where id <> :id and not exists (
                    select 1 from principle_connection where (a_id = :id and b_id = p.id) or (b_id = :id and a_id = p.id))
                order by random() limit 60""").param("id", id).query(Idea.class).list();
        try {
            return finder.find(idea, others);
        } catch (ModelException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No suggestions: " + e.getMessage() + " You can still connect ideas yourself.", e);
        }
    }
}

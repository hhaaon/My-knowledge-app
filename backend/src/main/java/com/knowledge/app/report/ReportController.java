package com.knowledge.app.report;

import com.knowledge.app.account.CurrentAccount;
import com.knowledge.app.common.NotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Bad AI results, errors in the app and suggestions for it. Everybody can send them; only the owner reads them. */
@RestController
@RequestMapping("/api/reports")
class ReportController {
    enum Kind { ANSWER, WORDING, CONNECTIONS, PICTURE, KEY_POINTS, DOCUMENT_IDEA, PROBLEM, SUGGESTION }
    /**
     * @param content what the model wrote; for a problem, where it happened
     * @param comment what the person says about it
     */
    record ReportInput(@NotNull Kind kind, @NotNull @Size(max = 20_000) String content, @NotNull @Size(max = 5000) String comment) {
        boolean isEmpty() {
            return (kind == Kind.PROBLEM || kind == Kind.SUGGESTION ? comment : content).isBlank();
        }
    }
    /** @param person who sent it */
    record Report(long id, String person, Kind kind, String content, String comment, Instant createdAt) {}

    private final JdbcClient db;
    private final PushSender push;

    ReportController(JdbcClient db, PushSender push) {
        this.push = push;
        this.db = db;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    void add(@Valid @RequestBody ReportInput input) {
        if (input.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Write something first");
        db.sql("insert into report (account_id, kind, content, comment) values (:account, :kind, :content, :comment)")
                .param("account", CurrentAccount.get().id()).param("kind", input.kind().name())
                .param("content", input.content()).param("comment", input.comment().strip()).update();
        push.tellOwner();
    }

    @GetMapping
    List<Report> list() {
        onlyOwner();
        return db.sql("""
                select r.id, a.name as person, r.kind, r.content, r.comment, r.created_at
                from report r join account a on a.id = r.account_id order by r.id desc limit 200""").query(Report.class).list();
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long id) {
        onlyOwner();
        if (db.sql("delete from report where id = :id").param("id", id).update() == 0) throw new NotFoundException("Report", id);
    }

    static void onlyOwner() {
        if (!CurrentAccount.isOwner()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the owner of the PC can do this");
    }
}

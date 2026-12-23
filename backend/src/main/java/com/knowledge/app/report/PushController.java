package com.knowledge.app.report;

import com.knowledge.app.account.CurrentAccount;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Which of the owner's devices are told about new feedback. */
@RestController
@RequestMapping("/api/notifications")
class PushController {
    record Device(@NotNull @Size(max = 2000) @Pattern(regexp = "https://[^\\s/]+/\\S+", message = "is not valid") String endpoint) {}
    /** @param key which browsers need to accept messages from this app */
    record Notifications(String key, List<String> devices) {}

    private final JdbcClient db;
    private final PushSender sender;

    PushController(JdbcClient db, PushSender sender) {
        this.db = db;
        this.sender = sender;
    }

    @GetMapping
    Notifications get() {
        ReportController.onlyOwner();
        return new Notifications(sender.publicKey(), db.sql("select endpoint from push_device order by created_at").query(String.class).list());
    }

    /** Sends a first one at once, so that the owner sees that it works. */
    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void add(@Valid @RequestBody Device device) {
        ReportController.onlyOwner();
        if (!sender.send(device.endpoint())) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The test notification could not be sent. Check the PC's internet connection and try again.");
        }
        db.sql("insert into push_device (endpoint, account_id) values (:endpoint, :account) on conflict (endpoint) do nothing")
                .param("endpoint", device.endpoint()).param("account", CurrentAccount.get().id()).update();
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@Valid @RequestBody Device device) {
        ReportController.onlyOwner();
        db.sql("delete from push_device where endpoint = :endpoint").param("endpoint", device.endpoint()).update();
    }
}

package com.knowledge.app.advice;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

import com.knowledge.app.account.CurrentAccount;
import com.knowledge.app.account.CurrentAccount.Account;
import com.knowledge.app.advice.Adviser.Event;
import com.knowledge.app.advice.Adviser.Exchange;
import com.knowledge.app.model.LocalModel.ModelException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import tools.jackson.databind.json.JsonMapper;

@RestController
class AdviceController {
    record Asked(@NotBlank @Size(max = 2000) String question, @NotNull @Size(max = 50) List<@Valid Earlier> earlier,
                 boolean internet) {}
    record Earlier(@NotNull String question, @NotNull String answer) {}

    private static final Logger log = LoggerFactory.getLogger(AdviceController.class);

    private final Adviser adviser;
    private final JsonMapper json;

    AdviceController(Adviser adviser, JsonMapper json) {
        this.adviser = adviser;
        this.json = json;
    }

    /** One JSON object per line, sent as soon as there is something to show. The page sends along what was said before. */
    @PostMapping("/api/advice")
    ResponseEntity<StreamingResponseBody> ask(@Valid @RequestBody Asked asked) {
        List<Exchange> earlier = asked.earlier().stream().map(e -> new Exchange(e.question(), e.answer())).toList();
        Account account = CurrentAccount.get();   // the answer is written in another thread
        StreamingResponseBody body = out -> CurrentAccount.run(account, () -> {
            Consumer<Event> send = event -> {
                try {
                    out.write((json.writeValueAsString(event) + "\n").getBytes(StandardCharsets.UTF_8));
                    out.flush();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);   // the page was closed, so the model can stop
                }
            };
            try {
                adviser.answer(asked.question().strip(), earlier, asked.internet(), send);
                send.accept(Event.of("done", null));
            } catch (UncheckedIOException e) {
                log.debug("Nobody is waiting for the answer any more");
            } catch (ModelException e) {
                send.accept(Event.of("error", "No answer: " + e.getMessage()));
            } catch (RuntimeException e) {
                log.error("Answering failed", e);
                send.accept(Event.of("error", "No answer: something went wrong on the PC. Try again."));
            }
        });
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_NDJSON).cacheControl(CacheControl.noStore()).body(body);
    }
}

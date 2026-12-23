package com.knowledge.app.inbox;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.knowledge.app.common.NotFoundException;
import com.knowledge.app.common.Text;
import com.knowledge.app.expression.ExpressionInput;
import com.knowledge.app.expression.ExpressionService;
import com.knowledge.app.principle.Principle;
import com.knowledge.app.principle.PrincipleInput;
import com.knowledge.app.principle.PrincipleService;
import com.knowledge.app.source.SourceData;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/inbox")
@Transactional
class InboxController {
    private static final int PREVIEW = 300;

    /** A link alone is enough, which is what sharing from a phone sends. */
    record CaptureInput(String text,
                        @Pattern(regexp = Text.WEB_URL, message = Text.WEB_URL_MESSAGE) String url,
                        String person, UUID clientId, String comment, @Valid SourceData source, String locator,
                        @Valid Proposal principle) {}
    /** A principle the sending app proposes. The user still decides when filing. */
    record Proposal(@NotBlank String title, String statement) {}
    record StatusInput(@NotNull InboxStatus status) {}
    /** Exactly one of principleId and newPrinciple is given. No markDone means the item stays open. */
    record FileInput(Long principleId, @Valid PrincipleInput newPrinciple, @NotNull @Valid ExpressionInput expression,
                     Boolean markDone) {}
    record Filed(Long principleId, String title) {}
    record ItemView(Long id, String text, String url, String person, InboxStatus status, String originPath,
                    Instant createdAt, String comment, SourceData source, String locator, Proposal principle) {}

    private final InboxRepository inbox;
    private final PrincipleService principles;
    private final ExpressionService expressions;

    InboxController(InboxRepository inbox, PrincipleService principles, ExpressionService expressions) {
        this.inbox = inbox;
        this.principles = principles;
        this.expressions = expressions;
    }

    /** Long texts are shortened; get the item for all of it. */
    @GetMapping
    List<ItemView> list(@RequestParam(defaultValue = "OPEN") InboxStatus status) {
        return inbox.findByStatusOrderByIdDesc(status).stream().map(i -> view(i, shorten(i.getText()))).toList();
    }

    @GetMapping("/{id}")
    ItemView get(@PathVariable Long id) {
        InboxItem item = find(id);
        return view(item, item.getText());
    }

    /** Sending the same clientId again returns the item already stored. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ItemView capture(@Valid @RequestBody CaptureInput input) {
        String url = Text.blankToNull(input.url());
        String text = Text.blankToNull(input.text()) == null ? url : input.text().strip();
        if (text == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter some text or a link");
        // A pasted link on its own is also the source.
        String link = url == null && text.matches("(?i)https?://\\S+") ? text : url;
        InboxItem item = (input.clientId() == null ? Optional.<InboxItem>empty() : inbox.findByClientId(input.clientId()))
                .orElseGet(() -> {
                    var created = new InboxItem(text, link, Text.blankToNull(input.person()), input.clientId());
                    Proposal idea = input.principle();
                    created.describe(Text.blankToNull(input.comment()), input.source(), Text.blankToNull(input.locator()),
                            idea == null ? null : idea.title().strip(), idea == null ? null : Text.nullToEmpty(idea.statement()));
                    return inbox.save(created);
                });
        return view(item, item.getText());
    }

    @PutMapping("/{id}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setStatus(@PathVariable Long id, @Valid @RequestBody StatusInput input) {
        find(id).setStatus(input.status());
    }

    /** Can be called several times for one item, because a note may hold several ideas. */
    @PostMapping("/{id}/file")
    Filed file(@PathVariable Long id, @Valid @RequestBody FileInput input) {
        if ((input.principleId() == null) == (input.newPrinciple() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Choose an existing principle or describe a new one");
        }
        InboxItem item = find(id);
        Principle principle = input.principleId() != null
                ? principles.find(input.principleId())
                : principles.create(input.newPrinciple());
        expressions.add(principle, input.expression(), item);
        if (Boolean.TRUE.equals(input.markDone())) item.setStatus(InboxStatus.DONE);
        return new Filed(principle.getId(), principle.getTitle());
    }

    private InboxItem find(Long id) {
        return inbox.findById(id).orElseThrow(() -> new NotFoundException("Inbox item", id));
    }

    private static String shorten(String text) {
        return text.length() <= PREVIEW ? text : text.substring(0, PREVIEW) + "…";
    }

    private static ItemView view(InboxItem i, String text) {
        return new ItemView(i.getId(), text, i.getUrl(), i.getPersonName(), i.getStatus(), i.getOriginPath(),
                i.getCreatedAt(), i.getComment(), i.getSource(), i.getLocator(),
                i.getPrincipleTitle() == null ? null : new Proposal(i.getPrincipleTitle(), i.getPrincipleStatement()));
    }
}

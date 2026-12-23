package com.knowledge.app.document;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import com.knowledge.app.document.DocumentReader.UnreadableException;
import com.knowledge.app.document.DocumentService.Detail;
import com.knowledge.app.document.DocumentService.Overview;
import com.knowledge.app.document.Section.Surroundings;
import com.knowledge.app.source.SourceType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/documents")
class DocumentController {
    record Added(long id) {}
    record DescribeInput(@NotBlank String title, String author, @NotNull SourceType type) {}
    record KeepInput(@NotNull List<@NotNull Long> ideas) {}
    record Kept(int count) {}
    /** @param chapters their numbers, or null for the whole document */
    record ReadInput(@Size(min = 1) List<@NotNull Integer> chapters) {}

    /** Our own, see add(). */
    static final String FILE = "application/x-document";

    private final DocumentService service;

    DocumentController(DocumentService service) {
        this.service = service;
    }

    @GetMapping
    List<Overview> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    Detail get(@PathVariable long id) {
        return service.get(id);
    }

    /** For checking an idea against the document. */
    @GetMapping("/{id}/ideas/{idea}/text")
    Surroundings surroundings(@PathVariable long id, @PathVariable long idea) {
        return service.surroundings(id, idea);
    }

    /**
     * The file is the body itself, under a type of our own. Browsers let any website send forms, and bodies without a type,
     * to this address, but not this type, and the app has no login to stop them. Spring takes a missing type for
     * octet-stream, so that one would not do.
     */
    @PostMapping(consumes = FILE)
    @ResponseStatus(HttpStatus.CREATED)
    Added add(@RequestParam String name, InputStream file) throws IOException {
        try {
            return new Added(service.add(file, name));
        } catch (UnreadableException e) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, e.getMessage(), e);
        }
    }

    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void describe(@PathVariable long id, @Valid @RequestBody DescribeInput input) {
        service.describe(id, input.title(), input.author(), input.type());
    }

    @PostMapping("/{id}/inbox")
    Kept keep(@PathVariable long id, @Valid @RequestBody KeepInput input) {
        return new Kept(service.keep(id, input.ideas()));
    }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void read(@PathVariable long id, @Valid @RequestBody ReadInput input) {
        service.choose(id, input.chapters());
    }

    @PostMapping("/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void retry(@PathVariable long id) {
        service.retry(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long id) {
        service.delete(id);
    }
}

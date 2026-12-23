package com.knowledge.app.matching;

import java.util.List;

import com.knowledge.app.matching.LibrarySearch.Closest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Shows what the library already holds about an idea. Only suggests; the user decides whether it is the same. */
@RestController
class MatchController {
    /**
     * @param texts the idea in one or a few wordings, such as a quote and a proposed title
     * @param except a principle to leave out, or null
     */
    record Input(List<String> texts, Long except) {}

    private static final int MOST_TEXTS = 5;
    private static final int SHOWN = 5;

    private final LibrarySearch library;

    MatchController(LibrarySearch library) {
        this.library = library;
    }

    @PostMapping("/api/matches")
    Closest closest(@RequestBody Input input) {
        if (input.texts() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Give the text of an idea");
        List<String> texts = input.texts().stream().filter(t -> t != null && !t.isBlank()).limit(MOST_TEXTS).toList();
        return library.closest(texts, input.except(), SHOWN);
    }
}

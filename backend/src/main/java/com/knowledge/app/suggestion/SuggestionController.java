package com.knowledge.app.suggestion;

import java.util.List;

import com.knowledge.app.model.LocalModel.ModelException;
import com.knowledge.app.suggestion.PrincipleFiler.Filed;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class SuggestionController {
    record SuggestionInput(@NotBlank String text, Boolean varied) {}

    private final PrincipleWriter writer;
    private final PrincipleFiler filer;

    SuggestionController(PrincipleWriter writer, PrincipleFiler filer) {
        this.writer = writer;
        this.filer = filer;
    }

    @PostMapping("/api/suggestions")
    List<Filed> suggest(@Valid @RequestBody SuggestionInput input) {
        try {
            return filer.file(writer.suggest(input.text(), Boolean.TRUE.equals(input.varied())));
        } catch (ModelException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No suggestions: " + e.getMessage() + " You can still write it yourself.", e);
        }
    }
}

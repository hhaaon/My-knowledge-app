package com.knowledge.app.research;

import java.time.Instant;
import java.util.List;

import com.knowledge.app.research.PersonResearcher.Candidate;
import com.knowledge.app.research.PersonResearcher.ResearchException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/people/{personId}/profile")
class ResearchController {
    record ResearchInput(@NotBlank @Size(max = 300) String title) {}
    record ProfileView(ResearchStatus status, String summary, String error, Instant updatedAt) {}

    private final ResearchService service;
    private final ProfileRepository profiles;

    ResearchController(ResearchService service, ProfileRepository profiles) {
        this.service = service;
        this.profiles = profiles;
    }

    @GetMapping
    ProfileView get(@PathVariable Long personId) {
        return profiles.findById(personId)
                .map(p -> new ProfileView(p.getStatus(), p.getSummary(), p.getError(), p.getUpdatedAt()))
                .orElse(new ProfileView(ResearchStatus.NONE, null, null, null));
    }

    @GetMapping("/candidates")
    List<Candidate> candidates(@PathVariable Long personId) {
        try {
            return service.candidates(personId);
        } catch (ResearchException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, e.getMessage(), e);
        }
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    void start(@PathVariable Long personId, @Valid @RequestBody ResearchInput input) {
        service.start(personId, input.title());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable Long personId) {
        profiles.deleteById(personId);
    }
}

package com.knowledge.app.principle;

import java.util.List;

import com.knowledge.app.principle.PrincipleService.Detail;
import com.knowledge.app.principle.PrincipleService.Summary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/principles")
class PrincipleController {
    /** @param other the principle that goes into this one */
    record MergeInput(@NotNull Long other) {}

    private final PrincipleService service;
    private final PrincipleMerger merger;

    PrincipleController(PrincipleService service, PrincipleMerger merger) {
        this.merger = merger;
        this.service = service;
    }

    @GetMapping
    List<Summary> search(@RequestParam(defaultValue = "") String q,
                         @RequestParam(defaultValue = "0") long categoryId,
                         @RequestParam(defaultValue = "") String tag) {
        return service.search(q, categoryId, tag);
    }

    @GetMapping("/{id}")
    Detail get(@PathVariable Long id) {
        return service.detail(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Detail create(@Valid @RequestBody PrincipleInput input) {
        return service.detail(service.create(input).getId());
    }

    @PutMapping("/{id}")
    Detail update(@PathVariable Long id, @Valid @RequestBody PrincipleInput input) {
        service.update(id, input);
        return service.detail(id);
    }

    @PostMapping("/{id}/merge")
    Detail merge(@PathVariable Long id, @Valid @RequestBody MergeInput input) {
        merger.merge(id, input.other());
        return service.detail(id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable Long id) {
        service.delete(id);
    }
}

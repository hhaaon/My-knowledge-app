package com.knowledge.app.expression;

import com.knowledge.app.principle.PrincipleService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@Transactional
class ExpressionController {
    private final ExpressionService service;
    private final PrincipleService principles;

    ExpressionController(ExpressionService service, PrincipleService principles) {
        this.service = service;
        this.principles = principles;
    }

    @PostMapping("/api/principles/{principleId}/expressions")
    @ResponseStatus(HttpStatus.CREATED)
    void add(@PathVariable Long principleId, @Valid @RequestBody ExpressionInput input) {
        service.add(principles.find(principleId), input, null);
    }

    @PutMapping("/api/expressions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void update(@PathVariable Long id, @Valid @RequestBody ExpressionInput input) {
        service.update(id, input);
    }

    @DeleteMapping("/api/expressions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable Long id) {
        service.delete(id);
    }
}

package com.knowledge.app.person;

import java.util.LinkedHashMap;
import java.util.List;

import com.knowledge.app.common.NameCount;
import com.knowledge.app.common.NameInput;
import com.knowledge.app.common.NotFoundException;
import com.knowledge.app.expression.Expression;
import com.knowledge.app.expression.ExpressionRepository;
import com.knowledge.app.expression.ExpressionView;
import com.knowledge.app.principle.Principle;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/people")
@Transactional
class PersonController {
    record PersonView(Long id, String name, List<PersonPrinciple> principles) {}
    record PersonPrinciple(Long id, String title, String category, List<ExpressionView> expressions) {}

    private final PersonRepository people;
    private final ExpressionRepository expressions;

    PersonController(PersonRepository people, ExpressionRepository expressions) {
        this.people = people;
        this.expressions = expressions;
    }

    @GetMapping
    List<NameCount> list() {
        return people.findAllWithCounts();
    }

    /** Every principle the person expressed, with only their wording of it. */
    @GetMapping("/{id}")
    PersonView get(@PathVariable Long id) {
        Person person = find(id);
        var byPrinciple = new LinkedHashMap<Principle, List<ExpressionView>>();
        for (Expression e : expressions.findByPersonIdOrderByPrincipleTitleAscIdAsc(id)) {
            byPrinciple.computeIfAbsent(e.getPrinciple(), p -> new java.util.ArrayList<>()).add(ExpressionView.of(e));
        }
        return new PersonView(id, person.getName(), byPrinciple.entrySet().stream()
                .map(e -> new PersonPrinciple(e.getKey().getId(), e.getKey().getTitle(),
                        e.getKey().getCategory() == null ? null : e.getKey().getCategory().getName(), e.getValue()))
                .toList());
    }

    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void rename(@PathVariable Long id, @Valid @RequestBody NameInput input) {
        find(id).setName(input.name().strip());
    }

    private Person find(Long id) {
        return people.findById(id).orElseThrow(() -> new NotFoundException("Person", id));
    }
}

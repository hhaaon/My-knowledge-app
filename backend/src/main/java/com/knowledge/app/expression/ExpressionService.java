package com.knowledge.app.expression;

import com.knowledge.app.common.NotFoundException;
import com.knowledge.app.common.Text;
import com.knowledge.app.inbox.InboxItem;
import com.knowledge.app.person.PersonRepository;
import com.knowledge.app.principle.Principle;
import com.knowledge.app.source.SourceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class ExpressionService {
    private final ExpressionRepository expressions;
    private final PersonRepository people;
    private final SourceRepository sources;

    ExpressionService(ExpressionRepository expressions, PersonRepository people, SourceRepository sources) {
        this.expressions = expressions;
        this.people = people;
        this.sources = sources;
    }

    /** @param origin the inbox item it was filed from, or null */
    public void add(Principle principle, ExpressionInput input, InboxItem origin) {
        Expression e = new Expression(principle, origin);
        apply(e, input);
        expressions.save(e);
    }

    public void update(Long id, ExpressionInput input) {
        apply(find(id), input);
        people.deleteWithoutQuotes();
    }

    public void delete(Long id) {
        expressions.delete(find(id));
        people.deleteWithoutQuotes();
    }

    private Expression find(Long id) {
        return expressions.findById(id).orElseThrow(() -> new NotFoundException("Expression", id));
    }

    private void apply(Expression e, ExpressionInput input) {
        e.update(input.text().strip(), Text.blankToNull(input.comment()), people.findOrCreate(input.person()),
                sources.findOrCreate(input.source()), Text.blankToNull(input.locator()));
    }
}

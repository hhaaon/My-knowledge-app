package com.knowledge.app.principle;

import static java.util.stream.Collectors.*;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.knowledge.app.category.CategoryRepository;
import com.knowledge.app.common.NotFoundException;
import com.knowledge.app.common.Text;
import com.knowledge.app.expression.ExpressionRepository;
import com.knowledge.app.expression.ExpressionRepository.PrinciplePerson;
import com.knowledge.app.expression.ExpressionView;
import com.knowledge.app.person.PersonRepository;
import com.knowledge.app.tag.Tag;
import com.knowledge.app.tag.TagRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class PrincipleService {
    public record Summary(Long id, String title, String statement, String category, List<String> tags,
                          List<String> people, long expressionCount) {}
    public record Detail(Long id, String title, String statement, String category, List<String> tags,
                         List<ExpressionView> expressions) {}

    private final PrincipleRepository principles;
    private final ExpressionRepository expressions;
    private final CategoryRepository categories;
    private final TagRepository tags;
    private final PersonRepository people;

    PrincipleService(PrincipleRepository principles, ExpressionRepository expressions,
                     CategoryRepository categories, TagRepository tags, PersonRepository people) {
        this.principles = principles;
        this.expressions = expressions;
        this.categories = categories;
        this.tags = tags;
        this.people = people;
    }

    @Transactional(readOnly = true)
    public List<Summary> search(String q, long categoryId, String tag) {
        List<Long> ids = principles.search(q.strip(), categoryId, tag.strip());
        Map<Long, List<String>> people = expressions.findPeople(ids).stream().collect(
                groupingBy(PrinciplePerson::principleId, mapping(PrinciplePerson::name, toList())));
        return principles.findSorted(ids).stream()
                .map(p -> new Summary(p.getId(), p.getTitle(), p.getStatement(), categoryName(p), tagNames(p),
                        people.getOrDefault(p.getId(), List.of()), p.getExpressionCount()))
                .toList();
    }

    public Principle find(Long id) {
        return principles.findById(id).orElseThrow(() -> new NotFoundException("Principle", id));
    }

    @Transactional(readOnly = true)
    public Detail detail(Long id) {
        Principle p = find(id);
        return new Detail(id, p.getTitle(), p.getStatement(), categoryName(p), tagNames(p),
                expressions.findByPrincipleIdOrderById(id).stream().map(ExpressionView::of).toList());
    }

    public Principle create(PrincipleInput input) {
        Principle p = new Principle(input.title().strip());
        apply(p, input);
        return principles.save(p);
    }

    public void update(Long id, PrincipleInput input) {
        apply(find(id), input);
    }

    /** Also deletes its expressions, and people who are left without any. */
    public void delete(Long id) {
        principles.delete(find(id));
        people.deleteWithoutQuotes();
    }

    private void apply(Principle p, PrincipleInput input) {
        Set<Tag> newTags = new LinkedHashSet<>();
        if (input.tags() != null) {
            for (String name : input.tags()) {
                Tag tag = tags.findOrCreate(name);
                if (tag != null) newTags.add(tag);
            }
        }
        p.update(input.title().strip(), Text.nullToEmpty(input.statement()),
                categories.findOrCreate(input.category()), newTags);
    }

    private static String categoryName(Principle p) {
        return p.getCategory() == null ? null : p.getCategory().getName();
    }

    private static List<String> tagNames(Principle p) {
        return p.getTags().stream().map(Tag::getName).toList();
    }
}

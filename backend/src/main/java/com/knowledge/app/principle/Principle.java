package com.knowledge.app.principle;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;

import com.knowledge.app.category.Category;
import com.knowledge.app.tag.Tag;
import jakarta.persistence.*;
import org.hibernate.annotations.Formula;

@Entity
public class Principle {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String title;
    private String statement;
    @ManyToOne(fetch = FetchType.LAZY)
    private Category category;
    @ManyToMany
    @JoinTable(name = "principle_tag",
            joinColumns = @JoinColumn(name = "principle_id"), inverseJoinColumns = @JoinColumn(name = "tag_id"))
    @OrderBy("name")
    private Set<Tag> tags = new LinkedHashSet<>();
    private Instant createdAt = Instant.now();
    private Instant updatedAt = createdAt;
    @Formula("(select count(*) from expression e where e.principle_id = id)")
    private long expressionCount;

    protected Principle() {}

    Principle(String title) {
        this.title = title;
    }

    void update(String title, String statement, Category category, Set<Tag> tags) {
        this.title = title;
        this.statement = statement;
        this.category = category;
        this.tags.clear();
        this.tags.addAll(tags);
        this.updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public String getStatement() { return statement; }
    public Category getCategory() { return category; }
    public Set<Tag> getTags() { return tags; }
    /** Counted when loaded, so not current for a principle changed in this transaction. */
    public long getExpressionCount() { return expressionCount; }
}

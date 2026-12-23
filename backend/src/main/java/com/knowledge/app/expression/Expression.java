package com.knowledge.app.expression;

import java.time.Instant;

import com.knowledge.app.inbox.InboxItem;
import com.knowledge.app.person.Person;
import com.knowledge.app.principle.Principle;
import com.knowledge.app.source.Source;
import jakarta.persistence.*;

/** One person's version of a principle. */
@Entity
public class Expression {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY)
    private Principle principle;
    private String text;
    private String comment;
    @ManyToOne(fetch = FetchType.LAZY)
    private Person person;
    @ManyToOne(fetch = FetchType.LAZY)
    private Source source;
    private String locator;
    @ManyToOne(fetch = FetchType.LAZY)
    private InboxItem inboxItem;
    private Instant createdAt = Instant.now();

    protected Expression() {}

    Expression(Principle principle, InboxItem inboxItem) {
        this.principle = principle;
        this.inboxItem = inboxItem;
    }

    void update(String text, String comment, Person person, Source source, String locator) {
        this.text = text;
        this.comment = comment;
        this.person = person;
        this.source = source;
        this.locator = locator;
    }

    public Long getId() { return id; }
    public Principle getPrinciple() { return principle; }
    public String getText() { return text; }
    public String getComment() { return comment; }
    public Person getPerson() { return person; }
    public Source getSource() { return source; }
    public String getLocator() { return locator; }
    public Instant getCreatedAt() { return createdAt; }
}

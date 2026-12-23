package com.knowledge.app.expression;

import java.time.Instant;

import com.knowledge.app.source.SourceData;

public record ExpressionView(Long id, String text, String comment, Long personId, String person, SourceData source,
                             String locator, Instant createdAt) {
    public static ExpressionView of(Expression e) {
        var person = e.getPerson();
        return new ExpressionView(e.getId(), e.getText(), e.getComment(),
                person == null ? null : person.getId(), person == null ? null : person.getName(),
                SourceData.of(e.getSource()), e.getLocator(), e.getCreatedAt());
    }
}

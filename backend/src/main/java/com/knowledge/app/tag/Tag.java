package com.knowledge.app.tag;

import com.knowledge.app.common.NamedEntity;
import jakarta.persistence.Entity;

@Entity
public class Tag extends NamedEntity {
    protected Tag() {}

    public Tag(String name) {
        super(name);
    }
}

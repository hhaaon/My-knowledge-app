package com.knowledge.app.category;

import com.knowledge.app.common.NamedEntity;
import jakarta.persistence.Entity;

@Entity
public class Category extends NamedEntity {
    protected Category() {}

    public Category(String name) {
        super(name);
    }
}

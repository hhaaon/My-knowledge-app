package com.knowledge.app.person;

import com.knowledge.app.common.NamedEntity;
import jakarta.persistence.Entity;

@Entity
public class Person extends NamedEntity {
    protected Person() {}

    public Person(String name) {
        super(name);
    }
}

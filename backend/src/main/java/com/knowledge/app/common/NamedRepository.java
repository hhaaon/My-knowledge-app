package com.knowledge.app.common;

import java.util.Optional;
import java.util.function.Function;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

@NoRepositoryBean
public interface NamedRepository<T extends NamedEntity> extends JpaRepository<T, Long> {
    Optional<T> findByNameIgnoreCase(String name);

    /** Returns null for a blank name. */
    default T findOrCreate(String name, Function<String, T> create) {
        String clean = Text.blankToNull(name);
        if (clean == null) return null;
        return findByNameIgnoreCase(clean).orElseGet(() -> save(create.apply(clean)));
    }
}

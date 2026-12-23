package com.knowledge.app.tag;

import java.util.List;

import com.knowledge.app.common.NameCount;
import com.knowledge.app.common.NamedRepository;
import org.springframework.data.jpa.repository.Query;

public interface TagRepository extends NamedRepository<Tag> {
    @Query("""
            select new com.knowledge.app.common.NameCount(t.id, t.name, count(p))
            from Tag t left join Principle p on t member of p.tags
            group by t.id, t.name order by lower(t.name)
            """)
    List<NameCount> findAllWithCounts();

    default Tag findOrCreate(String name) {
        return findOrCreate(name, Tag::new);
    }
}

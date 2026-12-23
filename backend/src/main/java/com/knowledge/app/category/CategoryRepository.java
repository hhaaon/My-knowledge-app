package com.knowledge.app.category;

import java.util.List;

import com.knowledge.app.common.NameCount;
import com.knowledge.app.common.NamedRepository;
import org.springframework.data.jpa.repository.Query;

public interface CategoryRepository extends NamedRepository<Category> {
    @Query("""
            select new com.knowledge.app.common.NameCount(c.id, c.name, count(p))
            from Category c left join Principle p on p.category = c
            group by c.id, c.name order by lower(c.name)
            """)
    List<NameCount> findAllWithCounts();

    default Category findOrCreate(String name) {
        return findOrCreate(name, Category::new);
    }
}

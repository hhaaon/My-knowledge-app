package com.knowledge.app.person;

import java.util.List;

import com.knowledge.app.common.NameCount;
import com.knowledge.app.common.NamedRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface PersonRepository extends NamedRepository<Person> {
    @Query("""
            select new com.knowledge.app.common.NameCount(n.id, n.name, count(distinct e.principle.id))
            from Person n left join Expression e on e.person = n
            group by n.id, n.name order by lower(n.name)
            """)
    List<NameCount> findAllWithCounts();

    /** Removes people with no quotes left, and their profiles. Call it after anything that takes a quote from someone. */
    @Modifying(flushAutomatically = true)
    @Query("delete from Person n where not exists (select 1 from Expression e where e.person = n)")
    void deleteWithoutQuotes();

    default Person findOrCreate(String name) {
        return findOrCreate(name, Person::new);
    }
}

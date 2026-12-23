package com.knowledge.app.principle;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PrincipleRepository extends JpaRepository<Principle, Long> {
    /** Ids by title. An empty q or tag, or categoryId 0, means no filter. */
    @Query(nativeQuery = true, value = """
            select p.id from principle p
            where (:categoryId = 0 or p.category_id = :categoryId)
              and (:tag = '' or exists (
                    select 1 from principle_tag pt join tag t on t.id = pt.tag_id
                    where pt.principle_id = p.id and lower(t.name) = lower(:tag)))
              and (:q = ''
                or position(lower(:q) in lower(p.title)) > 0
                or to_tsvector('english', p.title || ' ' || p.statement) @@ websearch_to_tsquery('english', :q)
                or exists (
                    select 1 from expression e where e.principle_id = p.id
                    and to_tsvector('english', e.text || ' ' || coalesce(e.comment, ''))
                        @@ websearch_to_tsquery('english', :q)))
            """)
    List<Long> search(String q, long categoryId, String tag);

    @Query("select p from Principle p where p.id in :ids order by lower(p.title), p.id")
    List<Principle> findSorted(List<Long> ids);
}

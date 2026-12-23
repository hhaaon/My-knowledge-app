package com.knowledge.app.expression;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ExpressionRepository extends JpaRepository<Expression, Long> {
    List<Expression> findByPrincipleIdOrderById(Long principleId);

    record PrinciplePerson(Long principleId, String name) {}

    @Query("""
            select distinct new com.knowledge.app.expression.ExpressionRepository$PrinciplePerson(e.principle.id, n.name)
            from Expression e join e.person n where e.principle.id in :principleIds order by n.name
            """)
    List<PrinciplePerson> findPeople(List<Long> principleIds);

    List<Expression> findByPersonIdOrderByPrincipleTitleAscIdAsc(Long personId);
}

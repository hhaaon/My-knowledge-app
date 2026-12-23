package com.knowledge.app.source;

import java.util.List;
import java.util.Optional;

import com.knowledge.app.common.Text;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SourceRepository extends JpaRepository<Source, Long> {
    List<Source> findAllByOrderByTitleAsc();

    @Query("select s from Source s where s.type = :type and lower(s.title) = lower(:title) and coalesce(s.url, '') = :url")
    Optional<Source> findSame(SourceType type, String title, String url);

    default Source findOrCreate(SourceData data) {
        if (data == null) return null;
        String title = data.title().strip();
        return findSame(data.type(), title, Text.nullToEmpty(data.url()))
                .orElseGet(() -> save(new Source(data.type(), title, Text.blankToNull(data.url()))));
    }
}

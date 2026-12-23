package com.knowledge.app.source;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SourceController {
    private final SourceRepository sources;

    SourceController(SourceRepository sources) {
        this.sources = sources;
    }

    @GetMapping("/api/sources")
    List<SourceData> list() {
        return sources.findAllByOrderByTitleAsc().stream().map(SourceData::of).toList();
    }
}

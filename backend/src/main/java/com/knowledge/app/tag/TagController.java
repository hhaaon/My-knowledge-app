package com.knowledge.app.tag;

import java.util.List;

import com.knowledge.app.common.NameCount;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class TagController {
    private final TagRepository tags;

    TagController(TagRepository tags) {
        this.tags = tags;
    }

    @GetMapping("/api/tags")
    List<NameCount> list() {
        return tags.findAllWithCounts();
    }
}

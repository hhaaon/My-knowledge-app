package com.knowledge.app.category;

import java.util.List;

import com.knowledge.app.common.NameCount;
import com.knowledge.app.common.NameInput;
import com.knowledge.app.common.NotFoundException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/categories")
@Transactional
class CategoryController {
    private final CategoryRepository categories;

    CategoryController(CategoryRepository categories) {
        this.categories = categories;
    }

    @GetMapping
    List<NameCount> list() {
        return categories.findAllWithCounts();
    }

    @PutMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void rename(@PathVariable Long id, @Valid @RequestBody NameInput input) {
        categories.findById(id).orElseThrow(() -> new NotFoundException("Category", id))
                .setName(input.name().strip());
    }

    /** Principles in the category are kept and become uncategorized. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable Long id) {
        categories.deleteById(id);
    }
}

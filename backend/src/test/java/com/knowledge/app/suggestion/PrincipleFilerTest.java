package com.knowledge.app.suggestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;

import com.knowledge.app.category.CategoryRepository;
import com.knowledge.app.common.NameCount;
import com.knowledge.app.model.LocalModel;
import com.knowledge.app.model.LocalModel.ModelException;
import com.knowledge.app.suggestion.PrincipleFiler.Filed;
import com.knowledge.app.suggestion.PrincipleWriter.Suggestion;
import com.knowledge.app.tag.TagRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class PrincipleFilerTest {
    private static final List<Suggestion> TWO = List.of(new Suggestion("Save first", "Then spend."), new Suggestion("Rest", "Sleep."));
    private final LocalModel model = mock();
    private final CategoryRepository categories = mock();
    private final TagRepository tags = mock();
    private final PrincipleFiler filer = new PrincipleFiler(model, categories, tags);

    @BeforeEach
    void library() {
        when(categories.findAllWithCounts()).thenReturn(List.of(new NameCount(1L, "Growth", 1), new NameCount(2L, "Money", 5)));
        when(tags.findAllWithCounts()).thenReturn(List.of(new NameCount(1L, "Saving", 2), new NameCount(2L, "unused", 0)));
    }

    private void answers(String json) {
        doAnswer(call -> new JsonMapper().readValue(json, call.<Class<?>>getArgument(3)))
                .when(model).ask(any(), any(), any(), any(), anyDouble(), anyInt());
    }

    @Test
    void prefersWhatTheLibraryHasAndTidiesTheRest() {
        answers("""
                {"ideas": [{"area": "Finance", "category": "Money", "fits": "yes", "tags": ["saving", "SAVING", "#pay_yourself, first", "money"]},
                           {"area": " health ", "category": "Growth", "fits": "no", "tags": [" ", "sleep"]}]}""");
        assertThat(filer.file(TWO)).containsExactly(
                new Filed("Save first", "Then spend.", "Money", List.of("Saving", "pay yourself first")),
                new Filed("Rest", "Sleep.", "Health", List.of("sleep")));
        verify(model).ask(any(), contains("Existing categories: Money, Growth\nExisting tags: Saving\n"),
                any(), any(), anyDouble(), anyInt());
    }

    @Test
    void keepsTheWordingWithoutAnUsableAnswer() {
        answers("{\"ideas\": [{\"area\": \"growth\", \"category\": \"none\", \"fits\": \"yes\"}]}");
        assertThat(filer.file(TWO)).extracting(Filed::category).containsExactly("Growth", "");
        doThrow(mock(ModelException.class)).when(model).ask(any(), any(), any(), any(), anyDouble(), anyInt());
        assertThat(filer.file(TWO)).containsExactly(new Filed("Save first", "Then spend.", "", List.of()),
                new Filed("Rest", "Sleep.", "", List.of()));
        assertThat(filer.file(List.of())).isEmpty();
    }
}

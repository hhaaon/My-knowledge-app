package com.knowledge.app.suggestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.knowledge.app.model.LocalModel;
import com.knowledge.app.suggestion.PrincipleWriter.Suggestion;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class PrincipleWriterTest {
    private final LocalModel model = mock();
    private final PrincipleWriter writer = new PrincipleWriter(model);

    private void answers(String json) {
        doAnswer(call -> new JsonMapper().readValue(json, call.<Class<?>>getArgument(3)))
                .when(model).ask(any(), any(), any(), any(), anyDouble(), anyInt());
    }

    @Test
    void tidiesSuggestions() {
        answers("""
                {"suggestions": [{"title": " Small steps add up. ", "statement": " Repeat them. "},
                                 {"title": "small steps add up", "statement": "Again."},
                                 {"title": " . ", "statement": "No title."}, {"title": "No statement"}]}""");
        assertThat(writer.suggest("x", false)).containsExactly(new Suggestion("Small steps add up", "Repeat them."));
        answers("{}");
        assertThat(writer.suggest("x", false)).isEmpty();
    }

    @Test
    void asksForTheLanguageOfTheText() {
        answers("{}");
        writer.suggest("Kiên trì mỗi ngày một chút sẽ đi xa hơn.", false);
        verify(model).ask(any(), contains("tiếng Việt"), any(), any(), anyDouble(), anyInt());
        writer.suggest("My friend Nguyễn Thị Ánh says that small daily steps go further than one great effort.", false);
        verify(model).ask(any(), contains("same language as the text"), any(), any(), anyDouble(), anyInt());
    }
}

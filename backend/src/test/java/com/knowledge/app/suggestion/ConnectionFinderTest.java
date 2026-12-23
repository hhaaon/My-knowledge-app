package com.knowledge.app.suggestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;

import com.knowledge.app.model.LocalModel;
import com.knowledge.app.suggestion.ConnectionFinder.Found;
import com.knowledge.app.suggestion.ConnectionFinder.Idea;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ConnectionFinderTest {
    private static final Idea IDEA = new Idea(1, "Consistency beats intensity", "Small steps.");
    private static final List<Idea> OTHERS = List.of(new Idea(7, "Water plants early", ""),
            new Idea(8, "Compound interest needs time", "Growth comes late."));
    private final LocalModel model = mock();
    private final ConnectionFinder finder = new ConnectionFinder(model);

    private void answers(String first, String second) {
        doAnswer(call -> new JsonMapper().readValue(first, call.<Class<?>>getArgument(3)))
                .doAnswer(call -> new JsonMapper().readValue(second, call.<Class<?>>getArgument(3)))
                .when(model).ask(any(), any(), any(), any(), anyDouble(), anyInt());
    }

    @Test
    void dropsFarFetchedAndRepeatedLinks() {
        answers("""
                {"connections": [{"number": 2, "reason": " Time multiplies small steps. "}, {"number": 1, "reason": "Daily."},
                                 {"number": 2, "reason": "Again."}, {"number": 9, "reason": "Unknown."}]}""", """
                {"pairs": [{"share": "patience", "judgement": "same insight"}, {"share": "", "judgement": "stretched"}]}""");
        assertThat(finder.find(IDEA, OTHERS)).containsExactly(new Found(8, "Time multiplies small steps."));
    }

    @Test
    void findsNothingWithoutAskingMoreThanNeeded() {
        assertThat(finder.find(IDEA, List.of())).isEmpty();
        verifyNoInteractions(model);
        answers("{\"connections\": []}", "{}");
        assertThat(finder.find(IDEA, OTHERS)).isEmpty();
        verify(model, times(1)).ask(any(), any(), any(), any(), anyDouble(), anyInt());
    }
}

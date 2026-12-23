package com.knowledge.app.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

import com.knowledge.app.document.IdeaFinder.Ranking;
import com.knowledge.app.model.LocalModel;
import org.junit.jupiter.api.Test;

class IdeaFinderTest {
    /** @param meaning of each idea as a vector of length 1 */
    private static Ranking rank(int ideas, IntFunction<float[]> meaning) {
        LocalModel model = mock();
        when(model.embed(anyList())).thenAnswer(call -> call.<List<String>>getArgument(0).stream()
                .map(i -> meaning.apply(Integer.parseInt(i))).toList());
        return new IdeaFinder(model).rank(IntStream.range(0, ideas).mapToObj(String::valueOf).toList());
    }

    @Test
    void takesMainIdeasFromTheWholeDocument() {
        // Every fourth idea has something in common with the others like it, the rest stand alone.
        float half = (float) Math.sqrt(.5);
        Ranking ranking = rank(40, i -> {
            var vector = new float[41];
            vector[i] = i % 4 == 2 ? half : 1;
            vector[40] = i % 4 == 2 ? half : 0;
            return vector;
        });
        assertThat(ranking.main()).containsExactly(2, 6, 10, 14, 18, 22, 26, 30, 34, 38);
    }

    @Test
    void groupsRepeatsAndTakesNoMainIdeasThatAreTooAlike() {
        List<float[]> meanings = List.of(new float[] {1, 0, 0}, new float[] {.9f, .43589f, 0},   // the same
                new float[] {.8f, -.6f, 0}, new float[] {0, 0, 1});                              // alike the first, and new
        Ranking ranking = rank(4, meanings::get);
        assertThat(ranking.first()).containsExactly(0, 0, 2, 3);
        assertThat(ranking.main()).containsExactly(0, 3);
        assertThat(rank(0, meanings::get).main()).isEmpty();
    }
}

package com.knowledge.app.document;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.knowledge.app.document.DocumentReader.Part;
import com.knowledge.app.document.Section.Passage;
import com.knowledge.app.document.Section.Surroundings;
import org.junit.jupiter.api.Test;

class SectionTest {
    private static final Section PAGES = Section.split(List.of(
            new Part("PDF p. 1", "Rain fell. Small steps add up when you repeat them"),
            new Part("PDF p. 2", "every day. He said: “Rest is part of the work, not a reward for it.” Then they left."))).getFirst();

    @Test
    void quotesTheDocumentAndNotTheModel() {
        assertFound(PAGES, "small steps add up when you repeat them every day", "Small steps add up when you repeat them every day.", "PDF p. 1");
        // One word changed and one left out.
        assertFound(PAGES, "He said: Rest is a part of work, not a reward for it.", "He said: “Rest is part of the work, not a reward for it.”", "PDF p. 2");
        assertThat(PAGES.find("Never give up on the things that you believe in.")).isEmpty();
        assertThat(PAGES.find("Rain fell.")).isEmpty();
        assertThat(PAGES.find(null)).isEmpty();
    }

    private static void assertFound(Section section, String copied, String text, String locator) {
        assertThat(section.find(copied)).hasValueSatisfying(p -> {
            assertThat(p.text()).isEqualTo(text);
            assertThat(p.locator()).isEqualTo(locator);
            assertThat(section.text().substring(p.start(), p.end())).isEqualTo(text);
        });
    }

    @Test
    void showsWholeSentencesAroundAPassage() {
        String other = "Something else is said here. ", text = other.repeat(100) + "This one matters. " + other.repeat(100);
        int start = text.indexOf("This"), end = start + "This one matters.".length();
        Surroundings s = Section.around(text, start, end);
        assertThat(s.before()).startsWith("Something").endsWith("here. ").hasSizeBetween(Section.AROUND - 60, Section.AROUND);
        assertThat(s.after()).startsWith(" Something").endsWith("here.").hasSizeBetween(Section.AROUND - 60, Section.AROUND);

        assertThat(Section.around("One. Two. Three.", 5, 9)).isEqualTo(new Surroundings("One. ", " Three."));
        assertThat(Section.around("Two.", 0, 4)).isEqualTo(new Surroundings("", ""));
        // No sentences at all.
        Surroundings cut = Section.around("x".repeat(3000), 1000, 1100);
        assertThat(cut.before()).hasSize(Section.AROUND);
        assertThat(cut.after()).hasSize(Section.AROUND);
    }

    @Test
    void joinsLinesThatWereOnlyCutByThePaper() {
        String text = "Small steps that you take on every single day add up\nwhen you repeat them.\nRest well,\nand sleep.";
        assertThat(Section.split(List.of(new Part(null, text), new Part("Two", "b) more"))).getFirst().text())
                .isEqualTo("Small steps that you take on every single day add up when you repeat them.\nRest well,\nand sleep.\nb) more\n");
    }

    @Test
    void losesNoTextAndKeepsPages() {
        List<Part> pages = IntStream.rangeClosed(1, 30).mapToObj(p -> new Part("PDF p. " + p,
                IntStream.range(0, 40).mapToObj(s -> "Page " + p + " sentence " + s + " says something.").collect(Collectors.joining(" ")))).toList();
        List<Section> sections = Section.split(pages);
        assertThat(sections).hasSizeGreaterThan(5).allSatisfy(s -> assertThat(s.text().length()).isLessThanOrEqualTo(Section.LENGTH * 5 / 4));
        assertThat(sections.stream().map(Section::text).collect(Collectors.joining()).strip())
                .isEqualTo(pages.stream().map(Part::text).collect(Collectors.joining(" ")));
        for (int p = 1; p <= 30; p++) {
            String sentence = "Page " + p + " sentence 20 says something.";
            assertThat(sections.stream().flatMap(s -> s.find(sentence).stream()).filter(f -> f.text().equals(sentence)))
                    .extracting(Passage::locator).containsExactly("PDF p. " + p);
        }
        assertThat(Section.split(List.of(new Part(null, "x".repeat(20_000))))).hasSizeGreaterThan(2);
    }
}

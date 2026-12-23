package com.knowledge.app.document;

import java.util.*;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

import com.knowledge.app.document.Chapters.Chapter;
import com.knowledge.app.document.DocumentReader.Part;

/**
 * As much text as the model reads at once.
 * @param offsets where each page or chapter starts, the first at 0
 * @param labels what those are called, with null for unnamed ones
 */
record Section(String text, int[] offsets, String[] labels) {
    /** @param locator the page or chapter it starts on, or null
     *  @param start where it is in the text of the section */
    record Passage(String text, String locator, int start, int end) {}
    record Surroundings(String before, String after) {}
    /**
     * A whole document as one text.
     * @param labels what is on a page or in a chapter, by where it starts
     * @param parts where each part starts
     */
    record Whole(String text, NavigableMap<Integer, String> labels, int[] parts) {}
    private record Token(String word, int start, int end) {}

    /** Leaves room for the instructions and the answer; Vietnamese takes about twice the room of English. */
    static final int LENGTH = 6000;
    /** How much to show on each side of a passage: enough to judge it by, and on a phone it is still in view. */
    static final int AROUND = 450;
    private static final int MIN_PASSAGE = 20;
    private static final int MAX_SENTENCES = 4;
    /** Below this, the words are too different to be a careless copy of the same passage. */
    private static final double SIMILAR = 0.8;
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+");
    /** Where a long line stops in the middle of a sentence, because the paper or the screen ended. Short ones may be verse. */
    private static final Pattern WRAPPED = Pattern.compile("(?<=[^\\n]{40}[\\p{L}\\p{N},])\\n(?=\\p{Ll}(?![).]))");
    private static final Pattern SENTENCE_END = Pattern.compile("[.!?…]+[\"”’')\\]]*\\s+|\\n+");

    static List<Section> split(List<Part> parts) {
        Whole whole = join(parts);
        return split(whole, 0, whole.text().length());
    }

    static Whole join(List<Part> parts) {
        var joined = new StringBuilder();
        var starts = new TreeMap<Integer, String>();
        int[] places = new int[parts.size()];
        for (int i = 0; i < places.length; i++) {
            Part part = parts.get(i);
            places[i] = joined.length();
            if (part.text().isEmpty()) continue;
            starts.put(joined.length(), part.label() == null ? "" : part.label());
            // A sentence may continue on the next page.
            joined.append(part.text()).append(part.label() != null && part.label().startsWith("PDF") ? ' ' : '\n');
        }
        // Of the same length, so the starts stay right.
        return new Whole(WRAPPED.matcher(joined).replaceAll(" "), starts, places);
    }

    /** Puts sections that were split before together again. */
    static Whole rejoin(List<Section> sections) {
        var text = new StringBuilder();
        var starts = new TreeMap<Integer, String>();
        for (Section s : sections) {
            for (int i = 0; i < s.offsets().length; i++) starts.put(text.length() + s.offsets()[i], s.labels()[i]);
            text.append(s.text());
        }
        return new Whole(text.toString(), starts, new int[0]);
    }

    /** The sections of each chapter, so that none belongs to two. */
    static List<List<Section>> split(Whole whole, List<Chapter> chapters) {
        List<List<Section>> sections = new ArrayList<>();
        for (int i = 0; i < chapters.size(); i++) {
            sections.add(split(whole, chapters.get(i).start(),
                    i + 1 < chapters.size() ? chapters.get(i + 1).start() : whole.text().length()));
        }
        return sections;
    }

    private static List<Section> split(Whole whole, int from, int to) {
        String all = whole.text();
        var starts = whole.labels();
        List<Section> sections = new ArrayList<>();
        for (int start = from; start < to; ) {
            // The last one may be a little longer, rather than leaving a scrap.
            int end = to - start <= LENGTH * 5 / 4 ? to : start + cut(all.substring(start, start + LENGTH));
            var marks = new TreeMap<Integer, String>();
            marks.put(0, starts.floorEntry(start).getValue());
            for (var mark : starts.subMap(start, false, end, false).entrySet()) marks.put(mark.getKey() - start, mark.getValue());
            sections.add(new Section(all.substring(start, end), marks.keySet().stream().mapToInt(i -> i).toArray(),
                    marks.values().toArray(String[]::new)));
            start = end;
        }
        return sections;
    }

    /** Where the next sentence starts, or the end of the text. */
    static int sentenceAfter(String text, int position) {
        if (position >= text.length()) return text.length();
        int limit = Math.min(text.length(), position + LENGTH / 2);
        return SENTENCE_END.matcher(text).region(position, limit).results().mapToInt(MatchResult::end).findFirst().orElse(limit);
    }

    /** After the last sentence that ends in the final third, else after a word. */
    private static int cut(String text) {
        int last = SENTENCE_END.matcher(text).results().mapToInt(MatchResult::end).max().orElse(0);
        if (last >= LENGTH * 2 / 3) return last;
        int space = text.lastIndexOf(' ');
        return space > 0 ? space + 1 : text.length();
    }

    /**
     * The document's own words for a passage the model claims to have copied. Small models leave out or change a word now
     * and then, so the most similar sentences count too. Empty if there is nothing like it, because models invent things.
     */
    Optional<Passage> find(String copied) {
        if (copied == null || copied.strip().length() < MIN_PASSAGE) return Optional.empty();
        List<Token> tokens = tokens(text);
        List<String> wanted = tokens(copied).stream().map(Token::word).toList();
        if (wanted.isEmpty()) return Optional.empty();
        int exact = Collections.indexOfSubList(tokens.stream().map(Token::word).toList(), wanted);
        if (exact >= 0) return Optional.of(passage(tokens.get(exact).start(), tokens.get(exact + wanted.size() - 1).end()));

        List<Integer> bounds = new ArrayList<>(List.of(0));
        SENTENCE_END.matcher(text).results().forEach(m -> bounds.add(m.end()));
        if (bounds.getLast() < text.length()) bounds.add(text.length());
        double best = 0;
        int from = 0, to = 0;
        for (int i = 0; i < bounds.size() - 1; i++) {
            for (int j = i + 1; j < bounds.size() && j <= i + MAX_SENTENCES; j++) {
                double score = similarity(wanted, tokens(text.substring(bounds.get(i), bounds.get(j))));
                if (score > best) {
                    best = score;
                    from = bounds.get(i);
                    to = bounds.get(j);
                }
            }
        }
        return best < SIMILAR ? Optional.empty() : Optional.of(passage(from, to));
    }

    /** With the punctuation around it. */
    private Passage passage(int start, int end) {
        while (Character.isWhitespace(text.charAt(start))) start++;
        while (Character.isWhitespace(text.charAt(end - 1))) end--;
        while (start > 0 && "\"“‘'([".indexOf(text.charAt(start - 1)) >= 0) start--;
        while (end < text.length() && ".,!?…\"”’')]".indexOf(text.charAt(end)) >= 0) end++;
        int mark = Arrays.binarySearch(offsets, start);
        String label = labels[mark >= 0 ? mark : -mark - 2];
        return new Passage(text.substring(start, end), label.isEmpty() ? null : label, start, end);
    }

    /** What stands before and after a passage, in whole sentences where there are any. */
    static Surroundings around(String text, int start, int end) {
        int from = start <= AROUND ? 0 : SENTENCE_END.matcher(text).region(start - AROUND, start).results()
                .mapToInt(MatchResult::end).filter(i -> i < start).findFirst().orElse(start - AROUND);
        int to = text.length() - end <= AROUND ? text.length() : SENTENCE_END.matcher(text).region(end, end + AROUND).results()
                .mapToInt(MatchResult::end).max().orElse(end + AROUND);
        return new Surroundings(text.substring(from, start).stripLeading(), text.substring(end, to).stripTrailing());
    }

    /** 1 for the same words, 0 for none in common. */
    private static double similarity(List<String> wanted, List<Token> found) {
        Map<String, Integer> counts = new HashMap<>();
        wanted.forEach(w -> counts.merge(w, 1, Integer::sum));
        int shared = 0;
        for (Token t : found) if (counts.merge(t.word(), -1, Integer::sum) >= 0) shared++;
        return 2.0 * shared / (wanted.size() + found.size());
    }

    private static List<Token> tokens(String text) {
        return WORD.matcher(text).results()
                .map(m -> new Token(m.group().toLowerCase(Locale.ROOT), m.start(), m.end())).toList();
    }
}

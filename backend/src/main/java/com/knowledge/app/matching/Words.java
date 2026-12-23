package com.knowledge.app.matching;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** A rough comparison by shared words, for a first choice or when meaning cannot be compared. */
public final class Words {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]{3,}");

    private Words() {}

    public static long shared(Set<String> wanted, String text) {
        return of(text).stream().filter(wanted::contains).count();
    }

    /** Only the start of each word, so that "saving" and "savings" count as the same. */
    public static Set<String> of(String text) {
        Set<String> words = new HashSet<>();
        WORD.matcher(text.toLowerCase(Locale.ROOT)).results()
                .forEach(w -> words.add(w.group().substring(0, Math.min(5, w.group().length()))));
        return words;
    }
}

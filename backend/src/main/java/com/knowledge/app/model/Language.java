package com.knowledge.app.model;

import java.util.regex.Pattern;

public final class Language {
    /** Letters used in Vietnamese and hardly anywhere else. */
    private static final Pattern VIETNAMESE = Pattern.compile("[ăđơưạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ]",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private Language() {}

    public static boolean isVietnamese(String text) {
        long letters = text.codePoints().filter(Character::isLetter).count();
        return VIETNAMESE.matcher(text).results().count() > letters * 0.05;
    }
}

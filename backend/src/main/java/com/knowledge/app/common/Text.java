package com.knowledge.app.common;

public final class Text {
    /** Links are shown as clickable, so only web addresses are accepted. */
    public static final String WEB_URL = "\\s*|\\s*(?i:https?)://\\S+\\s*";
    public static final String WEB_URL_MESSAGE = "must start with http:// or https://";

    private Text() {}

    public static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    public static String nullToEmpty(String value) {
        return value == null ? "" : value.strip();
    }
}

package com.knowledge.app.source;

import com.knowledge.app.common.Text;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** A source as the API accepts and returns it. */
public record SourceData(
        @NotNull SourceType type,
        @NotBlank String title,
        @Pattern(regexp = Text.WEB_URL, message = Text.WEB_URL_MESSAGE) String url) {

    public static SourceData of(Source s) {
        return s == null ? null : new SourceData(s.getType(), s.getTitle(), s.getUrl());
    }
}

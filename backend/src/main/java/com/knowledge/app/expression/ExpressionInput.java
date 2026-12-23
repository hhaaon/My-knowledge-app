package com.knowledge.app.expression;

import com.knowledge.app.source.SourceData;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

/** Person and source are given by their details and created when new. */
public record ExpressionInput(@NotBlank String text, String comment, String person, @Valid SourceData source,
                              String locator) {}

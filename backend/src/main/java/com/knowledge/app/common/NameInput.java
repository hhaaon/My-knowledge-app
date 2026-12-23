package com.knowledge.app.common;

import jakarta.validation.constraints.NotBlank;

public record NameInput(@NotBlank String name) {}

package com.knowledge.app.principle;

import java.util.List;

import jakarta.validation.constraints.NotBlank;

/** Category and tags are given by name and created when new. */
public record PrincipleInput(@NotBlank String title, String statement, String category, List<String> tags) {}

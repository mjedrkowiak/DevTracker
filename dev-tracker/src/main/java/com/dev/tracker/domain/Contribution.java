package com.dev.tracker.domain;

import java.time.LocalDate;

public record Contribution(
        LocalDate date,
        Source source,
        Category category,
        long count
) { }

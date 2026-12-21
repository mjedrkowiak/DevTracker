package com.dev.tracker.fetching;

import com.dev.tracker.domain.Contribution;
import com.dev.tracker.domain.Source;

import java.time.LocalDate;
import java.util.List;

public interface Fetcher {
    Source source();
    List<Contribution> fetch(LocalDate from, LocalDate to) throws Exception;
}

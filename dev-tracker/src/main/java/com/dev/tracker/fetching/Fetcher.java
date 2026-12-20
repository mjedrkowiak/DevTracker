package com.dev.tracker.fetching;

import com.dev.tracker.domain.Contribution;
import com.dev.tracker.domain.Source;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;

public interface Fetcher {
    Source source();
    List<Contribution> fetch(LocalDateTime from, LocalDateTime to) throws InterruptedException, IOException;
}

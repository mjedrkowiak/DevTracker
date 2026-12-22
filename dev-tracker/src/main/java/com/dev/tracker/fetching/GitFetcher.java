package com.dev.tracker.fetching;

import com.dev.tracker.domain.Category;
import com.dev.tracker.domain.Contribution;
import com.dev.tracker.domain.Source;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

public class GitFetcher implements Fetcher{

    private List<Path> repositories;
    private String authorEmail;

    public GitFetcher(List<Path> repositories, String authorEmail) {
        this.repositories = repositories;
        this.authorEmail = authorEmail;
    }

    @Override
    public Source source() {
       return Source.GIT;
    }

    @Override
    public List<Contribution> fetch(LocalDate from, LocalDate to) throws Exception {
        LocalDateTime fromWithTime = from.atStartOfDay();
        LocalDateTime toWithTime = to.atStartOfDay().plusDays(1).minusSeconds(1);
        List<Contribution> contributions = new ArrayList<>();

        for(Path repo: repositories) {
            String[] dates = getCommitDates(fromWithTime, toWithTime, repo).split("\n");

            if(dates.length >= 1 && !dates[0].isBlank()) {
                Map<LocalDate, Long> commitCountPerDate = Arrays.stream(dates)
                        .map(date -> OffsetDateTime.parse(date).toLocalDate())
                        .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

                contributions.addAll(
                        commitCountPerDate.entrySet()
                        .stream()
                        .map(entry ->
                                new Contribution(entry.getKey(), source(), Category.COMMITS, entry.getValue())
                        )
                        .toList());
            }
        }

        return contributions;
    }
    private String getCommitDates(LocalDateTime from, LocalDateTime to, Path repository) throws IOException, InterruptedException {
        List<String> gitCommand = List.of(
                "git",
                "-C",
                repository.toString(),
                "rev-list",
                "--format=%aI",
                "--no-commit-header",
                "--all",
                "--since=" + from.toString(),
                "--until=" + to.toString(),
                "--author=" + authorEmail
        );

        Process gitCommandProcess = new ProcessBuilder().command(gitCommand).start();
        String dates;
        try(InputStream in = gitCommandProcess.getInputStream();) {
            dates = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }

        if(!gitCommandProcess.waitFor(5, TimeUnit.SECONDS)) {
            throw new IOException("Git command process for repository: " + repository.toString()  +  " failed to finish in 5 seconds.");
        }

        if(gitCommandProcess.exitValue() != 0) {
            throw new IOException("Git command process for repository: " + repository.toString() + " returned non 0 exit value");
        }

        return dates;
    }

}

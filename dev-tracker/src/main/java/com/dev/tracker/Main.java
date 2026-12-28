package com.dev.tracker;

import com.dev.tracker.config.TokenResolver;
import com.dev.tracker.domain.Category;
import com.dev.tracker.domain.Contribution;
import com.dev.tracker.fetching.CodeforcesFetcher;
import com.dev.tracker.fetching.GitFetcher;
import com.dev.tracker.fetching.GithubFetcher;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

public class Main {
    private static final String GITHUB_ENDPOINT = "https://api.github.com/graphql";

    public static void main(String[] args) throws Exception {
//        Path repo = Path.of(System.getProperty("user.home"), "IdeaProjects", "DevTracker");
//        Path testRepo = Path.of(System.getProperty("user.home"), "testRepo");
//        GitFetcher gitFetcher = new GitFetcher(List.of(repo, testRepo), "mateuszjedrkowiak2@gmail.com");
//        LocalDate today = LocalDate.of(2026, 12, 22);
//        LocalDate yearAgo = today.minusYears(1);
//        List<Contribution> contributions = gitFetcher.fetch(yearAgo, today);
//        for(Contribution c: contributions) {
//            System.out.println(c.date() + ": " + c.count());
//        }

        try (HttpClient client = HttpClient.newHttpClient()) {
            CodeforcesFetcher fetcher = new CodeforcesFetcher("matjed712",
                    URI.create("https://codeforces.com/api"), client, Duration.ofSeconds(2));
            long solved = fetcher.fetch(LocalDate.of(2026, 1, 1), LocalDate.now()).stream()
                    .filter(c -> c.category() == Category.SOLVED)
                    .mapToLong(Contribution::count)
                    .sum();
            System.out.println("Solved: " + solved);
        }
//        String token = new TokenResolver().resolve()
//                .orElseThrow(() -> new IllegalStateException("No GitHub token: set GITHUB_PAT or run `gh auth login`"));
//
//        // [from, today] with both ends included is exactly one year of days.
//        // minusYears before plusDays, so a leap day can't stretch the range past GitHub's 1-year limit.
//        LocalDate today = LocalDate.now();
//        LocalDate from = today.minusYears(1).plusDays(1);
//
//        try (HttpClient client = HttpClient.newHttpClient()) {
//            GithubFetcher fetcher = new GithubFetcher(token, URI.create(GITHUB_ENDPOINT), client);
//            List<Contribution> contributions = fetcher.fetch(from, today);
//
//            // One day can have several rows (one per repo), so sum them. TreeMap keeps the dates sorted.
//            Map<LocalDate, Long> contributionsPerDay = contributions.stream()
//                    .collect(Collectors.groupingBy(Contribution::date, TreeMap::new,
//                            Collectors.summingLong(Contribution::count)));
//
//            contributionsPerDay.forEach((date, count) -> System.out.println(date + "  " + count));
//            long total = contributionsPerDay.values().stream().mapToLong(Long::longValue).sum();
//            System.out.println("Contributions" + from + " → " + today + ": " + total
//                    + " on " + contributionsPerDay.size() + " days");
//        }
    }
}

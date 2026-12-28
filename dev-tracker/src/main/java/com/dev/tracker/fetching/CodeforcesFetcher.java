package com.dev.tracker.fetching;

import com.dev.tracker.domain.Category;
import com.dev.tracker.domain.Contribution;
import com.dev.tracker.domain.Source;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

public class CodeforcesFetcher implements Fetcher {

    private final String handle;
    private final URI baseUri;
    private final HttpClient client;
    private final Duration delayBetweenCalls;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public CodeforcesFetcher(String handle, URI baseUri, HttpClient client, Duration delayBetweenCalls) {
        this.handle = handle;
        this.baseUri = baseUri;
        this.client = client;
        this.delayBetweenCalls = delayBetweenCalls;
    }

    @Override
    public Source source() {
        return Source.CODEFORCES;
    }

    @Override
    public List<Contribution> fetch(LocalDate from, LocalDate to) throws IOException, InterruptedException {
        JsonNode submissions = sendRequest("user.status");
        Thread.sleep(delayBetweenCalls); // the API allows one call per 2 seconds
        JsonNode contests = sendRequest("user.rating");

        List<Contribution> contributions = new ArrayList<>();
        contributions.addAll(countPerDay(dates(submissions, "creationTimeSeconds"), Category.SUBMISSIONS, from, to));
        contributions.addAll(countPerDay(firstSolvedDates(submissions), Category.SOLVED, from, to));
        contributions.addAll(countPerDay(dates(contests, "ratingUpdateTimeSeconds"), Category.CONTESTS, from, to));
        return contributions;
    }

    private List<LocalDate> dates(JsonNode items, String timeField) {
        List<LocalDate> dates = new ArrayList<>();
        for (JsonNode item : items) {
            dates.add(toDate(item, timeField));
        }
        return dates;
    }

    // One date per solved problem: the earliest accepted one. It must see all submissions, not only those
    // in the requested range, or solving an old problem again would count as solving a new one.
    private Collection<LocalDate> firstSolvedDates(JsonNode submissions) {
        Map<String, LocalDate> firstSolved = new HashMap<>();
        for (JsonNode submission : submissions) {
            // the verdict is missing while a submission is still being judged
            if (submission.path("verdict").asString("").equals("OK")) {
                // the API does not guarantee any order, so keep the earlier of the two dates
                firstSolved.merge(problemKey(submission.get("problem")), toDate(submission, "creationTimeSeconds"),
                        (a, b) -> a.isBefore(b) ? a : b);
            }
        }
        return firstSolved.values();
    }

    // Problems from archives such as acmsguru have a problemsetName instead of a contestId.
    private String problemKey(JsonNode problem) {
        String group = problem.has("contestId")
                ? problem.get("contestId").asString()
                : problem.path("problemsetName").asString("");
        return group + "/" + problem.get("index").asString();
    }

    private LocalDate toDate(JsonNode item, String timeField) {
        return LocalDate.ofInstant(Instant.ofEpochSecond(item.get(timeField).asLong()), ZoneId.systemDefault());
    }

    private List<Contribution> countPerDay(Collection<LocalDate> dates, Category category, LocalDate from, LocalDate to) {
        Map<LocalDate, Long> counts = dates.stream()
                .filter(date -> !date.isBefore(from) && !date.isAfter(to))
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));

        return counts.entrySet().stream()
                .map(entry -> new Contribution(entry.getKey(), source(), category, entry.getValue()))
                .toList();
    }

    private JsonNode sendRequest(String method) throws IOException, InterruptedException {
        URI uri = URI.create(baseUri + "/" + method + "?handle=" + URLEncoder.encode(handle, StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        JsonNode tree;
        try {
            tree = objectMapper.readTree(response.body());
        } catch (JacksonException e) {
            // for example an HTML error page while Codeforces is down
            throw new IOException("Codeforces API returned no valid JSON, status code: " + response.statusCode(), e);
        }

        // An unknown handle gives a 400 whose body explains why, so read the comment in both cases.
        if (response.statusCode() != 200 || !tree.path("status").asString("").equals("OK")) {
            throw new IOException("Codeforces API error, status code: " + response.statusCode()
                    + ", comment: " + tree.path("comment").asString("none"));
        }
        return tree.get("result");
    }
}

package com.dev.tracker.fetching;

import com.dev.tracker.domain.Category;
import com.dev.tracker.domain.Contribution;
import com.dev.tracker.domain.Source;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodeforcesFetcherTest {
    private static final LocalDate DAY = LocalDate.of(2026, 10, 10);
    private static final String PROBLEM_A = "\"contestId\": 2286, \"index\": \"A\"";

    private final HttpClient client = HttpClient.newHttpClient();
    private HttpServer server;
    private CodeforcesFetcher fetcher;

    @BeforeEach
    void setup() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.start();
        URI baseUri = URI.create("http://localhost:" + server.getAddress().getPort() + "/api");
        fetcher = new CodeforcesFetcher("test_user", baseUri, client, Duration.ZERO);
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void shouldCountSubmissionsFromTheWholeDayAndNothingOutsideIt() throws Exception {
        respondWithSubmissions(
                submission("2026-10-09T23:59:59", "WRONG_ANSWER", PROBLEM_A), // one second too early
                submission("2026-10-10T00:00:00", "WRONG_ANSWER", PROBLEM_A),
                submission("2026-10-10T23:59:59", "WRONG_ANSWER", PROBLEM_A),
                submission("2026-10-11T00:00:00", "WRONG_ANSWER", PROBLEM_A)  // one second too late
        );

        // wrong answers are submissions, but not solved problems
        assertEquals(List.of(row(DAY, Category.SUBMISSIONS, 2)), fetcher.fetch(DAY, DAY));
    }

    @Test
    void shouldCountProblemAsSolvedOnlyOnItsFirstAcceptedDay() throws Exception {
        // the earliest one is in the middle, because the API does not guarantee any order
        respondWithSubmissions(
                submission("2026-10-11T12:00:00", "OK", PROBLEM_A),
                submission("2026-10-10T12:00:00", "OK", PROBLEM_A),
                submission("2026-10-12T12:00:00", "OK", PROBLEM_A)
        );

        assertEquals(List.of(row(DAY, Category.SOLVED, 1)), fetchOnly(Category.SOLVED, DAY, DAY.plusDays(2)));
    }

    @Test
    void shouldNotCountProblemAsSolvedWhenItWasFirstSolvedBeforeTheRange() throws Exception {
        respondWithSubmissions(
                submission("2026-10-10T12:00:00", "OK", PROBLEM_A),
                submission("2024-03-05T12:00:00", "OK", PROBLEM_A)
        );

        assertEquals(List.of(), fetchOnly(Category.SOLVED, DAY, DAY));
    }

    @Test
    void shouldTellProblemsApartByContestOrProblemsetAndIndex() throws Exception {
        respondWithSubmissions(
                submission("2026-10-10T10:00:00", "OK", PROBLEM_A),
                submission("2026-10-10T11:00:00", "OK", "\"contestId\": 2286, \"index\": \"B\""),
                submission("2026-10-10T12:00:00", "OK", "\"contestId\": 2287, \"index\": \"A\""),
                submission("2026-10-10T13:00:00", "OK", "\"problemsetName\": \"acmsguru\", \"index\": \"112\""),
                submission("2026-10-10T14:00:00", "OK", "\"problemsetName\": \"acmsguru\", \"index\": \"112\"")
        );

        assertEquals(List.of(row(DAY, Category.SOLVED, 4)), fetchOnly(Category.SOLVED, DAY, DAY));
    }

    @Test
    void shouldCountSubmissionWithoutVerdictOnlyAsSubmission() throws Exception {
        respondWithSubmissions("{\"creationTimeSeconds\": %d, \"problem\": {%s}}"
                .formatted(epochSeconds("2026-10-10T12:00:00"), PROBLEM_A));

        assertEquals(List.of(row(DAY, Category.SUBMISSIONS, 1)), fetcher.fetch(DAY, DAY));
    }

    @Test
    void shouldCountContestsInsideTheRange() throws Exception {
        respond("/api/user.status", 200, ok());
        respond("/api/user.rating", 200, ok(contest("2026-10-09T18:00:00"), contest("2026-10-10T18:00:00")));

        assertEquals(List.of(row(DAY, Category.CONTESTS, 1)), fetcher.fetch(DAY, DAY));
    }

    @Test
    void shouldReturnEmptyListWhenThereAreNoSubmissionsAndNoContests() throws Exception {
        respondWithSubmissions();

        assertEquals(List.of(), fetcher.fetch(DAY, DAY));
    }

    @Test
    void shouldSendTheHandle() throws Exception {
        AtomicReference<String> query = new AtomicReference<>();
        respond("/api/user.rating", 200, ok());
        server.createContext("/api/user.status", exchange -> {
            query.set(exchange.getRequestURI().getQuery());
            byte[] body = ok().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });

        fetcher.fetch(DAY, DAY);

        assertEquals("handle=test_user", query.get());
    }

    @Test
    void shouldThrowWithTheApiCommentWhenHandleIsUnknown() {
        respond("/api/user.status", 400, "{\"status\": \"FAILED\", \"comment\": \"handle: User not found\"}");

        IOException exception = assertThrows(IOException.class, () -> fetcher.fetch(DAY, DAY));

        assertTrue(exception.getMessage().contains("handle: User not found"));
    }

    @Test
    void shouldThrowWhenStatusIsFailedEvenIfTheCodeIs200() {
        respond("/api/user.status", 200, "{\"status\": \"FAILED\", \"comment\": \"Call limit exceeded\"}");

        assertThrows(IOException.class, () -> fetcher.fetch(DAY, DAY));
    }

    @Test
    void shouldThrowIOExceptionWhenResponseIsNotJson() {
        respond("/api/user.status", 503, "<html>Codeforces is temporarily unavailable</html>");

        IOException exception = assertThrows(IOException.class, () -> fetcher.fetch(DAY, DAY));

        assertTrue(exception.getMessage().contains("503"));
    }

    private List<Contribution> fetchOnly(Category category, LocalDate from, LocalDate to) throws Exception {
        return fetcher.fetch(from, to).stream()
                .filter(contribution -> contribution.category() == category)
                .toList();
    }

    private Contribution row(LocalDate date, Category category, long count) {
        return new Contribution(date, Source.CODEFORCES, category, count);
    }

    private void respondWithSubmissions(String... submissions) {
        respond("/api/user.status", 200, ok(submissions));
        respond("/api/user.rating", 200, ok());
    }

    private void respond(String path, int statusCode, String json) {
        server.createContext(path, exchange -> {
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(statusCode, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
    }

    private String ok(String... items) {
        return "{\"status\": \"OK\", \"result\": [" + String.join(",", items) + "]}";
    }

    private String submission(String localTime, String verdict, String problem) {
        return "{\"creationTimeSeconds\": %d, \"verdict\": \"%s\", \"problem\": {%s}}"
                .formatted(epochSeconds(localTime), verdict, problem);
    }

    private String contest(String localTime) {
        return "{\"contestId\": 2286, \"ratingUpdateTimeSeconds\": %d}".formatted(epochSeconds(localTime));
    }

    // The fetcher uses the computer's zone, so the test does too. Then it passes on any machine.
    private long epochSeconds(String localTime) {
        return LocalDateTime.parse(localTime).atZone(ZoneId.systemDefault()).toEpochSecond();
    }
}

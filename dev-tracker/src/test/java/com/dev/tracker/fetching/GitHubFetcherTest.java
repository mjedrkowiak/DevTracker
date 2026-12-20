package com.dev.tracker.fetching;

import com.dev.tracker.domain.Category;
import com.dev.tracker.domain.Contribution;
import com.dev.tracker.domain.Source;
import com.sun.net.httpserver.HttpContext;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

class GitHubFetcherTest {
    private static final String issuesFirstPage = "/fixtures/IssuesFirstPage.json";
    private static final String issuesSecondPage = "/fixtures/IssuesSecondPage.json";
    private static final String graphQLError = "/fixtures/GraphQLError.json";
    private static final String issuesEmptyPage = "/fixtures/IssuesEmptyPage.json";
    private static final String commitsResponse = "/fixtures/GitHubCommitsResponse.json";
    private static final String commitsEmptyWindow = "/fixtures/GitHubCommitsEmptyWindow.json";
    private static final String TOKEN = "fake-token-123";

    private final HttpClient client = HttpClient.newHttpClient();
    private HttpServer server;
    private HttpContext context;
    private GithubFetcher fetcher;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setup() throws IOException, URISyntaxException {

        server = HttpServer.create(new InetSocketAddress(0), 0);
        context = server.createContext("/graphql");
        URI resourcePath = new URI("http://localhost:" + server.getAddress().getPort() + "/graphql");
        fetcher = new GithubFetcher(TOKEN, resourcePath, client);
        objectMapper = new ObjectMapper();

        server.start();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void fetchingIssuesWhenThereAreNoIssuesShouldReturnEmptyList() throws IOException, InterruptedException {
        context.setHandler(httpExchange -> {
            try(InputStream fixture = GithubFetcher.class.getResourceAsStream(issuesEmptyPage);
                OutputStream out = httpExchange.getResponseBody()) {
                httpExchange.sendResponseHeaders(200, 0);
                fixture.transferTo(out);
            }
        });

        List<Contribution> actual = fetcher.fetchContributions(
                LocalDateTime.of(2025, 12, 20, 0, 0),
                LocalDateTime.of(2026, 12, 20, 0, 0),
                Category.ISSUES
        );

        assertEquals(Collections.emptyList(), actual);

    }

    @Test
    void fetchingIssuesFromRealServerShouldReturnContributionsList() throws Exception {
        context.setHandler((httpExchange) -> {
            try(InputStream in = httpExchange.getRequestBody();) {
                String requestBody = new String(in.readAllBytes(), StandardCharsets.UTF_8);

                JsonNode tree = objectMapper.readTree(requestBody);
                JsonNode variables = tree.get("variables");
                if(!variables.has("cursor")) {
                    try(OutputStream out = httpExchange.getResponseBody();) {

                        httpExchange.sendResponseHeaders(200,0);
                        out.write(GithubFetcher.class.getResourceAsStream(issuesFirstPage).readAllBytes());
                    }

                } else if(variables.get("cursor").asString().equals("nextPage")) {
                    try(OutputStream out = httpExchange.getResponseBody();) {

                        httpExchange.sendResponseHeaders(200, 0);
                        out.write(GithubFetcher.class.getResourceAsStream(issuesSecondPage).readAllBytes());
                    }
                }
            }
        });
        List<Contribution> expected = List.of(
                new Contribution(LocalDate.of(2026, 11, 28), Source.GITHUB, Category.ISSUES, 1),
                new Contribution(LocalDate.of(2026, 12, 13), Source.GITHUB, Category.ISSUES, 1),
                new Contribution(LocalDate.of(2026, 12, 13), Source.GITHUB, Category.ISSUES, 1),
                new Contribution(LocalDate.of(2026, 10, 5), Source.GITHUB, Category.ISSUES, 1),
                new Contribution(LocalDate.of(2026, 9, 17), Source.GITHUB, Category.ISSUES, 1),
                new Contribution(LocalDate.of(2026, 7, 1), Source.GITHUB, Category.ISSUES, 1)
        );

        List<Contribution> actual = fetcher.fetchContributions(
                LocalDateTime.of(2025, 12, 20, 0, 0),
                LocalDateTime.of(2026, 12, 20, 0, 0),
                Category.ISSUES
        );

        assertEquals(expected, actual);
    }


    @Test
    void fetchingIssuesFromRealServerShouldThrowWhenResponseCodeIsNot200() {
        context.setHandler((httpExchange) -> {
                httpExchange.sendResponseHeaders(404, -1);
        });

        assertThrows(IOException.class,() -> fetcher.fetchContributions(
                LocalDateTime.of(2025, 12, 20, 0, 0),
                LocalDateTime.of(2026, 12, 20, 0, 0),
                Category.ISSUES
        ));
    }
    @Test
    void fetchingIssuesFromRealServerShouldThrowWhenGraphQLHasErrors() {
        // GraphQL errors come back with HTTP 200, so only the "errors" check can catch them.
        context.setHandler((httpExchange) -> {
            try(InputStream fixture = GithubFetcher.class.getResourceAsStream(graphQLError);
                OutputStream out = httpExchange.getResponseBody()) {
                httpExchange.sendResponseHeaders(200, 0);
                fixture.transferTo(out);
            }
        });

        IOException exception = assertThrows(IOException.class, () -> fetcher.fetchContributions(
                LocalDateTime.of(2025, 12, 20, 0, 0),
                LocalDateTime.of(2026, 12, 20, 0, 0),
                Category.ISSUES
        ));

        assertEquals(
                "GitHub GraphQL error: Field 'occuredAt' doesn't exist on type 'CreatedIssueContribution'",
                exception.getMessage()
        );
    }

    @Test
    void fetchingCommitsForAYearShouldQueryFourWindowsAndUseCommitCount() throws Exception {
        List<String> requestedWindows = new CopyOnWriteArrayList<>();

        context.setHandler((httpExchange) -> {
            try(InputStream in = httpExchange.getRequestBody()) {
                JsonNode variables = objectMapper.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8)).get("variables");
                String from = variables.get("from").asString();
                requestedWindows.add(from + " -> " + variables.get("to").asString());

                String fixturePath = from.equals("2026-09-20T00:00:00Z") ? commitsResponse : commitsEmptyWindow;
                try(InputStream fixture = GithubFetcher.class.getResourceAsStream(fixturePath);
                    OutputStream out = httpExchange.getResponseBody()) {
                    httpExchange.sendResponseHeaders(200, 0);
                    fixture.transferTo(out);
                }
            }
        });

        List<Contribution> actual = fetcher.fetchCommits(
                LocalDateTime.of(2025, 12, 20, 0, 0),
                LocalDateTime.of(2026, 12, 20, 0, 0)
        );

        assertEquals(List.of(
                "2025-12-20T00:00:00Z -> 2026-03-19T23:59:59Z",
                "2026-03-20T00:00:00Z -> 2026-06-19T23:59:59Z",
                "2026-06-20T00:00:00Z -> 2026-09-19T23:59:59Z",
                "2026-09-20T00:00:00Z -> 2026-12-20T00:00:00Z"
        ), requestedWindows);

        assertEquals(List.of(
                new Contribution(LocalDate.of(2026, 12, 13), Source.GITHUB, Category.COMMITS, 4),
                new Contribution(LocalDate.of(2026, 11, 2), Source.GITHUB, Category.COMMITS, 2),
                new Contribution(LocalDate.of(2026, 12, 13), Source.GITHUB, Category.COMMITS, 1)
        ), actual);
    }

    @ParameterizedTest(name = "{0} is read from {1}")
    @CsvSource({
            "ISSUES,        issueContributions",
            "PULL_REQUESTS, pullRequestContributions",
            "REVIEWS,       pullRequestReviewContributions"
    })
    void fetchingEachCategoryShouldUseItsOwnQueryAndResponseField(Category category, String field) throws Exception {
        AtomicReference<String> sentQuery = new AtomicReference<>();

        context.setHandler((httpExchange) -> {
            try(InputStream in = httpExchange.getRequestBody()) {
                JsonNode request = objectMapper.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                sentQuery.set(request.get("query").asString());
            }

            String response = """
                    {"data": {"viewer": {"contributionsCollection": {"%s": {
                        "nodes": [{"occurredAt": "2026-12-13T10:15:30Z"}],
                        "pageInfo": {"hasNextPage": false, "endCursor": "end"}
                    }}}}}
                    """.formatted(field);

            try(OutputStream out = httpExchange.getResponseBody()) {
                httpExchange.sendResponseHeaders(200, 0);
                out.write(response.getBytes(StandardCharsets.UTF_8));
            }
        });

        List<Contribution> actual = fetcher.fetchContributions(
                LocalDateTime.of(2025, 12, 20, 0, 0),
                LocalDateTime.of(2026, 12, 20, 0, 0),
                category
        );

        assertTrue(sentQuery.get().contains(field), "query should ask for " + field);
        assertEquals(List.of(new Contribution(LocalDate.of(2026, 12, 13), Source.GITHUB, category, 1)), actual);
    }

    @Test
    void fetchingShouldSendTheTokenAsBearerAuthorization() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();

        context.setHandler((httpExchange) -> {
            authorization.set(httpExchange.getRequestHeaders().getFirst("Authorization"));

            try(InputStream fixture = GithubFetcher.class.getResourceAsStream(issuesEmptyPage);
                OutputStream out = httpExchange.getResponseBody()) {
                httpExchange.sendResponseHeaders(200, 0);
                fixture.transferTo(out);
            }
        });

        fetcher.fetchContributions(
                LocalDateTime.of(2025, 12, 20, 0, 0),
                LocalDateTime.of(2026, 12, 20, 0, 0),
                Category.ISSUES
        );

        assertEquals("bearer " + TOKEN, authorization.get());
    }

    @Test
    void failedRequestShouldNotLeakTheTokenInTheErrorMessage() {
        context.setHandler((httpExchange) -> {
            byte[] body = "{\"message\": \"Bad credentials\"}".getBytes(StandardCharsets.UTF_8);
            try(OutputStream out = httpExchange.getResponseBody()) {
                httpExchange.sendResponseHeaders(401, body.length);
                out.write(body);
            }
        });

        IOException exception = assertThrows(IOException.class, () -> fetcher.fetchContributions(
                LocalDateTime.of(2025, 12, 20, 0, 0),
                LocalDateTime.of(2026, 12, 20, 0, 0),
                Category.ISSUES
        ));

        assertFalse(exception.getMessage().contains(TOKEN), "error message must never contain the token");
    }
}

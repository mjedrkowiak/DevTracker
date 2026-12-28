package com.dev.tracker.fetching;

import com.dev.tracker.domain.Category;
import com.dev.tracker.domain.Contribution;
import com.dev.tracker.domain.Source;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class GithubFetcher implements Fetcher {

    private final String token;
    private final URI endpoint;
    private final HttpClient client;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private static final String ISSUES_QUERY_FILE = "/issues-query.graphql";
    private static final String PR_QUERY_FILE = "/pull-request-query.graphql";
    private static final String REVIEW_QUERY_FILE = "/reviews-query.graphql";
    private static final String COMMITS_QUERY_FILE = "/commits-query.graphql";

    public GithubFetcher(String token, URI endpoint, HttpClient client) {
        this.token = token;
        this.endpoint = endpoint;
        this.client = client;

    }


    @Override
    public Source source() {
        return Source.GITHUB;
    }

    @Override
    public List<Contribution> fetch(LocalDate from, LocalDate to) throws InterruptedException, IOException {
        List<Contribution> contributions = new ArrayList<>();

        LocalDateTime fromWithTime = from.atStartOfDay();
        LocalDateTime toWithTime = to.atStartOfDay().plusDays(1).minusSeconds(1);

        contributions.addAll(fetchContributions(fromWithTime, toWithTime, Category.ISSUES));
        contributions.addAll(fetchContributions(fromWithTime, toWithTime, Category.PULL_REQUESTS));
        contributions.addAll(fetchContributions(fromWithTime, toWithTime, Category.REVIEWS));
        contributions.addAll(fetchCommits(fromWithTime, toWithTime));

        return contributions;
    }
    List<Contribution> fetchCommits(LocalDateTime from, LocalDateTime to) throws IOException, InterruptedException {
        List<Contribution> contributions = new ArrayList<>();
        String queryFile = COMMITS_QUERY_FILE;
        String repositoriesPath = "/data/viewer/contributionsCollection/commitContributionsByRepository";

        // Every boundary is computed from `from`, so nothing drifts from window to window.
        // A window ends 1 s before the next one starts, because GitHub's `to` is inclusive.
        for(int i = 0; from.plusMonths(3L * i).isBefore(to); i++) {

            LocalDateTime windowStart = from.plusMonths(3L * i);
            LocalDateTime nextWindowStart = from.plusMonths(3L * (i + 1));
            LocalDateTime windowEnd = nextWindowStart.isBefore(to) ? nextWindowStart.minusSeconds(1) : to;

            JsonNode tree = sendQuery(queryFile, windowStart, windowEnd, null);

            JsonNode repositories = tree.at(repositoriesPath);
            for(JsonNode repo: repositories.asArray()) {
                for(JsonNode node: repo.at("/contributions/nodes").asArray()) {
                    String occurredAt = node.get("occurredAt").asString();
                    LocalDate contributionDate = LocalDate.ofInstant(Instant.parse(occurredAt), ZoneOffset.UTC);

                    contributions.add(new Contribution(contributionDate, Source.GITHUB, Category.COMMITS, node.get("commitCount").asLong()));
                }
            }
        }

        return contributions;
    }
    List<Contribution> fetchContributions(LocalDateTime from, LocalDateTime to, Category category) throws IOException, InterruptedException {

        List<Contribution> contributions = new ArrayList<>();
        String queryFile = getQueryFileFromCategory(category);
        String contributionsPath = getContributionsPointerFromCategory(category);

        String cursor = null;
        boolean hasNextPage = true;

        while(hasNextPage) {

            JsonNode tree = sendQuery(queryFile, from, to, cursor);
            JsonNode contributionsPointer = tree.at(contributionsPath);

            ArrayNode nodes = contributionsPointer.get("nodes").asArray();
            for(JsonNode node: nodes) {
                String occurredAt = node.get("occurredAt").asString();

                LocalDate contributionDate = LocalDate.ofInstant(Instant.parse(occurredAt), ZoneOffset.UTC);
                contributions.add(new Contribution(contributionDate, Source.GITHUB, category, 1));
            }
            hasNextPage = contributionsPointer.get("pageInfo")
                    .get("hasNextPage")
                    .asBoolean();

            cursor = contributionsPointer.get("pageInfo")
                    .get("endCursor")
                    .asString();
        }

        return contributions;
    }

    String getContributionsPointerFromCategory(Category category) {
        String contributionsPointer = "/data/viewer/contributionsCollection/";

        String leaf = switch(category) {
            case ISSUES -> "issueContributions";
            case PULL_REQUESTS -> "pullRequestContributions";
            case REVIEWS -> "pullRequestReviewContributions";
            default -> throw new IllegalArgumentException("This method should only be invoked for PRs, Reviews and Issues");
        };

        return contributionsPointer + leaf;
    }

    String getQueryFileFromCategory(Category category) {
        return switch(category) {
            case ISSUES ->  ISSUES_QUERY_FILE;
            case PULL_REQUESTS ->  PR_QUERY_FILE;
            case REVIEWS -> REVIEW_QUERY_FILE;
            default -> throw new IllegalArgumentException("This method should only be invoked for PRs, Reviews and Issues");
        };
    }

    JsonNode sendQuery(String queryFile, LocalDateTime from, LocalDateTime to, String cursor) throws IOException, InterruptedException {
        HttpRequest httpRequest = getHttpRequestFromQueryFile(queryFile, from, to, cursor);
        HttpResponse<String> response = client.send(httpRequest, HttpResponse.BodyHandlers.ofString());

        if(response.statusCode() != 200) {
            throw new IOException("GitHub API returned status code: " + response.statusCode());
        }

        JsonNode tree = objectMapper.readTree(response.body());

        if(tree.has("errors")) {
            throw new IOException("GitHub GraphQL error: " + tree.at("/errors/0/message").asString());
        }

        return tree;
    }

    HttpRequest getHttpRequestFromQueryFile(String queryFile, LocalDateTime from, LocalDateTime to, String cursor) {

        try(InputStream in = GithubFetcher.class.getResourceAsStream(queryFile)) {

            String queryValue = new String(in.readAllBytes());

            Map<String, Object> variables = new HashMap<>(Map.of(
                    "from", from.toInstant(ZoneOffset.UTC),
                    "to", to.toInstant(ZoneOffset.UTC)
            ));

            if(cursor != null) {
                variables.put("cursor", cursor);
            }

            Map<String, Object> body = Map.of(
                    "query", queryValue,
                    "variables", variables
            );
            return HttpRequest.newBuilder()
                    .timeout(Duration.ofSeconds(10))
                    .uri(endpoint)
                    .header("Content-Type", "application/json")
                    .header("Authorization", "bearer " + token)
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                    .build();

        } catch (IOException e) {
            throw new UncheckedIOException("Can't read the query file", e);
        }
    }
}

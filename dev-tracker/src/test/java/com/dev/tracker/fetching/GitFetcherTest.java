package com.dev.tracker.fetching;

import com.dev.tracker.domain.Category;
import com.dev.tracker.domain.Contribution;
import com.dev.tracker.domain.Source;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitFetcherTest {
    private static final String AUTHOR_EMAIL = "test@example.com";

    @TempDir
    private Path tempRepo = Path.of(System.getProperty("user.home"), "tempDir");

    private GitFetcher fetcher;

    @BeforeEach
    void setup() throws IOException, InterruptedException {
        fetcher = new GitFetcher(List.of(tempRepo), AUTHOR_EMAIL);
        git(tempRepo, "init");
    }

    @Test
    void shouldReturnOnlyCommitsFromOneDayWhenFromAndToAreTheSame() throws Exception {
        LocalDate day = LocalDate.of(2026, 10, 10);
        commit("2026-10-09T23:59:59"); // one second too early
        commit("2026-10-10T00:00:00");
        commit("2026-10-10T12:00:00");
        commit("2026-10-10T23:59:59");
        commit("2026-10-11T00:00:00"); // one second too late

        List<Contribution> actual = fetcher.fetch(day, day);

        assertEquals(List.of(new Contribution(day, Source.GIT, Category.COMMITS, 3)), actual);
    }

    @Test
    void shouldCountCommitsPerDayWhenThereAreManyCommitsOnManyDays() throws Exception {
        commit("2026-10-08T09:00:00");
        commit("2026-10-09T09:00:00");
        commit("2026-10-09T13:30:00");
        commit("2026-10-09T18:45:00");
        commit("2026-10-11T10:00:00");
        commit("2026-10-11T23:30:00");

        List<Contribution> actual = fetcher.fetch(LocalDate.of(2026, 10, 8), LocalDate.of(2026, 10, 11));

        List<Contribution> sorted = actual.stream()
                .sorted(Comparator.comparing(Contribution::date))
                .toList();
        assertEquals(List.of(
                new Contribution(LocalDate.of(2026, 10, 8), Source.GIT, Category.COMMITS, 1),
                new Contribution(LocalDate.of(2026, 10, 9), Source.GIT, Category.COMMITS, 3),
                new Contribution(LocalDate.of(2026, 10, 11), Source.GIT, Category.COMMITS, 2)
        ), sorted);
    }

    @Test
    void shouldNotCountCommitsFromAnotherAuthor() throws Exception {
        LocalDate day = LocalDate.of(2026, 10, 10);
        commit("2026-10-10T10:00:00");
        commit(tempRepo, "someone.else@example.com", "2026-10-10T12:00:00");

        List<Contribution> actual = fetcher.fetch(day, day);

        assertEquals(List.of(new Contribution(day, Source.GIT, Category.COMMITS, 1)), actual);
    }

    @Test
    void shouldThrowWhenFolderIsNotARepository(@TempDir Path notARepo) {
        LocalDate day = LocalDate.of(2026, 10, 10);
        GitFetcher brokenFetcher = new GitFetcher(List.of(notARepo), AUTHOR_EMAIL);

        IOException exception = assertThrows(IOException.class, () -> brokenFetcher.fetch(day, day));

        assertTrue(exception.getMessage().contains(notARepo.toString()));
    }

    @Test
    void shouldReturnEmptyListWhenRepositoryHasNoCommits() throws Exception {
        LocalDate day = LocalDate.of(2026, 10, 10);

        assertEquals(List.of(), fetcher.fetch(day, day));
    }

    @Test
    void shouldReturnCommitsFromAllRepositories(@TempDir Path secondRepo) throws Exception {
        LocalDate firstDay = LocalDate.of(2026, 10, 10);
        LocalDate secondDay = LocalDate.of(2026, 10, 11);
        git(secondRepo, "init");
        commit(tempRepo, AUTHOR_EMAIL, "2026-10-10T12:00:00");
        commit(secondRepo, AUTHOR_EMAIL, "2026-10-11T12:00:00");
        GitFetcher twoRepoFetcher = new GitFetcher(List.of(tempRepo, secondRepo), AUTHOR_EMAIL);

        List<Contribution> actual = twoRepoFetcher.fetch(firstDay, secondDay);

        // repositories are read in the order they were given
        assertEquals(List.of(
                new Contribution(firstDay, Source.GIT, Category.COMMITS, 1),
                new Contribution(secondDay, Source.GIT, Category.COMMITS, 1)
        ), actual);
    }

    @Test
    void shouldCountCommitsFromOtherBranches() throws Exception {
        LocalDate day = LocalDate.of(2026, 10, 10);
        commit("2026-10-10T10:00:00");
        git(tempRepo, "checkout", "-b", "feature");
        commit("2026-10-10T12:00:00");
        git(tempRepo, "checkout", "-"); // back to the first branch, which has only one commit

        List<Contribution> actual = fetcher.fetch(day, day);

        assertEquals(List.of(new Contribution(day, Source.GIT, Category.COMMITS, 2)), actual);
    }

    @ParameterizedTest
    @CsvSource(value = {
            "null, 2026-10-10",
            "2026-10-10, null",
            "null, null"
    }, nullValues = "null")
    void shouldThrowListWhenToOrFromIsNull(LocalDate from, LocalDate to) {
        assertThrows(NullPointerException.class, () -> fetcher.fetch(from, to));
    }

    @Test
    void shouldReturnEmptyListWhenToIsBeforeFrom() throws Exception {
        LocalDate from = LocalDate.of(2026, 10, 11);
        LocalDate to = LocalDate.of(2026, 10, 10);

        List<Contribution> actualList = fetcher.fetch(from, to);
        assertEquals(List.of(), actualList);
    }

    private void commit(String date) throws IOException, InterruptedException {
        commit(tempRepo, AUTHOR_EMAIL, date);
    }

    private void commit(Path repo, String authorEmail, String date) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(
                "git",
                "-C", repo.toString(),
                "-c", "commit.gpgsign=false",
                "commit",
                "--allow-empty",
                "-m", "test commit"
        );
        builder.environment().putAll(Map.of(
                "GIT_AUTHOR_NAME", "Test",
                "GIT_AUTHOR_EMAIL", authorEmail,
                "GIT_AUTHOR_DATE", date,
                "GIT_COMMITTER_NAME", "Test",
                "GIT_COMMITTER_EMAIL", authorEmail,
                "GIT_COMMITTER_DATE", date
        ));
        run(builder);
    }

    private void git(Path repo, String... arguments) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of("git", "-C", repo.toString()));
        command.addAll(List.of(arguments));
        run(new ProcessBuilder(command));
    }

    private void run(ProcessBuilder builder) throws IOException, InterruptedException {
        Process process = builder.redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

        if (!process.waitFor(5, TimeUnit.SECONDS)) {
            throw new IOException("Command did not finish in 5 seconds: " + builder.command());
        }
        if (process.exitValue() != 0) {
            throw new IOException("Command failed: " + builder.command() + "\n" + output);
        }
    }
}

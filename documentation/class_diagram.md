# Class Diagram

```mermaid
---
title: DevTracker
---
classDiagram
    Contribution "*" --> "1" Source
    Contribution "*" --> "1" Category
    StatsCalculator ..> Contribution: reads
    StatsCalculator ..> PeriodStats: creates

    GithubFetcher ..|> Fetcher: implements
    GitFetcher ..|> Fetcher: implements
    CodeforcesFetcher ..|> Fetcher: implements
    Fetcher ..> Contribution: returns
    Refresher "1" --> "*" Fetcher: runs
    Refresher --> ContributionStore: writes
    Refresher ..> FetchResult: creates
    ContributionStore "1" --> "*" FetchResult
    FetchResult "1" --> "*" Contribution


    App "1" --> "*" AppScreen : switches between
    StreakGridScreen ..|> AppScreen
    StatsScreen ..|> AppScreen

    StreakGridScreen *-- StreakGridScreenState
    StreakGridScreen *-- StreakGridComponent
    StatsScreen *-- StatsScreenState
    StatsScreenState --> Period
    StreakGridScreenState --> Source
    StreakGridScreenState --> Category

    StreakGridComponent --|> AbstractComponent : extends

    StreakGridScreen --> ContributionStore : reads
    StatsScreen --> ContributionStore : reads
    StreakGridScreen ..> StatsCalculator : uses
    StatsScreen ..> StatsCalculator : uses



    class Contribution {
        <<record>>
        - date LocalDate
        - source Source
        - category Category
        - count long
    }

    class PeriodStats {
        <<record>>
        - startDate: LocalDate
        - endDate: LocalDate
        - totalContributions long
        - activeDays int
        - totalDays int
        - mostActiveDay LocalDate
        + activeDaysPercent() double
        + percentChangeFrom(PeriodStats previous) int
    }

    class StatsCalculator {
        + dailyCounts(List~Contribution~ rows) Map $
        + currentStreak(Map counts, LocalDate today) int $
        + longestStreak(Map counts) int $
        + periodStats(Map counts, LocalDate start, LocalDate end) PeriodStats $
    }

    class Source {
        <<enumeration>>
        GITHUB
        GIT
        CODEFORCES

    }
    class Category {
        <<enumeration>>
        COMMITS
        PULL_REQUESTS
        ISSUES
        SOLVED
        SUBMISSIONS
        CONTESTS
        REVIEWS
    }

    class Fetcher {
        <<interface>>
        + source() Source
        + fetch() List~Contribution~
    }
    class GithubFetcher {
        - token String
        - endpoint URI
        - http HttpClient
    
    }
    class GitFetcher {
        - repos List~Path~
        - authorEmails List~String~
    }
    class CodeforcesFetcher {
        - handle String
        - baseUri URI
        - httpClient HttpClient
    }
    class FetchResult {
        <<record>>
        - contributions List~Contribution~
        - error String
        - fetchedAt Instant
    }


    class Refresher {
        - fetchers List~Fetcher~
        - contributionStore ContributionStore
        + runFetchers()
    }

    class ContributionStore {
        - results Map~Source, FetchResult~
        - listeners List~Runnable~
        - notifyListeners()
        + addListener(Runnable listener)
        + removeListener(Runnable listener)
        + put(Source s, FetchResult r)
        + get(Source s) FetchResult
    }



    class AppScreen {
        <<interface>>
        + component() Component
        + reload()
        + handleKey(KeyStroke key) boolean
    }

    class App {
        - gui: MultiWindowTextGUI
        - screens: List~AppScreen~
        - current: AppScreen
        - refreshNow: Runnable
        + run()
        - show(AppScreen screen)
    }

    class StreakGridScreen {
        - store: ContributionStore
        - state: StreakGridScreenState
        - grid: StreakGridComponent
        + component() Component
        + reload()
        + handleKey(KeyStroke key) boolean
        - everythingExceptLocalGit() List~Contribution~
    }

    class StatsScreen {
        - store: ContributionStore
        - state: StatsScreenState
        + component() Component
        + reload()
        + handleKey(KeyStroke key) boolean
    }

    class StreakGridScreenState {
        <<record>>
        - source: Source
        - category: Category
        + EVERYTHING: StreakGridScreenState$
        + isEverything() boolean
    }

    class StatsScreenState {
        <<record>>
        - period Period
    }

    class Period {
        <<enumeration>>
        WEEK
        MONTH
    }

    class StreakGridComponent {
        - counts Map
        + setData(Map counts)
    }

    class AbstractComponent~T~ {
        <<Lanterna>>
    }
```

```
```

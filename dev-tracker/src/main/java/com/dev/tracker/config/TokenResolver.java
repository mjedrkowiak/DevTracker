package com.dev.tracker.config;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

public class TokenResolver {

    static final String ENV_VAR = "GITHUB_PAT";

    public Optional<String> resolve() {
        String token = System.getenv(ENV_VAR);

        if(token == null || token.isBlank()) {
            try {

                Process process = new ProcessBuilder("gh", "auth", "token").start();

                if(!process.waitFor(5, TimeUnit.SECONDS)) {
                    process.destroy();

                } else {
                    try(BufferedReader reader = process.inputReader()) {
                        token = reader.readLine();
                    }

                }

            } catch (IOException | InterruptedException e) {
                return Optional.empty();
            }
        }

        return Optional.ofNullable(token)
                .map(String::trim)
                .filter(t -> !t.isBlank());
    }
}

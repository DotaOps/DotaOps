package si.um.feri.dotaops.backend.integration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The metric names the alert rules and the dashboard in {@code ops/observability} read (#184), taken from the files
 * themselves, so a renamed metric breaks a test instead of an alert. Outbound HTTP metrics are left out: their series
 * appear only after the first call to OpenDota, Steam, Resend or Discord.
 */
final class ObservabilityContract {

    static final List<Path> FILES = List.of(
            Path.of("..", "ops", "observability", "prometheus", "dotaops-rules.yml"),
            Path.of("..", "ops", "observability", "grafana", "dotaops-backend.json"));

    private static final Pattern METRIC = Pattern.compile(
            "\\b((?:dotaops|http_server_requests|http_client_requests|hikaricp|jvm|process|system)_[a-z0-9_]+)\\b");

    static final Set<String> METRICS = load();

    private ObservabilityContract() {
    }

    private static Set<String> load() {
        Set<String> metrics = new TreeSet<>();
        for (Path file : FILES) {
            String text;
            try {
                text = Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException exception) {
                throw new IllegalStateException("Cannot read " + file.toAbsolutePath(), exception);
            }
            Matcher matcher = METRIC.matcher(text);
            while (matcher.find()) {
                String metric = matcher.group(1);
                if (!metric.startsWith("http_client_requests_")) {
                    metrics.add(metric);
                }
            }
        }
        if (metrics.size() < 15) {
            throw new IllegalStateException("Found only " + metrics + " in " + FILES);
        }
        return metrics;
    }
}

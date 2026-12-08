package si.um.feri.dotaops.backend;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.platform.commons.support.AnnotationSupport;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 44. Razširi backend security, concurrency in recovery teste: the critical tests can be neither skipped in CI nor
 * timing-based. CI runs the database suite with {@code -Dtest=*IntegrationTest} against a fresh Postgres, so a database
 * test must carry that name and the integration profile; no test may wait with a sleep, be disabled, or skip itself with
 * an assumption. {@code .github/workflows/backend-ci.yml} also fails when the integration run reports a skipped test or
 * misses a class.
 */
class TestSuiteHygieneTest {

    private static final Path TEST_SOURCES = Path.of("src", "test", "java");
    private static final String SELF = TestSuiteHygieneTest.class.getSimpleName() + ".java";

    /** Built from parts so this file does not match its own rules. */
    private static final Pattern FORBIDDEN = Pattern.compile(String.join("|",
            "Thread\\." + "sleep\\(",
            "TimeUnit\\.[A-Z]+\\." + "sleep\\(",
            "@" + "Disabled\\b",
            "@" + "DisabledIf",
            "\\bassume(True|False|That)\\(",
            "\\bassumingThat\\(",
            "Awaitility"));

    private static List<Path> testFiles;

    @BeforeAll
    static void collectTestSources() throws IOException {
        try (Stream<Path> files = Files.walk(TEST_SOURCES)) {
            testFiles = files.filter(path -> path.toString().endsWith(".java")).sorted().toList();
        }
    }

    @Test
    void testsNeitherSleepNorSkipThemselves() {
        List<String> offenders = testFiles.stream()
                .filter(path -> !path.getFileName().toString().equals(SELF))
                .flatMap(path -> lines(path).stream()
                        .filter(line -> FORBIDDEN.matcher(line).find())
                        .map(line -> TEST_SOURCES.relativize(path) + ": " + line.strip()))
                .toList();

        assertThat(offenders).as("sleeps, disabled tests and assumptions in test sources").isEmpty();
    }

    @Test
    void everyDatabaseTestRunsInTheCiIntegrationStep() {
        List<String> misnamed = testFiles.stream()
                .filter(path -> source(path).contains("named = \"SUPABASE_DB_URL\""))
                .map(path -> path.getFileName().toString())
                .filter(name -> !name.endsWith("IntegrationTest.java"))
                .toList();

        assertThat(misnamed).as("database tests that the -Dtest=*IntegrationTest step would never run").isEmpty();
    }

    /** Read the way Spring and JUnit read them, so a profile inherited from a support class counts. */
    @Test
    void everyIntegrationTestUsesTheIntegrationProfileAndTheDatabaseGuard() throws ClassNotFoundException {
        List<String> incomplete = new ArrayList<>();
        int checked = 0;
        for (Path path : testFiles) {
            if (!path.getFileName().toString().endsWith("IntegrationTest.java")) {
                continue;
            }
            Class<?> testClass = Class.forName(className(path));
            if (Modifier.isAbstract(testClass.getModifiers())) {
                continue;
            }
            checked++;
            ActiveProfiles profiles = AnnotatedElementUtils.findMergedAnnotation(testClass, ActiveProfiles.class);
            boolean integrationProfile = profiles != null && List.of(profiles.profiles()).contains("integration");
            boolean databaseGuard = AnnotationSupport.findAnnotation(testClass, EnabledIfEnvironmentVariable.class)
                    .filter(guard -> guard.named().equals("SUPABASE_DB_URL") && guard.matches().equals(".+"))
                    .isPresent();
            if (!integrationProfile || !databaseGuard) {
                incomplete.add(testClass.getSimpleName());
            }
        }

        assertThat(checked).isGreaterThan(40);
        assertThat(incomplete).as("integration tests without the integration profile or the database guard").isEmpty();
    }

    private static String className(Path path) {
        String relative = TEST_SOURCES.relativize(path).toString();
        return relative.substring(0, relative.length() - ".java".length()).replace(path.getFileSystem().getSeparator(), ".");
    }

    private static String source(Path path) {
        return String.join("\n", lines(path));
    }

    private static List<String> lines(Path path) {
        try {
            return Files.readAllLines(path, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read " + path, exception);
        }
    }
}

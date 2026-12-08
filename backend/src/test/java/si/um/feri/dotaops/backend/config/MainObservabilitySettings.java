package si.um.feri.dotaops.backend.config;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

/**
 * Brings the observability settings of {@code src/main/resources/application.properties} into a test context (#184).
 * The test {@code application.properties} shadows the main one on the classpath, so without this the tests would
 * check Spring Boot's defaults instead of the health groups, exposure and buckets the backend really runs with. The
 * settings go in with the lowest precedence; a test's own properties still win.
 */
public class MainObservabilitySettings implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    static final Path MAIN_PROPERTIES = Path.of("src", "main", "resources", "application.properties");

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        context.getEnvironment().getPropertySources()
                .addLast(new MapPropertySource("main-observability-settings", load()));
    }

    static Map<String, Object> load() {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(MAIN_PROPERTIES, StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read " + MAIN_PROPERTIES.toAbsolutePath(), exception);
        }
        Map<String, Object> settings = new LinkedHashMap<>();
        for (String name : properties.stringPropertyNames()) {
            if (name.startsWith("management.") || name.startsWith("dotaops.observability.")) {
                settings.put(name, properties.getProperty(name));
            }
        }
        if (settings.isEmpty()) {
            throw new IllegalStateException("No management settings in " + MAIN_PROPERTIES.toAbsolutePath());
        }
        return settings;
    }
}

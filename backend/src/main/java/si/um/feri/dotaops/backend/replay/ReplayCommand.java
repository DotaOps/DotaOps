package si.um.feri.dotaops.backend.replay;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.Locale;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.common.audit.AuditActor;
import si.um.feri.dotaops.backend.common.audit.AuditContext;
import si.um.feri.dotaops.backend.config.properties.ReplayProperties;

/**
 * Runs the season replay and exits (profile {@code replay}). Usage is in {@code tools/replay/README.md}.
 * Exit code 0 when every linked game imported with the manifest's winner, 1 when the run failed, 2 when it finished
 * with games that did not import cleanly.
 */
@Component
@Profile("replay")
public class ReplayCommand implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReplayCommand.class);
    private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "[::1]", "host.docker.internal");

    private final ReplayLoader loader;
    private final ReplayProperties properties;
    private final ConfigurableApplicationContext context;
    private final String datasourceUrl;

    public ReplayCommand(
            ReplayLoader loader,
            ReplayProperties properties,
            ConfigurableApplicationContext context,
            @Value("${spring.datasource.url}") String datasourceUrl
    ) {
        this.loader = loader;
        this.properties = properties;
        this.context = context;
        this.datasourceUrl = datasourceUrl;
    }

    @Override
    public void run(ApplicationArguments args) {
        int exitCode;
        try {
            exitCode = AuditContext.runAs(
                    new AuditActor(null, null, AuditActor.SYSTEM_ROLE, AuditActor.ORIGIN_REPLAY, "replay-loader"),
                    () -> {
                        try {
                            return replay();
                        } catch (IOException exception) {
                            throw new UncheckedIOException(exception);
                        }
                    });
        } catch (RuntimeException exception) {
            LOGGER.error("Replay failed.", exception);
            exitCode = 1;
        }

        int code = exitCode;
        System.exit(SpringApplication.exit(context, (ExitCodeGenerator) () -> code));
    }

    private int replay() throws IOException {
        String host = databaseHost(datasourceUrl);
        if (!LOCAL_HOSTS.contains(host) && !properties.allowRemoteDatabase()) {
            LOGGER.error("Refusing to replay into the database on '{}'. The replay targets the local Supabase stack; "
                    + "set SUPABASE_DB_URL to it, or dotaops.replay.allow-remote-database=true on purpose.", host);
            return 1;
        }

        LOGGER.info("Replaying {} into the database on '{}'.", properties.manifestPath().toAbsolutePath().normalize(), host);
        ReplayManifest manifest = ReplayManifest.read(properties.manifestPath());
        ReplayReport report = loader.load(
                manifest, properties.leagues(), properties.organizerProfileId(), properties.maxImportPasses(),
                properties.reimport());
        report.lines().forEach(LOGGER::info);
        return report.clean() ? 0 : 2;
    }

    /** The host of a {@code jdbc:postgresql://host:port/db} URL, lower-cased; empty when it cannot be read. */
    static String databaseHost(String jdbcUrl) {
        if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:")) {
            return "";
        }

        try {
            String host = URI.create(jdbcUrl.substring("jdbc:".length())).getHost();
            return host == null ? "" : host.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException exception) {
            return "";
        }
    }
}

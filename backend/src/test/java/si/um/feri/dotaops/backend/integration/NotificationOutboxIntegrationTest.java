package si.um.feri.dotaops.backend.integration;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;
import si.um.feri.dotaops.backend.notification.repository.ClaimedNotification;
import si.um.feri.dotaops.backend.notification.repository.CreateNotificationCommand;
import si.um.feri.dotaops.backend.notification.repository.NotificationOutboxRepository;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxProcessor;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxWriter;
import si.um.feri.dotaops.backend.notification.web.NotificationOutboxProcessResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** #156: the outbox row commits with its change, is written once per event, and is delivered once. */
@SpringBootTest(classes = BackendApplication.class)
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class NotificationOutboxIntegrationTest extends PostgresIntegrationTestSupport {

    private static final Duration LEASE = Duration.ofMinutes(2);

    @Autowired
    private NotificationOutboxWriter writer;

    @Autowired
    private NotificationOutboxRepository repository;

    @Autowired
    private NotificationOutboxProcessor processor;

    private UUID recipientProfileId;

    @BeforeEach
    void seedRecipientAndDrainOtherTestsRows() {
        recipientProfileId = upsertProfile(UUID.randomUUID(), "player");
        // Rows other test classes queued would otherwise fill the claim batches these tests inspect.
        while (processor.processQueued().processedCount() > 0) {
            // keep draining
        }
    }

    @Test
    void aRolledBackChangeLeavesNoOutboxRow() {
        inRolledBackTransaction(() -> writer.enqueue(command("rollback", NotificationChannel.IN_APP)));

        assertThat(rowsForRecipient()).isZero();
    }

    @Test
    void theWriterRefusesToRunOutsideATransaction() {
        assertThatThrownBy(() -> writer.enqueue(command("no-transaction", NotificationChannel.IN_APP)))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(rowsForRecipient()).isZero();
    }

    @Test
    void theSameEventIsWrittenOnce() {
        Optional<NotificationOutbox> first = asBackend(() -> writer.enqueue(command("duplicate", NotificationChannel.IN_APP)));
        Optional<NotificationOutbox> second = asBackend(() -> writer.enqueue(command("duplicate", NotificationChannel.IN_APP)));
        Optional<NotificationOutbox> other = asBackend(() -> writer.enqueue(command("another", NotificationChannel.IN_APP)));

        assertThat(first).isPresent();
        assertThat(second).isEmpty();
        assertThat(other).isPresent();
        assertThat(rowsForRecipient()).isEqualTo(2);
    }

    /** Two workers poll at the same moment; every row is delivered exactly once. */
    @RepeatedTest(3)
    void twoWorkersNeverDeliverTheSameRow() throws Exception {
        int rows = 20;
        for (int index = 0; index < rows; index++) {
            int eventIndex = index;
            asBackend(() -> writer.enqueue(command("parallel-" + eventIndex, NotificationChannel.IN_APP)));
        }

        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<List<UUID>>> claims = new ArrayList<>();
            for (int worker = 0; worker < 2; worker++) {
                claims.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    List<UUID> claimed = new ArrayList<>();
                    for (ClaimedNotification claim : repository.claimDue(50, LEASE)) {
                        claimed.add(claim.notification().id());
                        repository.completeClaim(claim.notification().id(), claim.claimToken());
                    }
                    return claimed;
                }));
            }

            List<UUID> mine = jdbcTemplate.queryForList(
                    "select id from public.notification_outbox where recipient_profile_id = ?",
                    UUID.class,
                    recipientProfileId);
            List<UUID> claimedMine = new ArrayList<>();
            for (Future<List<UUID>> claim : claims) {
                claim.get(30, TimeUnit.SECONDS).stream().filter(mine::contains).forEach(claimedMine::add);
            }

            assertThat(claimedMine).hasSize(rows).doesNotHaveDuplicates();
        } finally {
            executor.shutdownNow();
        }

        assertThat(rowsForRecipientWithStatus("delivered")).isEqualTo(rows);
    }

    @Test
    void anExpiredClaimIsReclaimedAndTheOldTokenCanNoLongerFinishIt() {
        UUID id = asBackend(() -> writer.enqueue(command("lease", NotificationChannel.IN_APP))).orElseThrow().id();
        UUID firstToken = claimMine(id);

        jdbcTemplate.update(
                "update public.notification_outbox set lease_expires_at = now() - interval '1 second' where id = ?",
                id);
        UUID secondToken = claimMine(id);

        assertThat(secondToken).isNotEqualTo(firstToken);
        assertThat(repository.completeClaim(id, firstToken)).isFalse();
        assertThat(repository.completeClaim(id, secondToken)).isTrue();
        assertThat(rowsForRecipientWithStatus("delivered")).isOne();
    }

    /**
     * #176: a run that is close to the end of its lease gives back the rows it did not reach. Such a row is due at
     * once and has used no attempt, and only the claim that holds it can give it back.
     */
    @Test
    void aReleasedClaimGoesBackToTheQueueWithoutCountingAnAttempt() {
        UUID id = asBackend(() -> writer.enqueue(command("release", NotificationChannel.IN_APP))).orElseThrow().id();
        UUID token = claimMine(id);

        assertThat(repository.releaseClaim(id, UUID.randomUUID())).as("another claim's token").isFalse();
        assertThat(statusOf(id)).isEqualTo("processing");
        assertThat(repository.releaseClaim(id, token)).isTrue();

        assertThat(statusOf(id)).isEqualTo("queued");
        assertThat(jdbcTemplate.queryForObject(
                "select attempt_count from public.notification_outbox where id = ?", Integer.class, id)).isZero();
        assertThat(repository.releaseClaim(id, token)).as("a claim is released once").isFalse();
        assertThat(repository.completeClaim(id, token)).as("a released claim cannot finish the row").isFalse();

        UUID secondToken = claimMine(id);
        assertThat(secondToken).isNotEqualTo(token);
        assertThat(repository.completeClaim(id, secondToken)).isTrue();
        assertThat(statusOf(id)).isEqualTo("delivered");
    }

    @Test
    void aLiveClaimIsNotTakenByAnotherWorker() {
        UUID id = asBackend(() -> writer.enqueue(command("live-lease", NotificationChannel.IN_APP))).orElseThrow().id();
        claimMine(id);

        assertThat(repository.claimDue(50, LEASE))
                .extracting(claim -> claim.notification().id())
                .doesNotContain(id);
    }

    @Test
    void transientFailuresStopAtTheAttemptLimit() {
        UUID id = asBackend(() -> writer.enqueue(command("retry", NotificationChannel.IN_APP))).orElseThrow().id();

        for (int attempt = 1; attempt <= 3; attempt++) {
            UUID token = claimMine(id);
            assertThat(repository.failClaim(id, token, "timeout", false, OffsetDateTime.now(ZoneOffset.UTC), 3)).isTrue();
            String expected = attempt < 3 ? "queued" : "failed";
            assertThat(statusOf(id)).isEqualTo(expected);
        }

        assertThat(jdbcTemplate.queryForObject(
                "select attempt_count from public.notification_outbox where id = ?", Integer.class, id)).isEqualTo(3);
        assertThat(repository.claimDue(50, LEASE)).extracting(claim -> claim.notification().id()).doesNotContain(id);
    }

    /** #156 step 5: a channel without a working provider ends in 'failed', never 'delivered'. */
    @Test
    void anEmailRowWithoutAProviderFailsAndIsNeverDelivered() {
        UUID id = asBackend(() -> writer.enqueue(command("email", NotificationChannel.EMAIL))).orElseThrow().id();

        NotificationOutboxProcessResponse response = processor.processQueued();

        assertThat(response.processedCount()).isPositive();
        assertThat(statusOf(id)).isEqualTo("failed");
        assertThat(jdbcTemplate.queryForObject(
                "select last_error from public.notification_outbox where id = ?", String.class, id))
                .isEqualTo("Email delivery is not configured.");
    }

    private UUID claimMine(UUID id) {
        return repository.claimDue(50, LEASE).stream()
                .filter(claim -> claim.notification().id().equals(id))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Row " + id + " was not claimed"))
                .claimToken();
    }

    private String statusOf(UUID id) {
        return jdbcTemplate.queryForObject("select status::text from public.notification_outbox where id = ?",
                String.class, id);
    }

    private int rowsForRecipient() {
        return jdbcTemplate.queryForObject(
                "select count(*) from public.notification_outbox where recipient_profile_id = ?",
                Integer.class,
                recipientProfileId);
    }

    private int rowsForRecipientWithStatus(String status) {
        return jdbcTemplate.queryForObject(
                "select count(*) from public.notification_outbox where recipient_profile_id = ? and status::text = ?",
                Integer.class,
                recipientProfileId,
                status);
    }

    private CreateNotificationCommand command(String eventKey, NotificationChannel channel) {
        return new CreateNotificationCommand(
                recipientProfileId,
                NotificationType.SYSTEM,
                channel,
                "Test notification",
                "Outbox integration test.",
                Map.of("event", eventKey),
                null,
                "test:" + eventKey);
    }
}

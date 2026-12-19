package si.um.feri.dotaops.backend.notification.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.observability.CorrelationContext;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.domain.NotificationStatus;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;

@Repository
public class NotificationOutboxRepository {

    private static final TypeReference<Map<String, Object>> PAYLOAD_TYPE = new TypeReference<>() {
    };

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public NotificationOutboxRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Inserts the row unless one with the same event key already exists for the recipient and channel; then returns
     * empty and writes nothing.
     */
    @Transactional
    public Optional<NotificationOutbox> create(CreateNotificationCommand command) {
        OffsetDateTime nextAttemptAt = command.nextAttemptAt();
        return jdbcTemplate.query(
                        """
                        insert into public.notification_outbox (
                          recipient_profile_id,
                          type,
                          channel,
                          title,
                          message,
                          subject,
                          body,
                          payload,
                          status,
                          attempt_count,
                          attempts,
                          next_attempt_at,
                          available_at,
                          event_key,
                          correlation_id
                        )
                        values (
                          ?,
                          cast(? as public.dotaops_notification_type),
                          cast(? as public.dotaops_notification_channel),
                          ?,
                          ?,
                          ?,
                          ?,
                          cast(? as jsonb),
                          'queued',
                          0,
                          0,
                          coalesce(cast(? as timestamptz), now()),
                          coalesce(cast(? as timestamptz), now()),
                          ?,
                          ?
                        )
                        on conflict (recipient_profile_id, channel, event_key) where event_key is not null do nothing
                        """ + returningSql(),
                        this::mapNotification,
                        command.recipientProfileId(),
                        command.type().databaseValue(),
                        command.channel().databaseValue(),
                        command.title(),
                        command.message(),
                        command.title(),
                        command.message(),
                        toJson(command.payload()),
                        nextAttemptAt,
                        nextAttemptAt,
                        command.eventKey(),
                        CorrelationContext.current().orElse(null))
                .stream()
                .findFirst();
    }

    public List<NotificationOutbox> findInAppByRecipientProfileId(UUID recipientProfileId, int limit) {
        return jdbcTemplate.query(
                selectSql() + """
                where recipient_profile_id = ?
                  and channel = 'in_app'
                order by created_at desc, id desc
                limit ?
                """,
                this::mapNotification,
                recipientProfileId,
                limit);
    }

    /** One page of the recipient's in-app notifications, newest first (the inbox). */
    public List<NotificationOutbox> findInAppPage(UUID recipientProfileId, int offset, int size) {
        return jdbcTemplate.query(
                selectSql() + """
                where recipient_profile_id = ?
                  and channel = 'in_app'
                order by created_at desc, id desc
                limit ? offset ?
                """,
                this::mapNotification,
                recipientProfileId,
                size,
                offset);
    }

    /** The recipient's in-app notifications: all of them and the unread ones, in one statement. */
    public InAppCounts countInApp(UUID recipientProfileId) {
        return jdbcTemplate.queryForObject(
                """
                select
                  count(*) as total,
                  count(*) filter (where read_at is null) as unread
                from public.notification_outbox
                where recipient_profile_id = ?
                  and channel = 'in_app'
                """,
                (resultSet, rowNumber) -> new InAppCounts(resultSet.getLong("total"), resultSet.getLong("unread")),
                recipientProfileId);
    }

    public Optional<NotificationOutbox> findById(UUID notificationId) {
        return jdbcTemplate.query(
                        selectSql() + """
                        where id = ?
                        limit 1
                        """,
                        this::mapNotification,
                        notificationId)
                .stream()
                .findFirst();
    }

    @Transactional
    public Optional<NotificationOutbox> markRead(UUID notificationId, UUID recipientProfileId) {
        return jdbcTemplate.query(
                        """
                        update public.notification_outbox
                        set
                          read_at = coalesce(read_at, now()),
                          updated_at = now()
                        where id = ?
                          and recipient_profile_id = ?
                          and channel = 'in_app'
                        """ + returningSql(),
                        this::mapNotification,
                        notificationId,
                        recipientProfileId)
                .stream()
                .findFirst();
    }

    @Transactional
    public void markApplicationRead(UUID organizerId, String eventKey) {
        jdbcTemplate.update("""
                update public.notification_outbox
                set read_at = now(), updated_at = now()
                where recipient_profile_id = ? and channel = 'in_app'
                  and type = 'team_application_submitted' and event_key = ? and read_at is null
                """, organizerId, eventKey);
    }

    @Transactional
    public int markAllRead(UUID recipientProfileId) {
        return jdbcTemplate.update(
                """
                update public.notification_outbox
                set
                  read_at = coalesce(read_at, now()),
                  updated_at = now()
                where recipient_profile_id = ?
                  and channel = 'in_app'
                  and read_at is null
                """,
                recipientProfileId);
    }

    /**
     * Claims up to {@code limit} due rows: queued rows whose next attempt has come, and processing rows whose lease
     * ran out (a worker died mid-delivery). {@code FOR UPDATE SKIP LOCKED} lets several workers claim at once without
     * taking the same row; each claim gets a fresh token that finishing the row requires.
     */
    @Transactional
    public List<ClaimedNotification> claimDue(int limit, Duration lease) {
        return jdbcTemplate.query(
                """
                with candidate as (
                  select id
                  from public.notification_outbox
                  where (status = 'queued' and next_attempt_at <= now())
                     or (status = 'processing' and (lease_expires_at is null or lease_expires_at <= now()))
                  order by next_attempt_at asc, created_at asc, id asc
                  limit ?
                  for update skip locked
                )
                update public.notification_outbox n
                set
                  status = 'processing',
                  claim_token = gen_random_uuid(),
                  lease_expires_at = now() + make_interval(secs => ?),
                  updated_at = now()
                from candidate
                where n.id = candidate.id
                returning
                  n.claim_token,
                  n.id,
                  n.recipient_profile_id,
                  n.type::text as type,
                  n.channel::text as channel,
                  coalesce(n.title, n.subject) as title,
                  coalesce(n.message, n.body) as message,
                  n.payload::text as payload,
                  n.status::text as status,
                  coalesce(n.attempt_count, n.attempts, 0)::integer as attempt_count,
                  n.last_error,
                  coalesce(n.next_attempt_at, n.available_at, n.created_at) as next_attempt_at,
                  coalesce(n.processed_at, n.sent_at) as processed_at,
                  n.read_at,
                  n.created_at,
                  n.updated_at,
                  n.correlation_id
                """,
                (resultSet, rowNumber) -> new ClaimedNotification(
                        mapNotification(resultSet, rowNumber),
                        resultSet.getObject("claim_token", UUID.class),
                        resultSet.getString("correlation_id")),
                limit,
                lease.toMillis() / 1000.0);
    }

    /** Marks a claimed row delivered. Returns false when the claim is no longer the current one. */
    @Transactional
    public boolean completeClaim(UUID notificationId, UUID claimToken) {
        return jdbcTemplate.update(
                """
                update public.notification_outbox
                set
                  status = 'delivered',
                  last_error = null,
                  processed_at = now(),
                  sent_at = now(),
                  claim_token = null,
                  lease_expires_at = null,
                  updated_at = now()
                where id = ?
                  and claim_token = ?
                  and status = 'processing'
                """,
                notificationId,
                claimToken) == 1;
    }

    /**
     * Records a failed attempt of a claimed row. A transient failure goes back to the queue at
     * {@code nextAttemptAt} until {@code maxAttempts}; a permanent failure, or the last attempt, ends in 'failed'.
     * Returns false when the claim is no longer the current one.
     */
    @Transactional
    public boolean failClaim(
            UUID notificationId,
            UUID claimToken,
            String lastError,
            boolean permanent,
            OffsetDateTime nextAttemptAt,
            int maxAttempts
    ) {
        return jdbcTemplate.update(
                """
                update public.notification_outbox
                set
                  attempt_count = attempt_count + 1,
                  attempts = attempt_count + 1,
                  last_error = ?,
                  status = cast(
                    case when ? or attempt_count + 1 >= ? then 'failed' else 'queued' end
                    as public.dotaops_delivery_status),
                  next_attempt_at = case when ? or attempt_count + 1 >= ? then next_attempt_at else ? end,
                  available_at = case when ? or attempt_count + 1 >= ? then available_at else ? end,
                  processed_at = case when ? or attempt_count + 1 >= ? then now() else null end,
                  claim_token = null,
                  lease_expires_at = null,
                  updated_at = now()
                where id = ?
                  and claim_token = ?
                  and status = 'processing'
                """,
                truncate(lastError, 4000),
                permanent, maxAttempts,
                permanent, maxAttempts, nextAttemptAt,
                permanent, maxAttempts, nextAttemptAt,
                permanent, maxAttempts,
                notificationId,
                claimToken) == 1;
    }

    /**
     * Puts a claimed row back in the queue as it was: no attempt is counted and it is due at once. For rows a run
     * claimed but could not reach before its lease ran short. Returns false when the claim is no longer the current
     * one.
     */
    @Transactional
    public boolean releaseClaim(UUID notificationId, UUID claimToken) {
        return jdbcTemplate.update(
                """
                update public.notification_outbox
                set
                  status = 'queued',
                  claim_token = null,
                  lease_expires_at = null,
                  updated_at = now()
                where id = ?
                  and claim_token = ?
                  and status = 'processing'
                """,
                notificationId,
                claimToken) == 1;
    }

    private String selectSql() {
        return """
                select
                  id,
                  recipient_profile_id,
                  type::text as type,
                  channel::text as channel,
                  coalesce(title, subject) as title,
                  coalesce(message, body) as message,
                  payload::text as payload,
                  status::text as status,
                  coalesce(attempt_count, attempts, 0)::integer as attempt_count,
                  last_error,
                  coalesce(next_attempt_at, available_at, created_at) as next_attempt_at,
                  coalesce(processed_at, sent_at) as processed_at,
                  read_at,
                  created_at,
                  updated_at
                from public.notification_outbox
                """;
    }

    private String returningSql() {
        return """
                returning
                  id,
                  recipient_profile_id,
                  type::text as type,
                  channel::text as channel,
                  coalesce(title, subject) as title,
                  coalesce(message, body) as message,
                  payload::text as payload,
                  status::text as status,
                  coalesce(attempt_count, attempts, 0)::integer as attempt_count,
                  last_error,
                  coalesce(next_attempt_at, available_at, created_at) as next_attempt_at,
                  coalesce(processed_at, sent_at) as processed_at,
                  read_at,
                  created_at,
                  updated_at
                """;
    }

    private NotificationOutbox mapNotification(ResultSet resultSet, int rowNumber) throws SQLException {
        return new NotificationOutbox(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("recipient_profile_id", UUID.class),
                NotificationType.fromDatabaseValue(resultSet.getString("type")),
                NotificationChannel.fromDatabaseValue(resultSet.getString("channel")),
                resultSet.getString("title"),
                resultSet.getString("message"),
                fromJson(resultSet.getString("payload")),
                NotificationStatus.fromDatabaseValue(resultSet.getString("status")),
                resultSet.getInt("attempt_count"),
                resultSet.getString("last_error"),
                resultSet.getObject("next_attempt_at", OffsetDateTime.class),
                resultSet.getObject("processed_at", OffsetDateTime.class),
                resultSet.getObject("read_at", OffsetDateTime.class),
                resultSet.getObject("created_at", OffsetDateTime.class),
                resultSet.getObject("updated_at", OffsetDateTime.class));
    }

    private String toJson(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload == null ? Map.of() : payload);
        } catch (JsonProcessingException exception) {
            throw new BadRequestException("Notification payload could not be serialized.");
        }
    }

    private Map<String, Object> fromJson(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }

        try {
            return objectMapper.readValue(json, PAYLOAD_TYPE);
        } catch (JsonProcessingException exception) {
            return Map.of();
        }
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }

        return value.substring(0, maxLength);
    }

    public record InAppCounts(long total, long unread) {
    }
}

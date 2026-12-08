package si.um.feri.dotaops.backend.opendota.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.common.observability.CorrelationContext;
import si.um.feri.dotaops.backend.opendota.domain.ClaimedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportEvent;
import si.um.feri.dotaops.backend.opendota.domain.MatchGameImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchPlayerImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportStatus;
import si.um.feri.dotaops.backend.opendota.domain.MatchParseState;
import si.um.feri.dotaops.backend.opendota.domain.NormalizedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.domain.OwnMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.ResolvedSides;

@Repository
public class MatchImportRepository {

    private static final String VALID_MATCH_ID = """
            case when dota_match_id ~ '^[0-9]+$' and length(ltrim(dota_match_id, '0')) between 1 and 19
                 then cast(ltrim(dota_match_id, '0') as numeric) <= 9223372036854775807
                 else false end
            """;

    private final JdbcTemplate jdbcTemplate;
    private final AdvancedMetricsRepository advancedMetricsRepository;

    public MatchImportRepository(JdbcTemplate jdbcTemplate, AdvancedMetricsRepository advancedMetricsRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.advancedMetricsRepository = advancedMetricsRepository;
    }

    public Optional<MatchImport> findByDotaMatchId(String dotaMatchId) {
        return findByDotaMatchId(dotaMatchId, false);
    }

    public Optional<MatchImport> findByDotaMatchIdForUpdate(String dotaMatchId) {
        return findByDotaMatchId(dotaMatchId, true);
    }

    private Optional<MatchImport> findByDotaMatchId(String dotaMatchId, boolean lock) {
        String forUpdate = lock ? " for update" : "";
        return jdbcTemplate.query(
                        selectSql() + """
                        where dota_match_id = ?
                        limit 1
                        """ + forUpdate,
                        this::mapMatchImport,
                        dotaMatchId)
                .stream()
                .findFirst()
                .or(() -> jdbcTemplate.query(
                                selectSql() + """
                                where dota_match_id like '0%' and ltrim(dota_match_id, '0') = ?
                                order by created_at asc, id asc
                                limit 1
                                """ + forUpdate,
                                this::mapMatchImport,
                                dotaMatchId)
                        .stream()
                        .findFirst());
    }

    /** Keeps queue creation and game linkage for one provider id in the same lock order. */
    public void lockDotaMatchId(String dotaMatchId) {
        jdbcTemplate.queryForList(
                "select pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(?, 0))",
                "dotaops.match-import:" + dotaMatchId);
    }

    public Optional<MatchImport> findById(UUID importId) {
        return jdbcTemplate.query(
                        selectSql() + """
                        where id = ?
                        limit 1
                        """,
                        this::mapMatchImport,
                        importId)
                .stream()
                .findFirst();
    }

    /**
     * Object-level read check for a non-admin actor: the requester, a profile linked to a player row of the
     * imported game, or (for a global ORGANIZER) a manager of the tournament the import is linked to.
     */
    public boolean canRead(UUID importId, UUID profileId, boolean organizer) {
        Boolean readable = jdbcTemplate.queryForObject(
                """
                select exists (
                  select 1
                  from public.match_imports mi
                  left join public.match_games mg on mg.id = mi.match_game_id
                  left join public.matches m on m.id = coalesce(mi.match_id, mg.match_id)
                  where mi.id = ?
                    and (
                      (mi.requested_by = ? and (not ? or m.tournament_id is null))
                      or exists (
                        select 1
                        from public.match_players mp
                        where mp.match_import_id = mi.id
                          and mp.profile_id = ?
                      )
                      or (
                        ?
                        and m.tournament_id is not null
                        and exists (
                          select 1
                          from public.tournaments t
                          where t.id = m.tournament_id
                            and (
                              t.organizer_profile_id = ?
                              or exists (
                                select 1
                                from public.tournament_staff ts
                                where ts.tournament_id = t.id
                                  and ts.profile_id = ?
                                  and ts.staff_role in ('owner', 'organizer', 'referee')
                              )
                            )
                        )
                      )
                    )
                )
                """,
                Boolean.class,
                importId,
                profileId,
                organizer,
                profileId,
                organizer,
                profileId,
                profileId);

        return Boolean.TRUE.equals(readable);
    }

    /**
     * Whether the profile manages or officiates the tournament the import is linked to.
     * Callers must also require the global ORGANIZER role.
     */
    public boolean isManagedBy(UUID importId, UUID profileId) {
        Boolean managed = jdbcTemplate.queryForObject(
                """
                select exists (
                  select 1
                  from public.match_imports mi
                  left join public.match_games mg on mg.id = mi.match_game_id
                  join public.matches m on m.id = coalesce(mi.match_id, mg.match_id)
                  join public.tournaments t on t.id = m.tournament_id
                  where mi.id = ?
                    and (
                      t.organizer_profile_id = ?
                      or exists (
                        select 1
                        from public.tournament_staff ts
                        where ts.tournament_id = t.id
                          and ts.profile_id = ?
                          and ts.staff_role in ('owner', 'organizer', 'referee')
                      )
                    )
                )
                """,
                Boolean.class,
                importId,
                profileId,
                profileId);

        return Boolean.TRUE.equals(managed);
    }

    public List<MatchImportEvent> findEvents(UUID importId) {
        return jdbcTemplate.query(
                """
                select
                  id,
                  match_import_id,
                  status::text as event_type,
                  message,
                  error_code,
                  created_by,
                  created_at
                from public.match_import_events
                where match_import_id = ?
                order by created_at asc, id asc
                """,
                this::mapMatchImportEvent,
                importId);
    }

    @Transactional
    public MatchImport createQueued(String dotaMatchId, UUID requestedBy) {
        lockDotaMatchId(dotaMatchId);
        MatchImport matchImport = jdbcTemplate.queryForObject(
                """
                insert into public.match_imports (
                  dota_match_id,
                  status,
                  requested_by,
                  requested_at,
                  attempt_count,
                  correlation_id
                )
                values (?, 'queued', ?, now(), 0, ?)
                """ + returningSql(),
                this::mapMatchImport,
                dotaMatchId,
                requestedBy,
                CorrelationContext.current().orElse(null));
        ensureMatchGameForImport(matchImport.id(), MatchImportStatus.QUEUED);
        MatchImport linkedImport = findById(matchImport.id()).orElse(matchImport);

        appendEvent(
                linkedImport.id(),
                MatchImportStatus.QUEUED,
                "Match import queued.",
                null,
                requestedBy);

        return linkedImport;
    }

    @Transactional
    public Optional<MatchImport> markProcessing(UUID importId, UUID requestedBy, String message) {
        ensureMatchGameForImport(importId, MatchImportStatus.PROCESSING);

        Optional<MatchImport> matchImport = jdbcTemplate.query(
                                """
                                update public.match_imports
                                set
                                  status = 'processing',
                                  attempt_count = attempt_count + 1,
                                  started_at = now(),
                                  completed_at = null,
                                  locked_at = now(),
                                  error_code = null,
                                  error_message = null,
                                  updated_at = now()
                                where id = ?
                                  and status in ('queued', 'error')
                                """ + returningSql(),
                                this::mapMatchImport,
                                importId)
                        .stream()
                        .findFirst();

        matchImport.ifPresent(ignored -> appendEvent(
                importId,
                MatchImportStatus.PROCESSING,
                message,
                null,
                requestedBy));

        return matchImport;
    }

    @Transactional
    public Optional<MatchImport> markReady(
            UUID importId,
            String rawResponse,
            String normalizedPayload,
            List<MatchPlayerImport> players
    ) {
        return markReady(
                importId,
                new NormalizedMatchImport(
                        new MatchGameImport(
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null,
                                rawResponse,
                                normalizedPayload),
                        players));
    }

    @Transactional
    public Optional<MatchImport> markReady(UUID importId, NormalizedMatchImport normalizedMatch) {
        UUID matchGameId = ensureMatchGameForImport(importId, MatchImportStatus.PROCESSING);
        updateMatchGame(matchGameId, normalizedMatch.matchGame());
        upsertPlayers(importId, normalizedMatch.players());
        advancedMetricsRepository.write(matchGameId, normalizedMatch.advanced());

        return jdbcTemplate.query(
                        """
                        update public.match_imports
                        set
                          status = 'ready',
                          raw_response = cast(? as jsonb),
                          normalized_payload = cast(? as jsonb),
                          error_code = null,
                          error_message = null,
                          completed_at = now(),
                          locked_at = null,
                          updated_at = now()
                        where id = ?
                        """ + returningSql(),
                        this::mapMatchImport,
                        normalizedMatch.matchGame().rawResponse(),
                        normalizedMatch.matchGame().normalizedPayload(),
                        importId)
                .stream()
                .findFirst()
                .map(matchImport -> {
                    appendEvent(
                            importId,
                            MatchImportStatus.READY,
                            "Match import completed.",
                            null,
                            matchImport.requestedBy());
                    reportUnknownHeroes(importId, matchImport.requestedBy());
                    return matchImport;
                });
    }

    /**
     * Writes a diagnostic event when players of this import have a hero id the catalog does not know (#158). The
     * players keep the id, and the next hero sync links them ({@link HeroRepository#linkPreviouslyImportedHeroes}).
     */
    private void reportUnknownHeroes(UUID importId, UUID requestedBy) {
        List<Integer> unknown = jdbcTemplate.queryForList(
                """
                select distinct dota_hero_id
                from public.match_players
                where match_import_id = ? and hero_id is null and dota_hero_id > 0
                order by dota_hero_id
                """,
                Integer.class,
                importId);
        if (!unknown.isEmpty()) {
            appendEvent(
                    importId,
                    MatchImportStatus.READY,
                    "Hero ids %s are not in the hero catalog. The players keep the ids; a hero sync links them."
                            .formatted(unknown),
                    null,
                    requestedBy);
        }
    }

    /**
     * Puts an import (back) in the queue for the worker: a new request, a manual retry, or a re-run after the
     * organizer picked sides. The automatic attempt budget starts over; the event log keeps the history.
     * An import that is being processed right now is left alone.
     */
    @Transactional
    public Optional<MatchImport> requeue(UUID importId, UUID requestedBy, String message) {
        return jdbcTemplate.query(
                        """
                        update public.match_imports
                        set
                          status = 'queued',
                          attempt_count = 0,
                          next_attempt_at = now(),
                          requested_at = now(),
                          locked_at = null,
                          lease_expires_at = null,
                          claim_token = null,
                          error_code = null,
                          error_message = null,
                          completed_at = null,
                          correlation_id = coalesce(?, correlation_id),
                          updated_at = now()
                        where id = ?
                          and status in ('queued', 'ready', 'error')
                        """ + returningSql(),
                        this::mapMatchImport,
                        CorrelationContext.current().orElse(null),
                        importId)
                .stream()
                .findFirst()
                .map(matchImport -> {
                    appendEvent(importId, MatchImportStatus.QUEUED, message, null, requestedBy);
                    return matchImport;
                });
    }

    /**
     * Claims the next import that is due: a queued import whose retry time has come, or a processing import
     * whose lease expired (its worker died or hung). {@code FOR UPDATE SKIP LOCKED} lets several workers poll
     * at once without taking the same row, and the new claim token fences off the previous holder.
     */
    @Transactional
    public Optional<ClaimedMatchImport> claimNext(Duration lease, int maxAttempts) {
        return jdbcTemplate.query(
                        """
                        with candidate as (
                          select id
                          from public.match_imports
                          where ((status = 'queued' and next_attempt_at <= now())
                             or (status = 'processing' and (lease_expires_at is null or lease_expires_at <= now())))
                            and attempt_count < ?
                            and (%s)
                          order by next_attempt_at asc, requested_at asc, id asc
                          limit 1
                          for update skip locked
                        )
                        update public.match_imports mi
                        set
                          status = 'processing',
                          attempt_count = mi.attempt_count + 1,
                          started_at = now(),
                          completed_at = null,
                          locked_at = now(),
                          lease_expires_at = now() + make_interval(secs => ?),
                          claim_token = gen_random_uuid(),
                          updated_at = now()
                        from candidate
                        where mi.id = candidate.id
                        returning
                          mi.id,
                          mi.match_id,
                          mi.match_game_id,
                          mi.dota_match_id,
                          mi.status::text as status,
                          mi.requested_by,
                          mi.error_code,
                          mi.error_message,
                          mi.started_at,
                          mi.completed_at,
                          mi.created_at,
                          mi.updated_at,
                          mi.claim_token,
                          mi.attempt_count,
                          mi.correlation_id
                        """.formatted(VALID_MATCH_ID),
                        (resultSet, rowNumber) -> new ClaimedMatchImport(
                                mapMatchImport(resultSet, rowNumber),
                                resultSet.getObject("claim_token", UUID.class),
                                resultSet.getInt("attempt_count"),
                                resultSet.getString("correlation_id")),
                        maxAttempts,
                        lease.toMillis() / 1000.0)
                .stream()
                .findFirst()
                .map(claimed -> {
                    ensureMatchGameForImport(claimed.id(), MatchImportStatus.PROCESSING);
                    appendEvent(
                            claimed.id(),
                            MatchImportStatus.PROCESSING,
                            "Processing started (attempt %d).".formatted(claimed.attemptCount()),
                            null,
                            null);
                    return claimed;
                });
    }

    /**
     * Fails imports whose claims kept expiring until the attempt cap was used up, so a payload that crashes
     * the worker cannot be reclaimed forever.
     */
    @Transactional
    public int failAbandoned(int maxAttempts) {
        List<UUID> abandoned = jdbcTemplate.queryForList(
                """
                update public.match_imports
                set
                  status = 'error',
                  error_code = 'PROCESSING_ABANDONED',
                  error_message = 'Processing stopped responding too many times.',
                  completed_at = now(),
                  locked_at = null,
                  lease_expires_at = null,
                  claim_token = null,
                  updated_at = now()
                where ((status = 'processing' and (lease_expires_at is null or lease_expires_at <= now()))
                    or (status = 'queued' and next_attempt_at <= now()))
                  and attempt_count >= ?
                returning id
                """,
                UUID.class,
                maxAttempts);
        abandoned.forEach(importId -> appendEvent(
                importId,
                MatchImportStatus.ERROR,
                "Processing stopped responding too many times.",
                OpenDotaErrorCode.PROCESSING_ABANDONED,
                null));
        return abandoned.size();
    }

    /**
     * Fails waiting imports whose Dota match id is not a number. The API never creates them, but a row written
     * directly must not stay queued forever: the claim skips such ids, because their game cannot be stored.
     */
    @Transactional
    public int failMalformed() {
        List<UUID> malformed = jdbcTemplate.queryForList(
                """
                update public.match_imports
                set
                  status = 'error',
                  error_code = 'MATCH_NOT_FOUND',
                  error_message = 'The Dota match id is not a number.',
                  completed_at = now(),
                  locked_at = null,
                  lease_expires_at = null,
                  claim_token = null,
                  updated_at = now()
                where status in ('queued', 'processing')
                  and not (%s)
                returning id
                """.formatted(VALID_MATCH_ID),
                UUID.class);
        malformed.forEach(importId -> appendEvent(
                importId,
                MatchImportStatus.ERROR,
                "The Dota match id is not a number.",
                OpenDotaErrorCode.MATCH_NOT_FOUND,
                null));
        return malformed.size();
    }

    /**
     * Stores the normalized game, but only while {@code claimToken} still holds the import. Resolved sides of a
     * linked game are written first, because player rows take their team from the game's Radiant and Dire teams.
     * The payload's provenance (source, raw retention, cache key, SHA-256) is merged into {@code metadata}.
     */
    @Transactional
    public Optional<MatchImport> completeClaim(
            UUID importId,
            UUID claimToken,
            NormalizedMatchImport normalizedMatch,
            ResolvedSides sides,
            String provenanceJson
    ) {
        if (!holdsClaim(importId, claimToken)) {
            return Optional.empty();
        }

        clearClaim(importId);
        if (provenanceJson != null) {
            jdbcTemplate.update(
                    "update public.match_imports set metadata = metadata || cast(? as jsonb) where id = ?",
                    provenanceJson,
                    importId);
        }

        if (sides != null) {
            UUID matchGameId = ensureMatchGameForImport(importId, MatchImportStatus.PROCESSING);
            applySides(matchGameId, sides, normalizedMatch.matchGame().radiantWin());
        }

        return markReady(importId, normalizedMatch);
    }

    private void applySides(UUID matchGameId, ResolvedSides sides, Boolean radiantWin) {
        jdbcTemplate.update(
                """
                update public.match_games
                set
                  radiant_team_id = ?,
                  dire_team_id = ?,
                  side_source = ?,
                  winner_team_id = case
                    when cast(? as boolean) is null then null
                    when cast(? as boolean) then cast(? as uuid)
                    else cast(? as uuid)
                  end,
                  status = 'finished',
                  updated_at = now()
                where id = ?
                """,
                sides.radiantTeamId(),
                sides.direTeamId(),
                sides.source().databaseValue(),
                radiantWin,
                radiantWin,
                sides.radiantTeamId(),
                sides.direTeamId(),
                matchGameId);
    }

    /** Fails the import for good, but only while {@code claimToken} still holds it. */
    @Transactional
    public Optional<MatchImport> failClaim(
            UUID importId,
            UUID claimToken,
            OpenDotaErrorCode errorCode,
            String errorMessage
    ) {
        if (!holdsClaim(importId, claimToken)) {
            return Optional.empty();
        }

        clearClaim(importId);
        return markError(importId, errorCode, errorMessage);
    }

    /**
     * Returns the import to the queue after a temporary provider failure. The last error stays visible until
     * the next attempt finishes.
     */
    @Transactional
    public Optional<MatchImport> retryClaimLater(
            UUID importId,
            UUID claimToken,
            OpenDotaErrorCode errorCode,
            String errorMessage,
            Duration delay
    ) {
        if (!holdsClaim(importId, claimToken)) {
            return Optional.empty();
        }

        return jdbcTemplate.query(
                        """
                        update public.match_imports
                        set
                          status = 'queued',
                          next_attempt_at = now() + make_interval(secs => ?),
                          error_code = ?,
                          error_message = ?,
                          locked_at = null,
                          lease_expires_at = null,
                          claim_token = null,
                          updated_at = now()
                        where id = ?
                        """ + returningSql(),
                        this::mapMatchImport,
                        delay.toMillis() / 1000.0,
                        errorCode == null ? null : errorCode.name(),
                        errorMessage,
                        importId)
                .stream()
                .findFirst()
                .map(matchImport -> {
                    appendEvent(
                            importId,
                            MatchImportStatus.QUEUED,
                            "%s Retrying in %d s.".formatted(errorMessage, delay.toSeconds()),
                            errorCode,
                            null);
                    return matchImport;
                });
    }

    /** The import's parse request, from {@code metadata.parse}; {@link MatchParseState#none()} if it has none. */
    @Transactional(readOnly = true)
    public MatchParseState parseState(UUID importId) {
        return jdbcTemplate.query(
                        """
                        select
                          metadata->'parse'->>'requestedAt' as requested_at,
                          case
                            when jsonb_typeof(metadata->'parse'->'checks') = 'number'
                              then (metadata->'parse'->>'checks')::int
                            else 0
                          end as checks,
                          metadata->'parse'->>'outcome' as outcome
                        from public.match_imports
                        where id = ?
                        """,
                        (resultSet, rowNumber) -> new MatchParseState(
                                resultSet.getString("requested_at"),
                                resultSet.getInt("checks"),
                                resultSet.getString("outcome")),
                        importId)
                .stream()
                .findFirst()
                .orElse(MatchParseState.none());
    }

    /**
     * Returns the import to the queue while OpenDota parses its game, but only while {@code claimToken} still
     * holds it. Waiting does not use up the attempt budget, and the first call records when the parse was
     * requested.
     */
    @Transactional
    public Optional<MatchImport> waitForParse(
            UUID importId,
            UUID claimToken,
            Duration delay,
            int checks,
            String message
    ) {
        if (!holdsClaim(importId, claimToken)) {
            return Optional.empty();
        }

        return jdbcTemplate.query(
                        """
                        update public.match_imports
                        set
                          status = 'queued',
                          next_attempt_at = now() + make_interval(secs => ?),
                          attempt_count = greatest(attempt_count - 1, 0),
                          error_code = null,
                          error_message = null,
                          locked_at = null,
                          lease_expires_at = null,
                          claim_token = null,
                          metadata = metadata || jsonb_build_object(
                            'parse',
                            jsonb_build_object(
                              'requestedAt', coalesce(metadata->'parse'->'requestedAt', to_jsonb(now())),
                              'checks', cast(? as integer)
                            )
                          ),
                          updated_at = now()
                        where id = ?
                        """ + returningSql(),
                        this::mapMatchImport,
                        delay.toMillis() / 1000.0,
                        checks,
                        importId)
                .stream()
                .findFirst()
                .map(matchImport -> {
                    appendEvent(importId, MatchImportStatus.QUEUED, message, null, null);
                    return matchImport;
                });
    }

    /**
     * The player's own imports, newest game first: imports they requested, and imports whose game has a player
     * row linked to their profile (the same rule that lets them read an import).
     */
    @Transactional(readOnly = true)
    public List<OwnMatchImport> findOwn(UUID profileId, int limit) {
        return jdbcTemplate.query(
                """
                select
                  mi.id,
                  mi.dota_match_id,
                  mi.status::text as status,
                  mi.error_code,
                  mg.started_at as game_started_at,
                  mg.opendota_parse_version,
                  mi.metadata->'parse'->>'outcome' as parse_outcome,
                  mi.status in ('queued', 'processing')
                    and (mi.metadata->'parse'->'requestedAt') is not null
                    and (mi.metadata->'parse'->'outcome') is null as parse_waiting,
                  mi.created_at,
                  mi.completed_at
                from public.match_imports mi
                left join public.match_games mg on mg.id = mi.match_game_id
                where mi.requested_by = ?
                   or exists (
                     select 1
                     from public.match_players mp
                     where mp.match_import_id = mi.id
                       and mp.profile_id = ?
                   )
                order by coalesce(mg.started_at, mi.created_at) desc, mi.id
                limit ?
                """,
                (resultSet, rowNumber) -> new OwnMatchImport(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("dota_match_id"),
                        MatchImportStatus.fromDatabaseValue(resultSet.getString("status")),
                        errorCode(resultSet.getString("error_code")),
                        resultSet.getObject("game_started_at", OffsetDateTime.class),
                        resultSet.getObject("opendota_parse_version", Integer.class),
                        resultSet.getString("parse_outcome"),
                        resultSet.getBoolean("parse_waiting"),
                        resultSet.getObject("created_at", OffsetDateTime.class),
                        resultSet.getObject("completed_at", OffsetDateTime.class)),
                profileId,
                profileId,
                limit);
    }

    private boolean holdsClaim(UUID importId, UUID claimToken) {
        return !jdbcTemplate.queryForList(
                        """
                        select id
                        from public.match_imports
                        where id = ?
                          and claim_token = ?
                          and status = 'processing'
                          and lease_expires_at > now()
                        for update
                        """,
                        UUID.class,
                        importId,
                        claimToken)
                .isEmpty();
    }

    private void clearClaim(UUID importId) {
        jdbcTemplate.update(
                """
                update public.match_imports
                set lease_expires_at = null,
                    claim_token = null
                where id = ?
                """,
                importId);
    }

    private void appendEvent(
            UUID importId,
            MatchImportStatus status,
            String message,
            OpenDotaErrorCode errorCode,
            UUID createdBy
    ) {
        jdbcTemplate.update(
                """
                insert into public.match_import_events (
                  match_import_id,
                  status,
                  message,
                  error_code,
                  created_by,
                  created_at
                )
                values (?, cast(? as public.dotaops_import_status), ?, ?, ?, clock_timestamp())
                """,
                importId,
                status.databaseValue(),
                message,
                errorCode == null ? null : errorCode.name(),
                createdBy);
    }

    private void upsertPlayers(UUID importId, List<MatchPlayerImport> players) {
        for (MatchPlayerImport player : players) {
            jdbcTemplate.update(
                    """
                    insert into public.match_players (
                      match_import_id,
                      match_id,
                      match_game_id,
                      team_id,
                      profile_id,
                      hero_id,
                      dota_hero_id,
                      dota_account_id,
                      steam_account_id,
                      player_slot,
                      team_side,
                      is_radiant,
                      is_winner,
                      kills,
                      deaths,
                      assists,
                      last_hits,
                      denies,
                      gold_per_min,
                      xp_per_min,
                      net_worth,
                      hero_damage,
                      tower_damage,
                      hero_healing,
                      level,
                      duration_seconds,
                      items,
                      raw_player
                    )
                    select
                      mi.id,
                      mi.match_id,
                      mi.match_game_id,
                      case cast(? as text)
                        when 'RADIANT' then mg.radiant_team_id
                        when 'DIRE' then mg.dire_team_id
                        else null
                      end,
                      p.id,
                      h.id,
                      ?,
                      ?,
                      coalesce(?, p.steam_id),
                      ?,
                      cast(? as text),
                      ?,
                      ?,
                      ?,
                      ?,
                      ?,
                      ?,
                      ?,
                      ?,
                      ?,
                      ?,
                      ?,
                      ?,
                      ?,
                      ?,
                      ?,
                      cast(? as jsonb),
                      cast(? as jsonb)
                    from public.match_imports mi
                    left join public.match_games mg on mg.id = mi.match_game_id
                    left join public.heroes h on h.dota_hero_id = ?
                    left join public.profiles p on p.opendota_account_id = ?
                    where mi.id = ?
                    on conflict (match_game_id, player_slot)
                      where match_game_id is not null
                    do update set
                      match_import_id = excluded.match_import_id,
                      match_id = excluded.match_id,
                      team_id = excluded.team_id,
                      profile_id = excluded.profile_id,
                      hero_id = excluded.hero_id,
                      dota_hero_id = excluded.dota_hero_id,
                      dota_account_id = excluded.dota_account_id,
                      steam_account_id = excluded.steam_account_id,
                      team_side = excluded.team_side,
                      is_radiant = excluded.is_radiant,
                      is_winner = excluded.is_winner,
                      kills = excluded.kills,
                      deaths = excluded.deaths,
                      assists = excluded.assists,
                      last_hits = excluded.last_hits,
                      denies = excluded.denies,
                      gold_per_min = excluded.gold_per_min,
                      xp_per_min = excluded.xp_per_min,
                      net_worth = excluded.net_worth,
                      hero_damage = excluded.hero_damage,
                      tower_damage = excluded.tower_damage,
                      hero_healing = excluded.hero_healing,
                      level = excluded.level,
                      duration_seconds = excluded.duration_seconds,
                      items = excluded.items,
                      raw_player = excluded.raw_player,
                      updated_at = now()
                    """,
                    player.teamSide(),
                    player.dotaHeroId(),
                    player.dotaAccountId(),
                    player.steamAccountId(),
                    player.playerSlot(),
                    player.teamSide(),
                    player.radiant(),
                    player.winner(),
                    player.kills(),
                    player.deaths(),
                    player.assists(),
                    player.lastHits(),
                    player.denies(),
                    player.goldPerMinute(),
                    player.experiencePerMinute(),
                    player.netWorth(),
                    player.heroDamage(),
                    player.towerDamage(),
                    player.heroHealing(),
                    player.level(),
                    player.durationSeconds(),
                    player.items(),
                    player.rawPlayer(),
                    player.dotaHeroId(),
                    player.dotaAccountId(),
                    importId);
        }
    }

    public Optional<MatchImport> markError(UUID importId, String errorMessage) {
        return markError(importId, null, errorMessage);
    }

    public Optional<MatchImport> markError(UUID importId, OpenDotaErrorCode errorCode, String errorMessage) {
        ensureMatchGameForImport(importId, MatchImportStatus.ERROR);

        return jdbcTemplate.query(
                        """
                        update public.match_imports
                        set
                          status = 'error',
                          error_code = ?,
                          error_message = ?,
                          completed_at = now(),
                          locked_at = null,
                          updated_at = now()
                        where id = ?
                        """ + returningSql(),
                        this::mapMatchImport,
                        errorCode == null ? null : errorCode.name(),
                        errorMessage,
                        importId)
                .stream()
                .findFirst()
                .map(matchImport -> {
                    appendEvent(
                            importId,
                            MatchImportStatus.ERROR,
                            errorMessage,
                            errorCode,
                            matchImport.requestedBy());
                    return matchImport;
                });
    }

    private UUID ensureMatchGameForImport(UUID importId, MatchImportStatus status) {
        MatchImportLink link = jdbcTemplate.queryForObject(
                """
                select id, match_id, match_game_id, dota_match_id
                from public.match_imports
                where id = ?
                """,
                this::mapMatchImportLink,
                importId);

        UUID matchGameId = link.matchGameId();
        if (matchGameId == null) {
            matchGameId = findMatchGameIdByDotaMatchId(link.dotaMatchId())
                    .orElseGet(() -> createStandaloneMatchGame(link.matchId(), link.dotaMatchId(), status));
            jdbcTemplate.update(
                    """
                    update public.match_imports
                    set match_game_id = ?,
                        updated_at = now()
                    where id = ?
                    """,
                    matchGameId,
                    importId);
        }

        jdbcTemplate.update(
                """
                update public.match_games
                set import_status = cast(? as public.dotaops_import_status),
                    updated_at = now()
                where id = ?
                """,
                status.databaseValue(),
                matchGameId);

        return matchGameId;
    }

    private Optional<UUID> findMatchGameIdByDotaMatchId(String dotaMatchId) {
        return jdbcTemplate.query(
                        """
                        select id
                        from public.match_games
                        where dota_match_id = ?
                        limit 1
                        """,
                        (resultSet, rowNumber) -> resultSet.getObject("id", UUID.class),
                        dotaMatchId)
                .stream()
                .findFirst();
    }

    private UUID createStandaloneMatchGame(UUID matchId, String dotaMatchId, MatchImportStatus status) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_games (
                  match_id,
                  game_number,
                  status,
                  import_status,
                  dota_match_id
                )
                values (?, 1, 'scheduled', cast(? as public.dotaops_import_status), ?)
                on conflict (dota_match_id)
                do update set
                  import_status = excluded.import_status,
                  updated_at = now()
                returning id
                """,
                UUID.class,
                matchId,
                status.databaseValue(),
                dotaMatchId);
    }

    private void updateMatchGame(UUID matchGameId, MatchGameImport matchGame) {
        jdbcTemplate.update(
                """
                update public.match_games
                set
                  dota_match_id = coalesce(dota_match_id, ?),
                  duration_seconds = ?,
                  started_at = ?,
                  finished_at = ?,
                  radiant_win = ?,
                  game_mode = ?,
                  lobby_type = ?,
                  radiant_score = ?,
                  dire_score = ?,
                  winner_side = cast(? as text),
                  raw_response = cast(? as jsonb),
                  normalized_payload = cast(? as jsonb),
                  raw_summary = cast(? as jsonb),
                  updated_at = now()
                where id = ?
                """,
                matchGame.dotaMatchId(),
                matchGame.durationSeconds(),
                matchGame.startedAt(),
                matchGame.finishedAt(),
                matchGame.radiantWin(),
                matchGame.gameMode(),
                matchGame.lobbyType(),
                matchGame.radiantScore(),
                matchGame.direScore(),
                matchGame.winnerSide(),
                matchGame.rawResponse(),
                matchGame.normalizedPayload(),
                matchGame.normalizedPayload(),
                matchGameId);
    }

    private String selectSql() {
        return """
                select
                  id,
                  match_id,
                  match_game_id,
                  dota_match_id,
                  status::text as status,
                  requested_by,
                  error_code,
                  error_message,
                  started_at,
                  completed_at,
                  created_at,
                  updated_at
                from public.match_imports
                """;
    }

    private String returningSql() {
        return """
                returning
                  id,
                  match_id,
                  match_game_id,
                  dota_match_id,
                  status::text as status,
                  requested_by,
                  error_code,
                  error_message,
                  started_at,
                  completed_at,
                  created_at,
                  updated_at
                """;
    }

    private MatchImport mapMatchImport(ResultSet resultSet, int rowNumber) throws SQLException {
        return new MatchImport(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("match_id", UUID.class),
                resultSet.getObject("match_game_id", UUID.class),
                resultSet.getString("dota_match_id"),
                MatchImportStatus.fromDatabaseValue(resultSet.getString("status")),
                resultSet.getObject("requested_by", UUID.class),
                errorCode(resultSet.getString("error_code")),
                resultSet.getString("error_message"),
                resultSet.getObject("started_at", OffsetDateTime.class),
                resultSet.getObject("completed_at", OffsetDateTime.class),
                resultSet.getObject("created_at", OffsetDateTime.class),
                resultSet.getObject("updated_at", OffsetDateTime.class));
    }

    private MatchImportLink mapMatchImportLink(ResultSet resultSet, int rowNumber) throws SQLException {
        return new MatchImportLink(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("match_id", UUID.class),
                resultSet.getObject("match_game_id", UUID.class),
                resultSet.getString("dota_match_id"));
    }

    private MatchImportEvent mapMatchImportEvent(ResultSet resultSet, int rowNumber) throws SQLException {
        return new MatchImportEvent(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("match_import_id", UUID.class),
                MatchImportStatus.fromDatabaseValue(resultSet.getString("event_type")),
                resultSet.getString("message"),
                errorCode(resultSet.getString("error_code")),
                resultSet.getObject("created_by", UUID.class),
                resultSet.getObject("created_at", OffsetDateTime.class));
    }

    private OpenDotaErrorCode errorCode(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        return OpenDotaErrorCode.valueOf(value);
    }

    private record MatchImportLink(
            UUID id,
            UUID matchId,
            UUID matchGameId,
            String dotaMatchId
    ) {
    }
}

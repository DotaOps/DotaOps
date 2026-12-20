package si.um.feri.dotaops.backend.tournament.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import si.um.feri.dotaops.backend.tournament.domain.BracketMatch;
import si.um.feri.dotaops.backend.tournament.domain.BracketMatchSlot;
import si.um.feri.dotaops.backend.tournament.domain.BracketParticipant;
import si.um.feri.dotaops.backend.tournament.domain.MatchSlotName;
import si.um.feri.dotaops.backend.tournament.domain.MatchSlotSourceType;
import si.um.feri.dotaops.backend.tournament.domain.PublicTournamentVisibility;

@Repository
public class TournamentBracketRepository {

    private final JdbcTemplate jdbcTemplate;

    public TournamentBracketRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<BracketParticipant> findApprovedParticipants(UUID tournamentId) {
        return jdbcTemplate.query(
                """
                select
                  tr.id as registration_id,
                  tr.team_id,
                  tm.name as team_name,
                  tr.seed_number,
                  tr.created_at
                from public.tournament_registrations tr
                join public.teams tm on tm.id = tr.team_id
                where tr.tournament_id = ?
                  and tr.status = 'approved'
                  and tm.disbanded_at is null
                order by tr.seed_number nulls last, tr.created_at asc, tm.name asc, tr.id asc
                """,
                this::mapParticipant,
                tournamentId);
    }

    public boolean publicTournamentExists(UUID tournamentId) {
        Boolean exists = jdbcTemplate.queryForObject(
                """
                select exists (
                  select 1
                  from public.tournaments t
                  where t.id = ?
                    and """ + PublicTournamentVisibility.sqlCondition("t") + """
                )
                """,
                Boolean.class,
                tournamentId);

        return Boolean.TRUE.equals(exists);
    }

    public boolean bracketExists(UUID tournamentId, String stageName) {
        Boolean exists = jdbcTemplate.queryForObject(
                """
                select exists (
                  select 1
                  from public.matches m
                  where m.tournament_id = ?
                    and m.stage_name = ?
                    and m.group_id is null
                )
                """,
                Boolean.class,
                tournamentId,
                stageName);

        return Boolean.TRUE.equals(exists);
    }

    public boolean hasBlockingMatchesForRegeneration(UUID tournamentId, String stageName) {
        Boolean exists = jdbcTemplate.queryForObject(
                """
                select exists (
                  select 1
                  from public.matches m
                  where m.tournament_id = ?
                    and m.stage_name = ?
                    and m.group_id is null
                    and (
                      m.status in ('live', 'cancelled')
                      or (m.status = 'finished' and not exists (
                        select 1 from public.match_slots ms
                        where ms.match_id = m.id and ms.source_type = 'bye'
                      ))
                      or m.dota_match_id is not null
                      or exists (select 1 from public.match_games mg where mg.match_id = m.id)
                      or exists (select 1 from public.match_imports mi where mi.match_id = m.id)
                    )
                )
                """,
                Boolean.class,
                tournamentId,
                stageName);

        return Boolean.TRUE.equals(exists);
    }

    public void deleteBracket(UUID tournamentId, String stageName) {
        jdbcTemplate.update("""
                delete from public.notification_outbox n using public.matches m
                where m.tournament_id = ? and m.stage_name = ? and m.group_id is null
                  and n.payload->>'matchId' = m.id::text
                """, tournamentId, stageName);
        // Remove winner links before their sources. A winner slot cannot have a null source_match_id.
        jdbcTemplate.update("""
                delete from public.match_slots s using public.matches m
                where s.match_id = m.id and m.tournament_id = ? and m.stage_name = ? and m.group_id is null
                """, tournamentId, stageName);
        jdbcTemplate.update(
                """
                delete from public.matches
                where tournament_id = ?
                  and stage_name = ?
                  and group_id is null
                """,
                tournamentId,
                stageName);
    }

    public BracketMatch createMatch(CreateBracketMatchCommand command) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.matches (
                  tournament_id,
                  group_id,
                  bracket_section,
                  stage_name,
                  round_name,
                  round_number,
                  bracket_position,
                  status,
                  best_of,
                  team_a_id,
                  team_b_id,
                  winner_team_id,
                  finished_at
                )
                values (?, ?, ?, ?, ?, ?, ?, ?::public.dotaops_match_status, ?, ?, ?, ?, ?)
                returning
                  id,
                  tournament_id,
                  group_id,
                  bracket_section,
                  round_number,
                  bracket_position,
                  stage_name,
                  round_name,
                  status::text as status,
                  team_a_id,
                  (
                    select ta.name
                    from public.teams ta
                    where ta.id = team_a_id
                  ) as team_a_name,
                  team_b_id,
                  (
                    select tb.name
                    from public.teams tb
                    where tb.id = team_b_id
                  ) as team_b_name,
                  score_a,
                  score_b,
                  winner_team_id,
                  (
                    select tw.name
                    from public.teams tw
                    where tw.id = winner_team_id
                  ) as winner_team_name,
                  best_of,
                  scheduled_at,
                  started_at,
                  finished_at,
                  cancelled_at,
                  cancellation_reason
                """,
                this::mapMatchWithoutSlots,
                command.tournamentId(),
                command.groupId(),
                command.bracketSection(),
                command.stageName(),
                command.roundName(),
                command.roundNumber(),
                command.bracketPosition(),
                command.status(),
                command.bestOf(),
                command.teamAId(),
                command.teamBId(),
                command.winnerTeamId(),
                command.finishedAt());
    }

    public void createSlot(CreateMatchSlotCommand command) {
        jdbcTemplate.update(
                """
                insert into public.match_slots (
                  match_id,
                  slot,
                  source_type,
                  team_id,
                  source_match_id,
                  source_registration_id,
                  seed_number,
                  display_label
                )
                values (?, ?::public.dotaops_match_slot, ?::public.dotaops_match_slot_source, ?, ?, ?, ?, ?)
                """,
                command.matchId(),
                command.slot().databaseValue(),
                command.sourceType().databaseValue(),
                command.teamId(),
                command.sourceMatchId(),
                command.sourceRegistrationId(),
                command.seedNumber(),
                command.displayLabel());
    }

    public List<BracketMatch> findGroupBrackets(UUID tournamentId) {
        return findBracket(tournamentId, null);
    }

    /** A null stage reads all generated knockout groups in one batch, including their slots. */
    public List<BracketMatch> findBracket(UUID tournamentId, String stageName) {
        List<BracketMatch> matches = jdbcTemplate.query(
                """
                select
                  m.id,
                  m.tournament_id,
                  m.group_id,
                  m.bracket_section,
                  m.round_number,
                  m.bracket_position,
                  m.stage_name,
                  m.round_name,
                  m.status::text as status,
                  m.team_a_id,
                  ta.name as team_a_name,
                  m.team_b_id,
                  tb.name as team_b_name,
                  m.score_a,
                  m.score_b,
                  m.winner_team_id,
                  tw.name as winner_team_name,
                  m.best_of,
                  m.scheduled_at,
                  m.started_at,
                  m.finished_at,
                  m.cancelled_at,
                  m.cancellation_reason
                from public.matches m
                left join public.teams ta on ta.id = m.team_a_id
                left join public.teams tb on tb.id = m.team_b_id
                left join public.teams tw on tw.id = m.winner_team_id
                where m.tournament_id = ?
                  and ((m.stage_name = ? and (m.group_id is null or m.bracket_position is not null))
                    or (?::text is null and m.bracket_position is not null and exists (
                      select 1 from public.tournament_groups g where g.id = m.group_id and g.settings ->> 'format' = 'knockout'
                    )))
                order by m.round_number asc, m.bracket_position asc, m.id asc
                """,
                this::mapMatchWithoutSlots,
                tournamentId,
                stageName, stageName);

        Map<UUID, List<BracketMatchSlot>> slotsByMatchId = findSlots(tournamentId, stageName)
                .stream()
                .collect(Collectors.groupingBy(BracketMatchSlot::matchId));

        return matches.stream()
                .map(match -> new BracketMatch(
                        match.id(),
                        match.tournamentId(),
                        match.groupId(),
                        match.bracketSection(),
                        match.roundNumber(),
                        match.bracketPosition(),
                        match.stageName(),
                        match.roundName(),
                        match.status(),
                        match.teamAId(),
                        match.teamAName(),
                        match.teamBId(),
                        match.teamBName(),
                        match.scoreA(),
                        match.scoreB(),
                        match.winnerTeamId(),
                        match.winnerTeamName(),
                        match.bestOf(),
                        match.scheduledAt(),
                        match.startedAt(),
                        match.finishedAt(),
                        match.cancelledAt(),
                        match.cancellationReason(),
                        slotsByMatchId.getOrDefault(match.id(), List.of())))
                .toList();
    }

    private List<BracketMatchSlot> findSlots(UUID tournamentId, String stageName) {
        return jdbcTemplate.query(
                """
                select
                  ms.id,
                  ms.match_id,
                  ms.slot::text as slot,
                  ms.source_type::text as source_type,
                  ms.team_id,
                  tm.name as team_name,
                  ms.seed_number,
                  ms.source_match_id
                from public.match_slots ms
                join public.matches m on m.id = ms.match_id
                left join public.teams tm on tm.id = ms.team_id
                where m.tournament_id = ?
                  and ((m.stage_name = ? and (m.group_id is null or m.bracket_position is not null))
                    or (?::text is null and m.bracket_position is not null and exists (
                      select 1 from public.tournament_groups g where g.id = m.group_id and g.settings ->> 'format' = 'knockout'
                    )))
                order by m.round_number asc, m.bracket_position asc, ms.slot asc
                """,
                this::mapSlot,
                tournamentId,
                stageName, stageName);
    }

    private BracketParticipant mapParticipant(ResultSet resultSet, int rowNumber) throws SQLException {
        return new BracketParticipant(
                resultSet.getObject("registration_id", UUID.class),
                resultSet.getObject("team_id", UUID.class),
                resultSet.getString("team_name"),
                resultSet.getObject("seed_number", Integer.class),
                resultSet.getObject("created_at", OffsetDateTime.class));
    }

    private BracketMatch mapMatchWithoutSlots(ResultSet resultSet, int rowNumber) throws SQLException {
        return new BracketMatch(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("tournament_id", UUID.class),
                resultSet.getObject("group_id", UUID.class),
                resultSet.getString("bracket_section"),
                resultSet.getInt("round_number"),
                resultSet.getInt("bracket_position"),
                resultSet.getString("stage_name"),
                resultSet.getString("round_name"),
                resultSet.getString("status"),
                resultSet.getObject("team_a_id", UUID.class),
                resultSet.getString("team_a_name"),
                resultSet.getObject("team_b_id", UUID.class),
                resultSet.getString("team_b_name"),
                resultSet.getInt("score_a"),
                resultSet.getInt("score_b"),
                resultSet.getObject("winner_team_id", UUID.class),
                resultSet.getString("winner_team_name"),
                resultSet.getInt("best_of"),
                resultSet.getObject("scheduled_at", OffsetDateTime.class),
                resultSet.getObject("started_at", OffsetDateTime.class),
                resultSet.getObject("finished_at", OffsetDateTime.class),
                resultSet.getObject("cancelled_at", OffsetDateTime.class),
                resultSet.getString("cancellation_reason"),
                List.of());
    }

    private BracketMatchSlot mapSlot(ResultSet resultSet, int rowNumber) throws SQLException {
        MatchSlotSourceType sourceType = MatchSlotSourceType.fromDatabaseValue(resultSet.getString("source_type"));

        return new BracketMatchSlot(
                resultSet.getObject("id", UUID.class),
                resultSet.getObject("match_id", UUID.class),
                MatchSlotName.fromDatabaseValue(resultSet.getString("slot")).slotNumber(),
                sourceType,
                resultSet.getObject("team_id", UUID.class),
                resultSet.getString("team_name"),
                resultSet.getObject("seed_number", Integer.class),
                resultSet.getObject("source_match_id", UUID.class),
                sourceType == MatchSlotSourceType.BYE);
    }
}

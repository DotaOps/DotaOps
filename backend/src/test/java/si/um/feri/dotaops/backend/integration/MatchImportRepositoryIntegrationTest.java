package si.um.feri.dotaops.backend.integration;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import si.um.feri.dotaops.backend.opendota.domain.ClaimedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportStatus;
import si.um.feri.dotaops.backend.opendota.domain.ResolvedSides;
import si.um.feri.dotaops.backend.opendota.domain.MatchGameImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchPlayerImport;
import si.um.feri.dotaops.backend.opendota.domain.NormalizedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class MatchImportRepositoryIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private MatchImportRepository matchImportRepository;

    @Test
    void uniqueDotaMatchIdPreventsDuplicateImportRows() {
        UUID requestedBy = upsertProfile(UUID.randomUUID(), "organizer");
        String dotaMatchId = numericDotaMatchId();

        matchImportRepository.createQueued(dotaMatchId, requestedBy);

        assertThatThrownBy(() -> matchImportRepository.createQueued(dotaMatchId, requestedBy))
                .isInstanceOf(DataIntegrityViolationException.class);
        Integer importCount = jdbcTemplate.queryForObject(
                "select count(*) from public.match_imports where dota_match_id = ?",
                Integer.class,
                dotaMatchId);

        assertThat(importCount).isOne();
    }

    @Test
    void canReadAllowsRequesterAndLinkedTournamentManagerButNotUnrelatedProfiles() {
        UUID manager = upsertProfile(UUID.randomUUID(), "organizer");
        UUID requester = upsertProfile(UUID.randomUUID(), "admin");
        UUID otherOrganizer = upsertProfile(UUID.randomUUID(), "organizer");
        UUID stranger = upsertProfile(UUID.randomUUID(), "player");
        String dotaMatchId = numericDotaMatchId();
        insertMatchGame(manager, dotaMatchId);

        var queued = matchImportRepository.createQueued(dotaMatchId, requester);

        assertThat(matchImportRepository.canRead(queued.id(), requester, false)).isTrue();
        assertThat(matchImportRepository.canRead(queued.id(), manager, true)).isTrue();
        assertThat(matchImportRepository.canRead(queued.id(), manager, false))
                .as("staff relation alone is not enough without the global ORGANIZER role")
                .isFalse();
        assertThat(matchImportRepository.canRead(queued.id(), otherOrganizer, true)).isFalse();
        assertThat(matchImportRepository.canRead(queued.id(), stranger, false)).isFalse();
    }

    @Test
    void canReadAllowsPlayerWhoseProfileIsInTheImportedGame() {
        UUID requester = upsertProfile(UUID.randomUUID(), "admin");
        UUID player = upsertProfile(UUID.randomUUID(), "player");
        String dotaMatchId = numericDotaMatchId();
        var queued = matchImportRepository.createQueued(dotaMatchId, requester);
        matchImportRepository.markReady(queued.id(), "{}", "{}", players()).orElseThrow();
        jdbcTemplate.update(
                "update public.match_players set profile_id = ? where match_import_id = ?",
                player,
                queued.id());

        assertThat(matchImportRepository.canRead(queued.id(), player, false)).isTrue();
    }

    @Test
    void eventsAreWrittenAndReadInLifecycleOrderWithErrorCode() {
        UUID requestedBy = upsertProfile(UUID.randomUUID(), "organizer");
        String dotaMatchId = numericDotaMatchId();

        var queued = matchImportRepository.createQueued(dotaMatchId, requestedBy);
        var processing = matchImportRepository.markProcessing(
                queued.id(),
                requestedBy,
                "processing")
                .orElseThrow();
        matchImportRepository.markError(
                        processing.id(),
                        OpenDotaErrorCode.RATE_LIMITED,
                        "OpenDota rate limit exceeded.")
                .orElseThrow();

        var events = matchImportRepository.findEvents(queued.id());

        assertThat(events)
                .extracting(event -> event.eventType())
                .containsExactly(MatchImportStatus.QUEUED, MatchImportStatus.PROCESSING, MatchImportStatus.ERROR);
        assertThat(events.getLast().errorCode()).isEqualTo(OpenDotaErrorCode.RATE_LIMITED);
    }

    @Test
    void matchGameImportStatusFollowsMatchImportStatus() {
        UUID requestedBy = upsertProfile(UUID.randomUUID(), "organizer");
        String dotaMatchId = numericDotaMatchId();
        UUID matchGameId = insertMatchGame(requestedBy, dotaMatchId);

        var queued = matchImportRepository.createQueued(dotaMatchId, requestedBy);
        var processing = matchImportRepository.markProcessing(
                queued.id(),
                requestedBy,
                "processing")
                .orElseThrow();
        matchImportRepository.markError(
                        processing.id(),
                        OpenDotaErrorCode.PROVIDER_TIMEOUT,
                        "OpenDota request timed out.")
                .orElseThrow();

        String importStatus = jdbcTemplate.queryForObject(
                "select import_status::text from public.match_games where id = ?",
                String.class,
                matchGameId);

        assertThat(importStatus).isEqualTo("error");
    }

    @Test
    void markReadyReplacesPlayersInsteadOfDuplicatingThem() {
        UUID requestedBy = upsertProfile(UUID.randomUUID(), "organizer");
        String dotaMatchId = numericDotaMatchId();
        var queued = matchImportRepository.createQueued(dotaMatchId, requestedBy);

        matchImportRepository.markReady(queued.id(), "{}", "{}", players()).orElseThrow();
        matchImportRepository.markReady(queued.id(), "{}", "{}", players()).orElseThrow();

        Integer playerCount = jdbcTemplate.queryForObject(
                "select count(*) from public.match_players where match_import_id = ?",
                Integer.class,
                queued.id());

        assertThat(playerCount).isEqualTo(1);
    }

    @Test
    void markReadyLinksKnownHeroAndStoresOpenDotaHeroId() {
        UUID requestedBy = upsertProfile(UUID.randomUUID(), "organizer");
        String dotaMatchId = numericDotaMatchId();
        UUID heroId = insertHero(1);
        var queued = matchImportRepository.createQueued(dotaMatchId, requestedBy);

        matchImportRepository.markReady(queued.id(), "{}", "{}", players(1)).orElseThrow();

        UUID storedHeroId = jdbcTemplate.queryForObject(
                "select hero_id from public.match_players where match_import_id = ?",
                UUID.class,
                queued.id());
        Integer storedDotaHeroId = jdbcTemplate.queryForObject(
                "select dota_hero_id from public.match_players where match_import_id = ?",
                Integer.class,
                queued.id());

        assertThat(storedHeroId).isEqualTo(heroId);
        assertThat(storedDotaHeroId).isOne();
    }

    @Test
    void markReadyKeepsUnknownOpenDotaHeroIdWithoutFailing() {
        UUID requestedBy = upsertProfile(UUID.randomUUID(), "organizer");
        String dotaMatchId = numericDotaMatchId();
        var queued = matchImportRepository.createQueued(dotaMatchId, requestedBy);

        matchImportRepository.markReady(queued.id(), "{}", "{}", players(999_999)).orElseThrow();

        UUID storedHeroId = jdbcTemplate.queryForObject(
                "select hero_id from public.match_players where match_import_id = ?",
                UUID.class,
                queued.id());
        Integer storedDotaHeroId = jdbcTemplate.queryForObject(
                "select dota_hero_id from public.match_players where match_import_id = ?",
                Integer.class,
                queued.id());

        assertThat(storedHeroId).isNull();
        assertThat(storedDotaHeroId).isEqualTo(999_999);
        assertThat(matchImportRepository.findEvents(queued.id()))
                .as("#158: an unknown hero id leaves a diagnostic event")
                .anySatisfy(event -> assertThat(event.message())
                        .isEqualTo("Hero ids [999999] are not in the hero catalog. "
                                + "The players keep the ids; a hero sync links them."));
    }

    @Test
    void markReadyStoresMatchGameRawAndNormalizedPayloads() {
        UUID requestedBy = upsertProfile(UUID.randomUUID(), "organizer");
        String dotaMatchId = numericDotaMatchId();
        var queued = matchImportRepository.createQueued(dotaMatchId, requestedBy);

        matchImportRepository.markReady(queued.id(), normalized(dotaMatchId, players(1))).orElseThrow();

        var row = jdbcTemplate.queryForMap(
                """
                select
                  raw_response::text as raw_response,
                  normalized_payload::text as normalized_payload,
                  duration_seconds,
                  radiant_win,
                  winner_side
                from public.match_games
                where dota_match_id = ?
                """,
                dotaMatchId);

        assertThat(row.get("raw_response").toString()).contains("\"match_id\": " + dotaMatchId);
        assertThat(row.get("normalized_payload").toString()).contains("\"playersNormalized\": 1");
        assertThat(row.get("duration_seconds")).isEqualTo(1900);
        assertThat(row.get("radiant_win")).isEqualTo(true);
        assertThat(row.get("winner_side")).isEqualTo("RADIANT");
    }

    @Test
    void markReadyUpsertsPlayersByMatchGameAndPlayerSlot() {
        UUID requestedBy = upsertProfile(UUID.randomUUID(), "organizer");
        String dotaMatchId = numericDotaMatchId();
        var queued = matchImportRepository.createQueued(dotaMatchId, requestedBy);

        matchImportRepository.markReady(queued.id(), normalized(dotaMatchId, players(1, 8))).orElseThrow();
        matchImportRepository.markReady(queued.id(), normalized(dotaMatchId, players(1, 11))).orElseThrow();

        var row = jdbcTemplate.queryForMap(
                """
                select count(*) as player_count, max(kills) as kills
                from public.match_players
                where match_import_id = ?
                """,
                queued.id());

        assertThat(row.get("player_count")).isEqualTo(1L);
        assertThat(row.get("kills")).isEqualTo(11);
    }

    @Test
    void markReadyLinksKnownProfileByDotaAccountIdWithoutCreatingProfiles() {
        UUID requestedBy = upsertProfile(UUID.randomUUID(), "organizer");
        UUID playerProfileId = upsertProfile(UUID.randomUUID(), "player");
        String steamId = uniqueSteamId64();
        // The fixture account id is unique per profile; release it from an earlier run against the same database.
        jdbcTemplate.update(
                "update public.profiles set opendota_account_id = null where opendota_account_id = ?",
                39734273L);
        jdbcTemplate.update(
                """
                update public.profiles
                set opendota_account_id = ?,
                    steam_id = ?
                where id = ?
                """,
                39734273L,
                steamId,
                playerProfileId);
        String dotaMatchId = numericDotaMatchId();
        var queued = matchImportRepository.createQueued(dotaMatchId, requestedBy);

        matchImportRepository.markReady(queued.id(), normalized(dotaMatchId, players(1))).orElseThrow();

        var row = jdbcTemplate.queryForMap(
                """
                select profile_id, dota_account_id, steam_account_id
                from public.match_players
                where match_import_id = ?
                """,
                queued.id());

        assertThat(row.get("profile_id")).isEqualTo(playerProfileId);
        assertThat(row.get("dota_account_id")).isEqualTo(39734273L);
        assertThat(row.get("steam_account_id")).isEqualTo(steamId);
    }

    @Test
    void claimsAreExclusiveExpireAndFenceOffTheirPreviousHolder() {
        inRolledBackTransaction(() -> {
            UUID requester = upsertProfile(UUID.randomUUID(), "admin");
            String dotaMatchId = numericDotaMatchId();
            UUID importId = matchImportRepository.createQueued(dotaMatchId, requester).id();
            parkOtherImports(importId);

            ClaimedMatchImport first = matchImportRepository.claimNext(Duration.ofMinutes(5), 5).orElseThrow();
            assertThat(first.id()).isEqualTo(importId);
            assertThat(first.attemptCount()).isOne();
            assertThat(first.matchImport().status()).isEqualTo(MatchImportStatus.PROCESSING);
            assertThat(matchImportRepository.claimNext(Duration.ofMinutes(5), 5)).as("lease still active").isEmpty();

            jdbcTemplate.update(
                    "update public.match_imports set lease_expires_at = now() - interval '1 second' where id = ?",
                    importId);
            assertThat(matchImportRepository.completeClaim(importId, first.claimToken(), normalized(dotaMatchId, players()), null, null))
                    .as("an expired lease cannot write even before another worker claims the import")
                    .isEmpty();
            ClaimedMatchImport second = matchImportRepository.claimNext(Duration.ofMinutes(5), 5).orElseThrow();

            assertThat(second.attemptCount()).isEqualTo(2);
            assertThat(second.claimToken()).isNotEqualTo(first.claimToken());
            assertThat(matchImportRepository.completeClaim(importId, first.claimToken(), normalized(dotaMatchId, players()), null, null))
                    .as("the expired holder can no longer store its result")
                    .isEmpty();
            assertThat(matchImportRepository.completeClaim(importId, second.claimToken(), normalized(dotaMatchId, players()), null, null))
                    .get()
                    .extracting(MatchImport::status)
                    .isEqualTo(MatchImportStatus.READY);
            assertThat(jdbcTemplate.queryForObject(
                    "select claim_token is null and lease_expires_at is null from public.match_imports where id = ?",
                    Boolean.class,
                    importId)).isTrue();
            return null;
        });
    }

    @Test
    void retryLaterWaitsForItsTimeAndRequeueStartsTheAttemptBudgetOver() {
        inRolledBackTransaction(() -> {
            UUID requester = upsertProfile(UUID.randomUUID(), "admin");
            UUID importId = matchImportRepository.createQueued(numericDotaMatchId(), requester).id();
            parkOtherImports(importId);
            ClaimedMatchImport claimed = matchImportRepository.claimNext(Duration.ofMinutes(5), 5).orElseThrow();

            MatchImport waiting = matchImportRepository.retryClaimLater(
                            importId,
                            claimed.claimToken(),
                            OpenDotaErrorCode.RATE_LIMITED,
                            "OpenDota rate limit exceeded.",
                            Duration.ofSeconds(60))
                    .orElseThrow();

            assertThat(waiting.status()).isEqualTo(MatchImportStatus.QUEUED);
            assertThat(waiting.errorCode()).isEqualTo(OpenDotaErrorCode.RATE_LIMITED);
            assertThat(matchImportRepository.claimNext(Duration.ofMinutes(5), 5)).as("not due yet").isEmpty();
            assertThat(matchImportRepository.findEvents(importId).getLast().message())
                    .isEqualTo("OpenDota rate limit exceeded. Retrying in 60 s.");

            MatchImport requeued = matchImportRepository.requeue(importId, requester, "Retry requested; queued.").orElseThrow();
            assertThat(requeued.errorCode()).isNull();
            assertThat(matchImportRepository.claimNext(Duration.ofMinutes(5), 5).orElseThrow().attemptCount()).isOne();
            return null;
        });
    }

    @Test
    void importsWhoseClaimsKeepExpiringFailAtTheAttemptCap() {
        inRolledBackTransaction(() -> {
            UUID requester = upsertProfile(UUID.randomUUID(), "admin");
            UUID importId = matchImportRepository.createQueued(numericDotaMatchId(), requester).id();
            parkOtherImports(importId);
            matchImportRepository.claimNext(Duration.ofMinutes(5), 5).orElseThrow();
            jdbcTemplate.update(
                    """
                    update public.match_imports
                    set attempt_count = 3, lease_expires_at = now() - interval '1 second'
                    where id = ?
                    """,
                    importId);

            assertThat(matchImportRepository.claimNext(Duration.ofMinutes(5), 3)).isEmpty();
            assertThat(matchImportRepository.failAbandoned(3)).isOne();

            MatchImport failed = matchImportRepository.findById(importId).orElseThrow();
            assertThat(failed.status()).isEqualTo(MatchImportStatus.ERROR);
            assertThat(failed.errorCode()).isEqualTo(OpenDotaErrorCode.PROCESSING_ABANDONED);
            assertThat(matchImportRepository.claimNext(Duration.ofMinutes(5), 5)).isEmpty();
            return null;
        });
    }

    @Test
    void importWithANonNumericMatchIdIsNeverClaimedAndFailsInsteadOfBlockingTheQueue() {
        inRolledBackTransaction(() -> {
            UUID requester = upsertProfile(UUID.randomUUID(), "admin");
            UUID malformed = jdbcTemplate.queryForObject(
                    "insert into public.match_imports (dota_match_id, requested_by) values (?, ?) returning id",
                    UUID.class,
                    UUID.randomUUID().toString(),
                    requester);
            UUID valid = matchImportRepository.createQueued(numericDotaMatchId(), requester).id();
            parkOtherImports(valid);
            jdbcTemplate.update("update public.match_imports set status = 'queued' where id = ?", malformed);

            assertThat(matchImportRepository.claimNext(Duration.ofMinutes(5), 5).orElseThrow().id()).isEqualTo(valid);
            assertThat(matchImportRepository.failMalformed()).as("rows left by other tests may be swept too").isPositive();

            MatchImport failed = matchImportRepository.findById(malformed).orElseThrow();
            assertThat(failed.status()).isEqualTo(MatchImportStatus.ERROR);
            assertThat(failed.errorCode()).isEqualTo(OpenDotaErrorCode.MATCH_NOT_FOUND);
            assertThat(matchImportRepository.findEvents(malformed).getLast().message())
                    .isEqualTo("The Dota match id is not a number.");
            return null;
        });
    }

    @Test
    void completingALinkedClaimStoresSidesWinnerAndPlayerTeams() {
        inRolledBackTransaction(() -> {
            UUID organizer = upsertProfile(UUID.randomUUID(), "organizer");
            String dotaMatchId = numericDotaMatchId();
            UUID matchGameId = insertMatchGame(organizer, dotaMatchId);
            UUID matchId = jdbcTemplate.queryForObject(
                    "select match_id from public.match_games where id = ?", UUID.class, matchGameId);
            UUID radiant = insertTeam("Radiant Side");
            UUID dire = insertTeam("Dire Side");
            jdbcTemplate.update(
                    "update public.matches set team_a_id = ?, team_b_id = ? where id = ?",
                    dire,
                    radiant,
                    matchId);
            UUID importId = matchImportRepository.createQueued(dotaMatchId, organizer).id();
            parkOtherImports(importId);
            ClaimedMatchImport claimed = matchImportRepository.claimNext(Duration.ofMinutes(5), 5).orElseThrow();

            matchImportRepository.completeClaim(
                    importId,
                    claimed.claimToken(),
                    normalized(dotaMatchId, players()),
                    new ResolvedSides(radiant, dire, ResolvedSides.SideSource.ROSTER),
                    "{\"payloadSource\":\"cache\",\"rawRetention\":\"stub\"}");

            assertThat(jdbcTemplate.queryForMap(
                    """
                    select radiant_team_id, dire_team_id, winner_team_id, side_source, status::text as status
                    from public.match_games
                    where id = ?
                    """,
                    matchGameId))
                    .containsEntry("radiant_team_id", radiant)
                    .containsEntry("dire_team_id", dire)
                    .containsEntry("winner_team_id", radiant)
                    .containsEntry("side_source", "roster")
                    .containsEntry("status", "finished");
            assertThat(jdbcTemplate.queryForObject(
                    "select metadata ->> 'rawRetention' from public.match_imports where id = ?",
                    String.class,
                    importId)).isEqualTo("stub");
            assertThat(jdbcTemplate.queryForList(
                    "select team_id from public.match_players where match_game_id = ?",
                    UUID.class,
                    matchGameId)).containsExactly(radiant);
            return null;
        });
    }

    /** Pushes every other due import out of reach, inside the test's rolled-back transaction. */
    private void parkOtherImports(UUID keep) {
        jdbcTemplate.update(
                """
                update public.match_imports
                set next_attempt_at = now() + interval '1 day',
                    lease_expires_at = case when status = 'processing' then now() + interval '1 day' end
                where id <> ?
                  and status in ('queued', 'processing')
                """,
                keep);
    }

    private UUID insertTeam(String name) {
        String suffix = uniqueSuffix();
        return jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug) values (?, ?) returning id",
                UUID.class,
                name + " " + suffix,
                "side-team-" + suffix);
    }

    private UUID insertMatchGame(UUID organizerProfileId, String dotaMatchId) {
        String suffix = uniqueSuffix();
        UUID tournamentId = jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (
                  slug,
                  title,
                  status,
                  format,
                  organizer_profile_id,
                  starts_at,
                  is_public,
                  max_teams
                )
                values (
                  ?,
                  ?,
                  'published'::public.dotaops_tournament_status,
                  'single_elimination'::public.dotaops_tournament_format,
                  ?,
                  now() + interval '14 days',
                  true,
                  8
                )
                returning id
                """,
                UUID.class,
                "match-import-" + suffix,
                "Match Import " + suffix,
                organizerProfileId);
        UUID matchId = jdbcTemplate.queryForObject(
                """
                insert into public.matches (
                  tournament_id,
                  round_name,
                  round_number,
                  status,
                  best_of
                )
                values (?, 'Final', 1, 'scheduled'::public.dotaops_match_status, 1)
                returning id
                """,
                UUID.class,
                tournamentId);

        return jdbcTemplate.queryForObject(
                """
                insert into public.match_games (
                  match_id,
                  game_number,
                  dota_match_id
                )
                values (?, 1, ?)
                returning id
                """,
                UUID.class,
                matchId,
                dotaMatchId);
    }

    private static List<MatchPlayerImport> players() {
        return players(null);
    }

    private static List<MatchPlayerImport> players(Integer dotaHeroId) {
        return players(dotaHeroId, 8);
    }

    private static List<MatchPlayerImport> players(Integer dotaHeroId, int kills) {
        return List.of(new MatchPlayerImport(
                39734273L,
                null,
                dotaHeroId,
                0,
                "RADIANT",
                true,
                true,
                kills,
                2,
                12,
                100,
                8,
                500,
                650,
                12000,
                20000,
                500,
                300,
                20,
                1900,
                "{}",
                "{}"));
    }

    private static NormalizedMatchImport normalized(String dotaMatchId, List<MatchPlayerImport> players) {
        return new NormalizedMatchImport(
                new MatchGameImport(
                        dotaMatchId,
                        1900,
                        null,
                        null,
                        true,
                        22,
                        7,
                        42,
                        31,
                        "RADIANT",
                        "{\"match_id\": " + dotaMatchId + "}",
                        "{\"source\":\"OPENDOTA\",\"version\":1,\"playersNormalized\":" + players.size() + "}"),
                players);
    }

    private UUID insertHero(int dotaHeroId) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.heroes (
                  dota_hero_id,
                  name,
                  localized_name,
                  slug,
                  roles,
                  image_url,
                  icon_url
                )
                values (?, ?, ?, ?, '{}', ?, ?)
                on conflict (dota_hero_id) do update
                set localized_name = excluded.localized_name
                returning id
                """,
                UUID.class,
                dotaHeroId,
                "npc_dota_hero_antimage",
                "Anti-Mage",
                "antimage-" + uniqueSuffix(),
                "https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/antimage.png",
                "https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes/icons/antimage.png");
    }

    private static String numericDotaMatchId() {
        long value = Math.floorMod(UUID.randomUUID().getLeastSignificantBits(), 1_000_000_000_000_000_000L);
        return Long.toString(value + 1_000_000_000L);
    }
}

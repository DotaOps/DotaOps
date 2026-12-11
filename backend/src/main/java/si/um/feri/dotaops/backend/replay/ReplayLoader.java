package si.um.feri.dotaops.backend.replay;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import si.um.feri.dotaops.backend.analytics.service.AnalyticsRefreshService;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.common.security.DatabaseActorContext;
import si.um.feri.dotaops.backend.config.properties.MatchImportWorkerProperties;
import si.um.feri.dotaops.backend.config.properties.MatchPayloadProperties;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportStatus;
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;
import si.um.feri.dotaops.backend.opendota.service.CatalogSyncService;
import si.um.feri.dotaops.backend.opendota.service.CatalogSyncService.CatalogSyncResult;
import si.um.feri.dotaops.backend.opendota.service.HeroSyncService;
import si.um.feri.dotaops.backend.opendota.service.LinkedMatchImportService;
import si.um.feri.dotaops.backend.opendota.service.MatchImportProcessor;
import si.um.feri.dotaops.backend.opendota.domain.HeroCatalogSource;
import si.um.feri.dotaops.backend.opendota.service.OpenDotaClient;
import si.um.feri.dotaops.backend.opendota.service.OpenDotaConstantsCache;
import si.um.feri.dotaops.backend.replay.ReplayManifest.Event;
import si.um.feri.dotaops.backend.replay.ReplayManifest.Game;
import si.um.feri.dotaops.backend.replay.ReplayManifest.Group;
import si.um.feri.dotaops.backend.replay.ReplayManifest.Membership;
import si.um.feri.dotaops.backend.replay.ReplayManifest.RosterEntry;
import si.um.feri.dotaops.backend.replay.ReplayManifest.Series;
import si.um.feri.dotaops.backend.replay.ReplayManifest.Team;
import si.um.feri.dotaops.backend.replay.ReplayRepository.GroupTeamRow;
import si.um.feri.dotaops.backend.replay.ReplayRepository.ReplayGroupRow;
import si.um.feri.dotaops.backend.replay.ReplayRepository.ReplayMatchRow;
import si.um.feri.dotaops.backend.replay.ReplayRepository.SlotSource;
import si.um.feri.dotaops.backend.replay.ReplayRepository.StoredGame;

/**
 * Loads a replayed season into the database (plan section 4, "Replay command"):
 * <ol>
 *   <li>the hero catalog from the cached OpenDota {@code /heroes} list, so every player links to a hero;</li>
 *   <li>the {@code replay-bot} profile, which owns everything the replay writes;</li>
 *   <li>in one transaction, as {@code replay-bot}: player profiles, teams, membership stints, and per event the
 *       tournament, staff, approved registrations with roster snapshots, and finished series with locked slots;</li>
 *   <li>every game linked to its series through the linked-import path, one transaction per game;</li>
 *   <li>the import queue drained by the import worker's processor, reading payloads from the payload source
 *       (the raw cache under the {@code replay} profile);</li>
 *   <li>a check of every game against the manifest, then an analytics refresh.</li>
 * </ol>
 * Every row has a deterministic id, so a rerun updates in place and creates no duplicates.
 */
@Service
public class ReplayLoader {

    public static final UUID BOT_PROFILE_ID = ReplayNaming.id("profile:replay-bot");
    static final int MAX_STARTERS = 5;
    private static final Logger LOGGER = LoggerFactory.getLogger(ReplayLoader.class);

    private final ReplayRepository repository;
    private final LinkedMatchImportService linkService;
    private final MatchImportRepository matchImportRepository;
    private final MatchImportProcessor processor;
    private final MatchImportWorkerProperties workerProperties;
    private final MatchPayloadProperties payloadProperties;
    private final HeroSyncService heroSyncService;
    private final CatalogSyncService catalogSyncService;
    private final OpenDotaClient openDotaClient;
    private final AnalyticsRefreshService analyticsRefreshService;
    private final DatabaseActorContext databaseActorContext;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AuthenticatedActor bot = new AuthenticatedActor(null, BOT_PROFILE_ID, null, null, ProfileRole.ADMIN);

    public ReplayLoader(
            ReplayRepository repository,
            LinkedMatchImportService linkService,
            MatchImportRepository matchImportRepository,
            MatchImportProcessor processor,
            MatchImportWorkerProperties workerProperties,
            MatchPayloadProperties payloadProperties,
            HeroSyncService heroSyncService,
            CatalogSyncService catalogSyncService,
            OpenDotaClient openDotaClient,
            AnalyticsRefreshService analyticsRefreshService,
            DatabaseActorContext databaseActorContext,
            PlatformTransactionManager transactionManager
    ) {
        this.repository = repository;
        this.linkService = linkService;
        this.matchImportRepository = matchImportRepository;
        this.processor = processor;
        this.workerProperties = workerProperties;
        this.payloadProperties = payloadProperties;
        this.heroSyncService = heroSyncService;
        this.catalogSyncService = catalogSyncService;
        this.openDotaClient = openDotaClient;
        this.analyticsRefreshService = analyticsRefreshService;
        this.databaseActorContext = databaseActorContext;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * @param leagues            league ids to load; empty loads every event
     * @param organizerProfileId optional profile added as organizer staff to each replayed tournament
     * @param maxImportPasses    upper bound on worker passes while draining the import queue
     * @param reimport           queue games that are already imported again
     */
    public ReplayReport load(
            ReplayManifest manifest,
            Collection<Long> leagues,
            UUID organizerProfileId,
            int maxImportPasses,
            boolean reimport
    ) {
        List<Event> events = manifest.events().stream()
                .filter(event -> leagues.isEmpty() || leagues.contains(event.leagueId()))
                .sorted(Comparator.comparingInt(Event::loadOrder)
                        .thenComparing(Event::startsAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        if (events.isEmpty()) {
            throw new IllegalArgumentException("The manifest has no event with league id(s) %s.".formatted(leagues));
        }

        ReplayReport report = new ReplayReport(manifest.dataset());
        syncHeroes(report);
        syncCatalogs(report);
        // The bot is written before the actor context names it: audit rows reference the acting profile.
        transactionTemplate.executeWithoutResult(status -> repository.upsertBotProfile(BOT_PROFILE_ID));

        List<GameLink> links = transactionTemplate.execute(status -> {
            databaseActorContext.apply(bot);
            return loadStructure(manifest, events, organizerProfileId, report);
        });

        for (GameLink link : Objects.requireNonNull(links)) {
            linkGame(link, reimport, report);
        }

        int passes = 0;
        int batchSize = workerProperties.batchSize();
        while (passes < maxImportPasses && processor.processDueImports(batchSize) > 0) {
            passes++;
            if (passes % 10 == 0) {
                LOGGER.info("Replay import pass {}.", passes);
            }
        }
        report.importPasses(passes);

        verify(links, report);
        analyticsRefreshService.refreshNow("replay " + manifest.dataset());
        return report;
    }

    private List<GameLink> loadStructure(
            ReplayManifest manifest,
            List<Event> events,
            UUID organizerProfileId,
            ReplayReport report
    ) {
        Set<Long> leagueIds = new HashSet<>();
        events.forEach(event -> leagueIds.add(event.leagueId()));

        Set<UUID> ownedProfiles = new HashSet<>();
        Map<Long, UUID> profiles = upsertProfiles(manifest, events, ownedProfiles, report);
        Map<Long, UUID> teams = upsertTeams(manifest, events, profiles, report);
        SeasonMemberships memberships = upsertMemberships(manifest, events, leagueIds, profiles, teams, ownedProfiles, report);

        List<GameLink> links = new ArrayList<>();
        for (Event event : events) {
            links.addAll(loadEvent(manifest.dataset(), event, profiles, teams, memberships, organizerProfileId, report));
            report.event();
        }

        // Only now are the roster snapshots pointing at the current stints.
        repository.deleteMemberships(memberships.stale());
        report.staleMembershipsRemoved(memberships.stale().size());
        return links;
    }

    private Map<Long, UUID> upsertProfiles(
            ReplayManifest manifest,
            List<Event> events,
            Set<UUID> ownedProfiles,
            ReplayReport report
    ) {
        Set<Long> accounts = new TreeSet<>();
        events.forEach(event -> event.rosters().values().forEach(rows -> rows.forEach(row -> accounts.add(row.accountId()))));

        Map<Long, UUID> profiles = new LinkedHashMap<>();
        for (long accountId : accounts) {
            UUID replayId = ReplayNaming.id("profile:" + accountId);
            Optional<UUID> existing = repository.findProfileIdByAccount(accountId);
            if (existing.isPresent() && !existing.orElseThrow().equals(replayId)) {
                // A real profile already claims this account: link to it, never rewrite it.
                profiles.put(accountId, existing.orElseThrow());
                report.profileReused();
                continue;
            }

            String handle = manifest.players().getOrDefault(accountId, "player-" + accountId);
            String nickname = ReplayNaming.nicknameCandidates(handle, accountId).stream()
                    .filter(candidate -> !repository.nicknameTaken(candidate, replayId))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("No free nickname for account " + accountId));
            repository.upsertPlayerProfile(replayId, nickname, handle, accountId, manifest.dataset());
            profiles.put(accountId, replayId);
            ownedProfiles.add(replayId);
            report.profileWritten();
        }

        return profiles;
    }

    private Map<Long, UUID> upsertTeams(
            ReplayManifest manifest,
            List<Event> events,
            Map<Long, UUID> profiles,
            ReplayReport report
    ) {
        // The latest event's name, tag and logo win.
        Map<Long, Team> latest = new LinkedHashMap<>();
        events.stream()
                .sorted(Comparator.comparing(Event::startsAt, Comparator.nullsFirst(Comparator.naturalOrder())))
                .forEach(event -> event.teams().forEach(team -> latest.put(team.opendotaTeamId(), team)));

        Map<Long, UUID> teams = new LinkedHashMap<>();
        for (Team team : latest.values()) {
            UUID replayId = ReplayNaming.id("team:" + team.opendotaTeamId());
            Optional<UUID> existing = repository.findTeamIdByOpendotaId(team.opendotaTeamId());
            if (existing.isPresent() && !existing.orElseThrow().equals(replayId)) {
                teams.put(team.opendotaTeamId(), existing.orElseThrow());
                report.teamReused();
                continue;
            }

            String name = ReplayNaming.teamNameCandidates(team.name(), team.opendotaTeamId()).stream()
                    .filter(candidate -> !repository.teamNameTaken(candidate, replayId))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("No free name for team " + team.opendotaTeamId()));
            String slug = ReplayNaming.slugCandidates(name, "team-" + team.opendotaTeamId()).stream()
                    .filter(candidate -> !repository.teamSlugTaken(candidate, replayId))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("No free slug for team " + team.opendotaTeamId()));
            UUID captain = captain(manifest, events, team.opendotaTeamId(), profiles);
            repository.upsertTeam(replayId, name, team.tag(), slug, team.logoUrl(), team.opendotaTeamId(), captain,
                    manifest.dataset());
            teams.put(team.opendotaTeamId(), replayId);
            report.teamWritten();
        }

        return teams;
    }

    /**
     * The team's captain is the active player with the most games in the loaded events, ties broken by the lower
     * account id. This is arbitrary (OpenDota has no captain), and documented as such.
     */
    private static UUID captain(ReplayManifest manifest, List<Event> events, long teamId, Map<Long, UUID> profiles) {
        Set<Long> active = new HashSet<>();
        manifest.memberships().stream()
                .filter(membership -> membership.opendotaTeamId() == teamId && membership.leftAt() == null)
                .forEach(membership -> active.add(membership.accountId()));

        Map<Long, Integer> games = new HashMap<>();
        events.forEach(event -> event.rosters().getOrDefault(teamId, List.of())
                .forEach(row -> games.merge(row.accountId(), row.games(), Integer::sum)));

        return games.entrySet().stream()
                .filter(entry -> active.isEmpty() || active.contains(entry.getKey()))
                .min(Comparator.<Map.Entry<Long, Integer>>comparingInt(entry -> -entry.getValue())
                        .thenComparingLong(Map.Entry::getKey))
                .map(entry -> profiles.get(entry.getKey()))
                .orElse(null);
    }

    private SeasonMemberships upsertMemberships(
            ReplayManifest manifest,
            List<Event> events,
            Set<Long> leagueIds,
            Map<Long, UUID> profiles,
            Map<Long, UUID> teams,
            Set<UUID> ownedProfiles,
            ReplayReport report
    ) {
        Map<String, UUID> byEvent = new HashMap<>();
        Map<UUID, Membership> rows = new LinkedHashMap<>();
        for (Membership membership : manifest.memberships()) {
            UUID teamId = teams.get(membership.opendotaTeamId());
            UUID profileId = profiles.get(membership.accountId());
            if (teamId == null || profileId == null || membership.events().stream().noneMatch(leagueIds::contains)) {
                continue;
            }

            UUID memberId = ReplayNaming.id("team-member:%d:%d:%s".formatted(
                    membership.opendotaTeamId(), membership.accountId(), membership.joinedAt().toInstant()));
            rows.put(memberId, membership);
            membership.events().forEach(league -> byEvent.put(eventKey(league, membership.opendotaTeamId(), membership.accountId()), memberId));
        }

        List<UUID> stale = repository.findStaleMemberships(ownedProfiles, rows.keySet());
        repository.deactivateMemberships(stale);
        // Closed memberships first: a player who moved teams leaves the old roster before joining the new one, so the
        // one-active-team index (V46) holds after every statement of a reload.
        List<Map.Entry<UUID, Membership>> ordered = rows.entrySet().stream()
                .sorted(Comparator.comparing(entry -> entry.getValue().leftAt() == null))
                .toList();
        for (Map.Entry<UUID, Membership> entry : ordered) {
            Membership membership = entry.getValue();
            repository.upsertMembership(
                    entry.getKey(),
                    teams.get(membership.opendotaTeamId()),
                    profiles.get(membership.accountId()),
                    memberRole(events, membership),
                    membership.joinedAt(),
                    membership.leftAt());
            report.membership();
        }

        return new SeasonMemberships(byEvent, stale);
    }

    /**
     * A stint's role: {@code substitute} when the player was a substitute in the stint's latest loaded event,
     * otherwise the schema default {@code support}. Real positions come with position inference (#170, phase 2).
     */
    private static String memberRole(List<Event> events, Membership membership) {
        return events.stream()
                .filter(event -> membership.events().contains(event.leagueId()))
                .max(Comparator.comparing(Event::startsAt, Comparator.nullsFirst(Comparator.naturalOrder())))
                .flatMap(event -> event.rosters().getOrDefault(membership.opendotaTeamId(), List.of()).stream()
                        .filter(row -> row.accountId() == membership.accountId())
                        .findFirst())
                .map(row -> row.starter() ? "support" : "substitute")
                .orElse("support");
    }

    private List<GameLink> loadEvent(
            String dataset,
            Event event,
            Map<Long, UUID> profiles,
            Map<Long, UUID> teams,
            SeasonMemberships memberships,
            UUID organizerProfileId,
            ReplayReport report
    ) {
        UUID tournamentId = ReplayNaming.id("tournament:" + event.leagueId());
        String slug = ReplayNaming.slugCandidates(event.name(), "league-" + event.leagueId()).stream()
                .filter(candidate -> !repository.tournamentSlugTaken(candidate, tournamentId))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No free slug for league " + event.leagueId()));
        OffsetDateTime startsAt = event.series().stream()
                .flatMap(series -> series.games().stream())
                .map(Game::startTime)
                .min(Comparator.naturalOrder())
                .orElse(event.startsAt());
        OffsetDateTime endsAt = event.series().stream()
                .flatMap(series -> series.games().stream())
                .map(Game::endTime)
                .max(Comparator.naturalOrder())
                .orElse(startsAt);

        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("dataset", dataset);
        settings.put("source", "opendota-replay");
        settings.put("leagueId", event.leagueId());
        settings.put("teamSize", 5);
        settings.put("format", "groups_playoff");
        settings.put("replayProblems", event.problems());
        repository.upsertTournament(
                tournamentId,
                slug,
                event.name(),
                BOT_PROFILE_ID,
                Math.clamp(event.teams().size(), 2, 128),
                startsAt,
                endsAt,
                json(settings),
                "Professional Dota 2 event replayed from OpenDota league %d (%s).".formatted(event.leagueId(), dataset));
        repository.upsertStaff(tournamentId, BOT_PROFILE_ID, "owner");
        if (organizerProfileId != null && !organizerProfileId.equals(BOT_PROFILE_ID)) {
            if (repository.profileExists(organizerProfileId)) {
                repository.upsertStaff(tournamentId, organizerProfileId, "organizer");
            } else {
                report.problem("organizer profile %s does not exist; no organizer staff added".formatted(organizerProfileId));
            }
        }

        Map<Long, UUID> registrations = new HashMap<>();
        for (Team team : event.teams()) {
            UUID teamId = teams.get(team.opendotaTeamId());
            List<RosterEntry> roster = event.rosters().getOrDefault(team.opendotaTeamId(), List.of()).stream()
                    .filter(row -> profiles.containsKey(row.accountId()))
                    .sorted(Comparator.comparingInt((RosterEntry row) -> -row.games()).thenComparingLong(RosterEntry::accountId))
                    .toList();
            UUID captain = roster.isEmpty() ? null : profiles.get(roster.getFirst().accountId());
            UUID registrationId = repository.upsertRegistration(
                    ReplayNaming.id("registration:%d:%d".formatted(event.leagueId(), team.opendotaTeamId())),
                    tournamentId,
                    teamId,
                    captain,
                    BOT_PROFILE_ID,
                    startsAt,
                    json(Map.of("dataset", dataset, "source", "opendota-replay")));
            registrations.put(team.opendotaTeamId(), registrationId);
            report.registration();

            repository.resetRosterSnapshot(registrationId, roster.stream().map(row -> profiles.get(row.accountId())).toList());
            int starters = 0;
            for (RosterEntry row : roster) {
                boolean starter = row.starter() && starters < MAX_STARTERS;
                starters += starter ? 1 : 0;
                repository.upsertRosterMember(
                        registrationId,
                        profiles.get(row.accountId()),
                        memberships.memberFor(event.leagueId(), team.opendotaTeamId(), row.accountId()),
                        starter ? null : "substitute",
                        starter);
            }
        }

        Map<String, UUID> groupIds = loadGroups(dataset, event, tournamentId, teams, registrations, report);

        List<GameLink> links = new ArrayList<>();
        List<UUID> matchIds = new ArrayList<>();
        List<ReplayMatchRow> rows = new ArrayList<>();
        Map<String, Integer> positions = new HashMap<>();
        int seriesNumber = 0;
        List<Series> ordered = event.series().stream()
                .sorted(Comparator.comparing((Series series) -> series.games().getFirst().startTime()).thenComparing(Series::key))
                .toList();
        for (Series series : ordered) {
            seriesNumber++;
            if (series.teamIds().size() != 2 || !teams.keySet().containsAll(series.teamIds())) {
                report.problem("%s series %s does not have two known teams; skipped".formatted(event.name(), series.key()));
                continue;
            }

            long teamA = series.teamIds().get(0);
            long teamB = series.teamIds().get(1);
            UUID matchId = ReplayNaming.id("match:%d:%s".formatted(event.leagueId(), series.key()));
            int position = positions.merge(
                    series.stage() + "|" + series.bracketSection() + "|" + series.roundNumber(), 1, Integer::sum);
            UUID groupId = series.group() == null ? null : groupIds.get(series.group());
            if (series.group() != null && groupId == null) {
                report.problem("%s series %s: group %s is not in the manifest's groups; stored without a group"
                        .formatted(event.name(), series.key(), series.group()));
            }
            rows.add(new ReplayMatchRow(
                    matchId,
                    tournamentId,
                    series.stage(),
                    groupId,
                    series.bracketSection(),
                    series.roundName(),
                    series.roundNumber(),
                    position,
                    seriesNumber,
                    series.games().getFirst().startTime(),
                    series.games().stream().map(Game::endTime).max(Comparator.naturalOrder()).orElseThrow(),
                    series.bestOf(),
                    teams.get(teamA),
                    teams.get(teamB),
                    registrations.get(teamA),
                    registrations.get(teamB),
                    series.scoreOf(teamA),
                    series.scoreOf(teamB),
                    series.decidedWinnerTeamId() == null ? null : teams.get(series.decidedWinnerTeamId()),
                    slotSource(event, series, teamA, matchIds, report),
                    slotSource(event, series, teamB, matchIds, report),
                    json(matchSettings(dataset, series)),
                    notes(series)));
            matchIds.add(matchId);
            report.addSeries();
            if (series.incomplete()) {
                report.problem("%s series %s: OpenDota lists %d game(s) of a best-of-%d; stored without a winner"
                        .formatted(event.name(), series.key(), series.games().size(), series.bestOf()));
            }

            for (Game game : series.games()) {
                links.add(new GameLink(matchId, game));
            }
        }

        // A reload can drop a series (joined into another) or move one to another round or position. Delete the
        // dropped ones and free the moved positions first, so that the unique bracket-position index never sees two
        // series in one place halfway through.
        report.staleSeriesRemoved(repository.deleteMatchesOutside(tournamentId, matchIds));
        repository.releaseMovedBracketPositions(rows);
        rows.forEach(repository::upsertMatch);
        return links;
    }

    /**
     * Upserts the event's groups (stages.py) with their teams and deletes groups the manifest no longer lists. Returns
     * each group's id by name, for its series.
     */
    private Map<String, UUID> loadGroups(
            String dataset,
            Event event,
            UUID tournamentId,
            Map<Long, UUID> teams,
            Map<Long, UUID> registrations,
            ReplayReport report
    ) {
        List<ReplayGroupRow> groupRows = new ArrayList<>();
        List<GroupTeamRow> teamRows = new ArrayList<>();
        Map<String, UUID> ids = new HashMap<>();
        for (Group group : event.groups()) {
            UUID groupId = ReplayNaming.id("group:%d:%s".formatted(event.leagueId(), group.name()));
            Map<String, Object> settings = new LinkedHashMap<>();
            settings.put("dataset", dataset);
            settings.put("stage", group.stage());
            settings.put("format", group.format());
            groupRows.add(new ReplayGroupRow(groupId, tournamentId, group.name(), group.sortOrder(), json(settings)));
            ids.put(group.name(), groupId);
            for (Long opendotaTeamId : group.teamIds()) {
                if (teams.containsKey(opendotaTeamId)) {
                    teamRows.add(new GroupTeamRow(groupId, teams.get(opendotaTeamId), registrations.get(opendotaTeamId)));
                } else {
                    report.problem("%s %s: team %d is not an event team; left out of the group"
                            .formatted(event.name(), group.name(), opendotaTeamId));
                }
            }
        }

        repository.releaseGroups(tournamentId, groupRows);
        repository.releaseGroupTeams(tournamentId, teamRows);
        for (ReplayGroupRow group : groupRows) {
            repository.upsertGroup(group);
            report.group();
        }
        teamRows.forEach(repository::upsertGroupTeam);
        return ids;
    }

    /** The series a team's slot came from in a derived bracket, when that series is loaded too. */
    private static SlotSource slotSource(Event event, Series series, long teamId, List<UUID> loaded, ReplayReport report) {
        ReplayManifest.Source source = series.sources().get(teamId);
        if (source == null) {
            return null;
        }

        UUID sourceMatchId = ReplayNaming.id("match:%d:%s".formatted(event.leagueId(), source.seriesKey()));
        if (!loaded.contains(sourceMatchId)) {
            report.problem("%s series %s: slot source %s is not loaded; the slot keeps no source"
                    .formatted(event.name(), series.key(), source.seriesKey()));
            return null;
        }

        return new SlotSource(source.type(), sourceMatchId);
    }

    private static Map<String, Object> matchSettings(String dataset, Series series) {
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("dataset", dataset);
        settings.put("seriesKey", series.key());
        settings.put("seriesId", series.seriesId());
        settings.put("incomplete", series.incomplete());
        settings.put("draw", series.draw());
        return settings;
    }

    private static String notes(Series series) {
        if (series.draw()) {
            return "The series ended in a draw; it is stored without a winner.";
        }

        if (series.incomplete()) {
            return "OpenDota lists only %d game(s) of this best-of-%d series, so its result is left open."
                    .formatted(series.games().size(), series.bestOf());
        }

        return null;
    }

    /** Upserts the hero catalog from {@code heroes.json} in the raw cache, written by {@code fetch.py}. */
    private void syncHeroes(ReplayReport report) {
        Path heroes = payloadProperties.cacheDirectory().resolve("heroes.json");
        if (!Files.isRegularFile(heroes)) {
            report.problem("%s is missing; heroes link only to the existing catalog (run fetch.py)".formatted(heroes));
            return;
        }

        try {
            report.heroesSynced(heroSyncService.syncHeroes(
                    openDotaClient.parseHeroes(Files.readString(heroes)), HeroCatalogSource.OPENDOTA_CACHE).syncedCount());
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read " + heroes, exception);
        }
    }

    /**
     * Upserts the item, ability and patch catalogs from the constants in the raw cache, written by {@code fetch.py}.
     * Games import without them; their item and ability ids then show as unknown until the catalogs are synced.
     */
    private void syncCatalogs(ReplayReport report) {
        OpenDotaConstantsCache constants = new OpenDotaConstantsCache(payloadProperties.cacheDirectory());
        constants.read().ifPresentOrElse(
                read -> {
                    CatalogSyncResult result = catalogSyncService.sync(read);
                    report.catalogsSynced(result.items(), result.abilities(), result.patches());
                },
                () -> report.problem("%s has no constants index; the item, ability and patch catalogs are not synced (run fetch.py)"
                        .formatted(constants.directory())));
    }

    private void linkGame(GameLink link, boolean reimport, ReplayReport report) {
        String dotaMatchId = Long.toString(link.game().matchId());
        try {
            transactionTemplate.executeWithoutResult(status -> {
                databaseActorContext.apply(bot);
                linkService.linkTrusted(link.matchId(), dotaMatchId, link.game().gameNumber(), BOT_PROFILE_ID);
                matchImportRepository.findByDotaMatchId(dotaMatchId)
                        .filter(matchImport -> matchImport.status() == MatchImportStatus.ERROR
                                || (reimport && matchImport.status() == MatchImportStatus.READY))
                        .ifPresent(matchImport -> matchImportRepository.requeue(
                                matchImport.id(), BOT_PROFILE_ID, "Queued again by the replay."));
            });
            report.gameLinked();
        } catch (RuntimeException exception) {
            report.problem("game %s could not be linked: %s".formatted(dotaMatchId, exception.getMessage()));
        }
    }

    /** Every game must be imported (ready), with ten players and the manifest's winner. */
    private void verify(List<GameLink> links, ReplayReport report) {
        Map<String, Game> expected = new LinkedHashMap<>();
        links.forEach(link -> expected.put(Long.toString(link.game().matchId()), link.game()));
        Map<String, StoredGame> stored = new HashMap<>();
        repository.findStoredGames(expected.keySet()).forEach(game -> stored.put(game.dotaMatchId(), game));

        expected.forEach((dotaMatchId, game) -> {
            StoredGame actual = stored.get(dotaMatchId);
            if (actual == null) {
                report.gameNotReady("not linked");
                return;
            }

            if (!"ready".equals(actual.importStatus())) {
                report.gameNotReady(actual.errorCode() == null ? actual.importStatus() : "error " + actual.errorCode());
                return;
            }

            report.gameReady();
            if (!Objects.equals(actual.winnerOpendotaTeamId(), game.winnerTeamId())) {
                report.winnerMismatch();
                report.problem("game %s: stored winner %s, manifest winner %s"
                        .formatted(dotaMatchId, actual.winnerOpendotaTeamId(), game.winnerTeamId()));
            }

            if (actual.playersWithoutHero() > 0) {
                report.gameWithoutHeroes();
            }

            if (actual.players() != 10) {
                report.problem("game %s has %d player rows".formatted(dotaMatchId, actual.players()));
            }
        });
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize replay settings.", exception);
        }
    }

    private static String eventKey(long leagueId, long teamId, long accountId) {
        return leagueId + ":" + teamId + ":" + accountId;
    }

    private record GameLink(UUID matchId, Game game) {
    }

    private record SeasonMemberships(Map<String, UUID> byEvent, List<UUID> stale) {

        UUID memberFor(long leagueId, long teamId, long accountId) {
            return byEvent.get(eventKey(leagueId, teamId, accountId));
        }
    }
}

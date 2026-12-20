package si.um.feri.dotaops.backend.tournament.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ConflictException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.common.error.StaleStateException;
import si.um.feri.dotaops.backend.common.security.DatabaseActorContext;
import si.um.feri.dotaops.backend.tournament.domain.BracketMatch;
import si.um.feri.dotaops.backend.tournament.domain.BracketParticipant;
import si.um.feri.dotaops.backend.tournament.domain.BracketMatchSlot;
import si.um.feri.dotaops.backend.tournament.domain.GroupStanding;
import si.um.feri.dotaops.backend.tournament.domain.MatchSlotName;
import si.um.feri.dotaops.backend.tournament.domain.MatchSlotSourceType;
import si.um.feri.dotaops.backend.tournament.domain.MatchStatus;
import si.um.feri.dotaops.backend.tournament.domain.RoundRobinSchedule;
import si.um.feri.dotaops.backend.tournament.domain.Tournament;
import si.um.feri.dotaops.backend.tournament.domain.TournamentFormat;
import si.um.feri.dotaops.backend.tournament.domain.TournamentGroup;
import si.um.feri.dotaops.backend.tournament.domain.TournamentGroupTeam;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStatus;
import si.um.feri.dotaops.backend.tournament.domain.TournamentMatch;
import si.um.feri.dotaops.backend.tournament.dto.BracketResponse;
import si.um.feri.dotaops.backend.tournament.dto.GenerateBracketRequest;
import si.um.feri.dotaops.backend.tournament.repository.CreateBracketMatchCommand;
import si.um.feri.dotaops.backend.tournament.repository.CreateMatchSlotCommand;
import si.um.feri.dotaops.backend.tournament.repository.TournamentBracketRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentGroupRepository;
import si.um.feri.dotaops.backend.tournament.repository.MatchRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;

@Service
public class TournamentBracketService {

    private static final String DEFAULT_STAGE_NAME = "Playoffs";
    private static final String BRACKET_TYPE = "single_elimination";
    private static final int MAX_STAGE_NAME_LENGTH = 80;
    private static final int QUALIFIERS_PER_GROUP = 2;

    private final TournamentBracketRepository bracketRepository;
    private final TournamentRepository tournamentRepository;
    private final TournamentGroupRepository groupRepository;
    private final MatchRepository matchRepository;
    private final CurrentUserProvider currentUserProvider;
    private final DatabaseActorContext databaseActorContext;
    private final MatchAdvancementService matchAdvancementService;

    public TournamentBracketService(
            TournamentBracketRepository bracketRepository,
            TournamentRepository tournamentRepository,
            TournamentGroupRepository groupRepository,
            MatchRepository matchRepository,
            CurrentUserProvider currentUserProvider,
            DatabaseActorContext databaseActorContext,
            MatchAdvancementService matchAdvancementService
    ) {
        this.bracketRepository = bracketRepository;
        this.tournamentRepository = tournamentRepository;
        this.groupRepository = groupRepository;
        this.matchRepository = matchRepository;
        this.currentUserProvider = currentUserProvider;
        this.databaseActorContext = databaseActorContext;
        this.matchAdvancementService = matchAdvancementService;
    }

    /** Remove only the unplayed main draw the organizer actually confirmed. */
    @Transactional
    public int resetBracket(UUID tournamentId, List<UUID> expectedMatchIds) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        tournamentRepository.lockForUpdate(tournamentId);
        Tournament tournament = findTournament(tournamentId);
        ensureCanManage(actor, tournamentId);
        if (tournament.status() == TournamentStatus.FINISHED || tournament.status() == TournamentStatus.ARCHIVED
                || tournament.format() == TournamentFormat.ROUND_ROBIN) {
            throw new ConflictException("This tournament has no editable elimination bracket.");
        }
        List<BracketMatch> matches = bracketRepository.findBracket(tournamentId, DEFAULT_STAGE_NAME);
        var expected = new HashSet<>(expectedMatchIds);
        if (matches.isEmpty() || expected.size() != expectedMatchIds.size() || expected.size() != matches.size()
                || matches.stream().anyMatch(match -> match.groupId() != null || match.bracketPosition() < 1
                        || !expected.contains(match.id()))) {
            throw new StaleStateException("The bracket has changed. Reload it before resetting.");
        }
        if (bracketRepository.hasBlockingMatchesForRegeneration(tournamentId, DEFAULT_STAGE_NAME)) {
            throw new ConflictException("A bracket with results, live matches or linked games cannot be cleared.");
        }
        databaseActorContext.apply(actor);
        bracketRepository.deleteBracket(tournamentId, DEFAULT_STAGE_NAME);
        return matches.size();
    }

    @Transactional
    public BracketResponse generateBracket(UUID tournamentId, GenerateBracketRequest request) {
        String stageName = normalizeStageName(request == null ? null : request.stageName());
        boolean forceRegenerate = request != null && Boolean.TRUE.equals(request.forceRegenerate());
        AuthenticatedActor actor = currentUserProvider.requireActor();
        tournamentRepository.lockForUpdate(tournamentId);
        Tournament tournament = findTournament(tournamentId);
        ensureCanManage(actor, tournament.id());
        if (tournament.status() == TournamentStatus.FINISHED || tournament.status() == TournamentStatus.ARCHIVED) {
            throw new ConflictException("Brackets cannot be generated after the tournament closes.");
        }
        if (tournament.format() == TournamentFormat.ROUND_ROBIN) {
            throw new ConflictException("Round-robin tournaments use the group standings as their final result.");
        }
        if (tournament.format() == TournamentFormat.GROUPS_PLAYOFF && !DEFAULT_STAGE_NAME.equals(stageName)) {
            throw new BadRequestException("Group-stage qualifiers must play in the Playoffs stage.");
        }

        if (tournament.settings().checkInEnabled() && tournamentRepository.hasMissingCheckIns(tournamentId)) {
            throw new ConflictException("Confirm attendance for all approved teams before generating the bracket.");
        }
        boolean alreadyGenerated = bracketRepository.bracketExists(tournament.id(), stageName);
        if (alreadyGenerated) {
            if (!forceRegenerate) {
                throw new ConflictException("Bracket already exists for this tournament stage.");
            }

            if (bracketRepository.hasBlockingMatchesForRegeneration(tournament.id(), stageName)) {
                throw new ConflictException("Bracket cannot be regenerated after competition or linked imports have been recorded.");
            }
        }

        List<BracketParticipant> eligible = tournament.format() == TournamentFormat.GROUPS_PLAYOFF
                ? playoffParticipants(tournament.id()) : bracketRepository.findApprovedParticipants(tournament.id());
        // Older clients submit their displayed order. Never let it override the approved entries.
        if (request != null && request.teamOrder() != null
                && !request.teamOrder().equals(eligible.stream().map(BracketParticipant::teamId).toList())) {
            throw new ConflictException("Placement is automatic. Refresh the list of approved teams.");
        }
        List<SeededParticipant> participants = seededParticipants(eligible);
        if (participants.size() < 2) {
            throw new BadRequestException("Tournament must have at least 2 approved teams before generating a bracket.");
        }

        if (tournament.format() != TournamentFormat.GROUPS_PLAYOFF && participants.size() < tournament.settings().minTeams()) {
            throw new ConflictException("Approve the minimum number of teams before generating a bracket.");
        }

        databaseActorContext.apply(actor);
        if (alreadyGenerated) {
            bracketRepository.deleteBracket(tournament.id(), stageName);
        }
        int bracketSize = nextPowerOfTwo(participants.size());
        Map<Integer, SeededParticipant> participantsBySeed = participants.stream()
                .collect(Collectors.toMap(SeededParticipant::effectiveSeed, Function.identity()));
        List<BracketMatch> generatedMatches;
        try {
            generatedMatches = createMatches(
                    tournament,
                    null,
                    stageName,
                    bracketSize,
                    participants.size(),
                    participantsBySeed);
        } catch (DataIntegrityViolationException exception) {
            // V48's index refuses a second match at the same position: another request generated this stage.
            if (isBracketPositionConflict(exception)) {
                throw new ConflictException("Bracket already exists for this tournament stage.");
            }
            throw exception;
        }
        advanceGeneratedByeMatches(generatedMatches, actor.profileId());
        generatedMatches = bracketRepository.findBracket(tournament.id(), stageName);

        return BracketResponse.from(tournament.id(), stageName, BRACKET_TYPE, bracketSize, generatedMatches);
    }

    Map<UUID, BracketParticipant> approvedParticipants(UUID tournamentId) {
        return bracketRepository.findApprovedParticipants(tournamentId).stream()
                .collect(Collectors.toMap(BracketParticipant::teamId, Function.identity()));
    }

    List<BracketResponse> groupBrackets(UUID tournamentId) {
        var pools = bracketRepository.findGroupBrackets(tournamentId).stream()
                .collect(Collectors.groupingBy(BracketMatch::groupId));
        return pools.values().stream().map(matches -> BracketResponse.from(tournamentId,
                        matches.getFirst().stageName(), bracketType(matches),
                        inferBracketSize(matches), matches))
                .sorted(Comparator.comparing(BracketResponse::stageName))
                .toList();
    }

    // Called with the tournament locked, after checking group membership and attendance.
    int generateGroupBracket(Tournament tournament, TournamentGroup group, List<UUID> teams,
                             Map<UUID, BracketParticipant> approved, UUID actorId) {
        String name = "G" + group.sortOrder() + " · " + group.name();
        int length = Math.min(MAX_STAGE_NAME_LENGTH, name.length());
        if (Character.isHighSurrogate(name.charAt(length - 1))) length--;
        String stage = name.substring(0, length).stripTrailing();
        groupRepository.markKnockout(group.id(), stage);
        Map<Integer, SeededParticipant> seeds = new HashMap<>();
        for (int i = 0; i < teams.size(); i++) {
            var team = approved.get(teams.get(i));
            if (team == null) {
                throw new ConflictException("Refresh the group. A team is no longer approved.");
            }
            seeds.put(i + 1, new SeededParticipant(new BracketParticipant(team.registrationId(), team.teamId(),
                    team.teamName(), null, team.registeredAt()), i + 1));
        }
        var upper = createMatches(tournament, group.id(), stage, nextPowerOfTwo(teams.size()), teams.size(), seeds);
        if (teams.size() > 2) {
            createLowerBracket(tournament, group.id(), stage, upper);
        }
        advanceGeneratedByeMatches(upper, actorId);
        return 2 * teams.size() - 3;
    }

    private record Feeder(UUID matchId, MatchSlotSourceType type) {}

    // Upper losers drop into the opposite side of the lower bracket. A bye has no loser.
    // The upper winner qualifies immediately. The lower final awards only second place.
    private void createLowerBracket(Tournament tournament, UUID groupId, String stage, List<BracketMatch> upper) {
        var rounds = upper.stream().collect(Collectors.groupingBy(BracketMatch::roundNumber));
        int round = rounds.size();
        List<Feeder> survivors = new ArrayList<>();
        for (int i = 1; i <= rounds.size(); i++) {
            var sources = rounds.get(i);
            List<Feeder> entrants = new ArrayList<>();
            for (var source : sources) {
                entrants.add("finished".equals(source.status()) ? null : new Feeder(source.id(), MatchSlotSourceType.LOSER));
            }
            if (i > 1) {
                round++;
                for (int j = 0; j < entrants.size(); j++) {
                    var survivor = survivors.get(survivors.size() - 1 - j);
                    entrants.set(j, lowerMatch(tournament, groupId, stage, round, j + 1, i == rounds.size()
                            ? "2nd place" : "Lower round " + (round - rounds.size()), entrants.get(j), survivor));
                }
            }
            if (i == rounds.size()) break;
            survivors = new ArrayList<>();
            round++;
            for (int j = 0; j < entrants.size(); j += 2) {
                survivors.add(lowerMatch(tournament, groupId, stage, round, j / 2 + 1,
                        "Lower round " + (round - rounds.size()), entrants.get(j), entrants.get(j + 1)));
            }
        }
    }

    private Feeder lowerMatch(Tournament tournament, UUID groupId, String stage, int round, int position,
                              String name, Feeder left, Feeder right) {
        if (left == null) return right;
        if (right == null) return left;
        var match = bracketRepository.createMatch(new CreateBracketMatchCommand(
                tournament.id(), groupId, "lower", stage, name, round, position, "scheduled",
                tournament.settings().bestOf(), null, null, null, null));
        createFeederSlot(match.id(), 1, left);
        createFeederSlot(match.id(), 2, right);
        return new Feeder(match.id(), MatchSlotSourceType.WINNER);
    }

    private void createFeederSlot(UUID target, int number, Feeder feeder) {
        bracketRepository.createSlot(new CreateMatchSlotCommand(target, MatchSlotName.fromSlotNumber(number),
                feeder.type(), null, feeder.matchId(), null, null,
                feeder.type() == MatchSlotSourceType.LOSER ? "Loser of match" : "Winner of match"));
    }

    void ensureGroupCorrectionPreservesPlayoffSeeds(UUID tournamentId) {
        List<UUID> seededTeams = bracketRepository.findBracket(tournamentId, DEFAULT_STAGE_NAME).stream()
                .filter(match -> match.roundNumber() == 1)
                .flatMap(match -> match.slots().stream())
                .filter(slot -> slot.sourceType() == MatchSlotSourceType.SEED && slot.seedNumber() != null)
                .sorted(Comparator.comparingInt(BracketMatchSlot::seedNumber))
                .map(BracketMatchSlot::teamId)
                .toList();
        if (!seededTeams.isEmpty()
                && !seededTeams.equals(playoffParticipants(tournamentId).stream().map(BracketParticipant::teamId).toList())) {
            throw new ConflictException("This correction would change the generated playoff seeds.");
        }
    }

    private List<BracketParticipant> playoffParticipants(UUID tournamentId) {
        var groups = groupRepository.findByTournamentId(tournamentId);
        var approved = approvedParticipants(tournamentId);
        var brackets = bracketRepository.findGroupBrackets(tournamentId);
        if (!brackets.isEmpty()) {
            return knockoutQualifiers(tournamentId, groups, brackets, approved);
        }

        // Preserve the results of existing round-robin groups.
        var groupIds = groups.stream().map(group -> group.id()).collect(Collectors.toSet());
        var groupMatches = matchRepository.findOrganizerByTournamentId(tournamentId).stream()
                .filter(match -> match.groupId() != null && groupIds.contains(match.groupId()))
                .toList();
        if (groups.size() < 2 || groupMatches.stream().anyMatch(match -> match.status() != MatchStatus.FINISHED)) {
            throw new ConflictException("Complete the group stage before generating the playoffs.");
        }

        var groupStandings = groupRepository.findOrganizerStandingsByTournamentId(tournamentId).stream()
                .filter(standing -> approved.containsKey(standing.teamId()))
                .collect(Collectors.groupingBy(GroupStanding::groupId));
        if (groupStandings.values().stream().flatMap(List::stream).map(GroupStanding::teamId).distinct().count() != approved.size()) {
            throw new ConflictException("Assign all active approved teams to groups before generating the playoffs.");
        }
        if (groups.stream().anyMatch(group -> groupStandings.getOrDefault(group.id(), List.of()).size() < QUALIFIERS_PER_GROUP)) {
            throw new ConflictException("Each group must have at least two active approved teams to qualify.");
        }

        var byGroup = groupMatches.stream().collect(Collectors.groupingBy(TournamentMatch::groupId));
        List<BracketParticipant> winners = new ArrayList<>();
        List<BracketParticipant> runners = new ArrayList<>();
        for (var group : groups) {
            var ranked = groupStandings.get(group.id()).stream().sorted(Comparator.comparingInt(GroupStanding::rank)).toList();
            var teams = ranked.stream().map(GroupStanding::teamId).collect(Collectors.toSet());
            var fixtures = byGroup.getOrDefault(group.id(), List.of());
            if (!RoundRobinSchedule.complete(fixtures, teams)) {
                throw new ConflictException("Complete the group stage before generating the playoffs.");
            }
            winners.add(approved.get(ranked.getFirst().teamId()));
            runners.add(approved.get(ranked.get(1).teamId()));
        }

        return playoffSeeds(winners, runners);
    }

    private List<BracketParticipant> knockoutQualifiers(UUID tournamentId, List<TournamentGroup> groups,
                                                        List<BracketMatch> matches, Map<UUID, BracketParticipant> approved) {
        var assignments = groupRepository.findAssignments(tournamentId);
        if (groups.size() < 2 || assignments.size() != approved.size()
                || !assignments.stream().map(TournamentGroupTeam::teamId).collect(Collectors.toSet()).equals(approved.keySet())
                || matches.stream().anyMatch(match -> !"finished".equals(match.status()))) {
            throw new ConflictException("Complete the group brackets for all approved teams before generating the playoffs.");
        }
        var members = assignments.stream().collect(Collectors.groupingBy(TournamentGroupTeam::groupId,
                Collectors.mapping(TournamentGroupTeam::teamId, Collectors.toSet())));
        var byGroup = matches.stream().collect(Collectors.groupingBy(BracketMatch::groupId));
        List<BracketParticipant> winners = new ArrayList<>();
        List<BracketParticipant> runners = new ArrayList<>();
        for (var group : groups) {
            var teams = members.get(group.id());
            var fixtures = byGroup.getOrDefault(group.id(), List.of());
            if (teams == null || teams.size() < QUALIFIERS_PER_GROUP
                    || fixtures.size() != (nextPowerOfTwo(teams.size()) - 1) + (teams.size() - 2)) {
                throw new ConflictException("Decide both qualifying places in each group first.");
            }
            var first = decidedGroupFinal(fixtures, false);
            UUID winner = first.winnerTeamId();
            UUID runner = teams.size() == 2
                    ? (winner.equals(first.teamAId()) ? first.teamBId() : first.teamAId())
                    : decidedGroupFinal(fixtures, true).winnerTeamId();
            if (winner.equals(runner) || !teams.contains(winner) || !teams.contains(runner)) {
                throw new ConflictException("The group results do not match the approved teams.");
            }
            winners.add(approved.get(winner));
            runners.add(approved.get(runner));
        }
        return playoffSeeds(winners, runners);
    }

    private BracketMatch decidedGroupFinal(List<BracketMatch> fixtures, boolean lower) {
        return fixtures.stream()
                .filter(match -> "lower".equals(match.bracketSection()) == lower)
                .max(Comparator.comparingInt(BracketMatch::roundNumber))
                .filter(match -> match.teamAId() != null && match.teamBId() != null && match.winnerTeamId() != null)
                .orElseThrow(() -> new ConflictException("Decide both qualifying places in each group first."));
    }

    private List<BracketParticipant> playoffSeeds(List<BracketParticipant> winners, List<BracketParticipant> runners) {
        // Put both qualifiers from each group in opposite halves, even with byes.
        int size = nextPowerOfTwo(winners.size() * 2);
        var upper = new HashSet<>(seedPlacement(size).subList(0, size / 2));
        List<BracketParticipant> seeds = new ArrayList<>(winners);
        List<BracketParticipant> upperRunners = new ArrayList<>();
        List<BracketParticipant> lowerRunners = new ArrayList<>();
        for (int i = 0; i < runners.size(); i++) {
            (upper.contains(i + 1) ? lowerRunners : upperRunners).add(runners.get(i));
        }
        for (int seed = winners.size() + 1; seed <= winners.size() * 2; seed++) {
            seeds.add((upper.contains(seed) ? upperRunners : lowerRunners).removeFirst());
        }
        return seeds.stream()
                .map(team -> new BracketParticipant(team.registrationId(), team.teamId(), team.teamName(), null, team.registeredAt()))
                .toList();
    }

    private String bracketType(List<BracketMatch> matches) {
        return matches.stream().anyMatch(match -> "lower".equals(match.bracketSection()))
                ? "double_elimination" : BRACKET_TYPE;
    }

    @Transactional(readOnly = true)
    public BracketResponse getPublicBracket(UUID tournamentId, String requestedStageName) {
        String stageName = normalizeStageName(requestedStageName);
        if (!bracketRepository.publicTournamentExists(tournamentId)) {
            throw new ResourceNotFoundException("Tournament", "id", tournamentId);
        }

        List<BracketMatch> matches = bracketRepository.findBracket(tournamentId, stageName);
        return BracketResponse.fromPublic(tournamentId, stageName, bracketType(matches), inferBracketSize(matches), matches);
    }

    @Transactional(readOnly = true)
    public BracketResponse getOrganizerBracket(UUID tournamentId, String requestedStageName) {
        String stageName = normalizeStageName(requestedStageName);
        AuthenticatedActor actor = currentUserProvider.requireActor();
        Tournament tournament = findTournament(tournamentId);
        ensureCanManage(actor, tournament.id());

        List<BracketMatch> matches = bracketRepository.findBracket(tournament.id(), stageName);
        return BracketResponse.from(tournament.id(), stageName, bracketType(matches), inferBracketSize(matches), matches);
    }

    private List<BracketMatch> createMatches(
            Tournament tournament,
            UUID groupId,
            String stageName,
            int bracketSize,
            int approvedTeamCount,
            Map<Integer, SeededParticipant> participantsBySeed
    ) {
        List<BracketMatch> previousRoundMatches = createFirstRoundMatches(
                tournament,
                groupId,
                stageName,
                bracketSize,
                approvedTeamCount,
                participantsBySeed);

        List<BracketMatch> generated = new ArrayList<>(previousRoundMatches);
        int roundNumber = 2;
        while (previousRoundMatches.size() > 1) {
            List<BracketMatch> roundMatches = new ArrayList<>();
            for (int index = 0; index < previousRoundMatches.size(); index += 2) {
                int bracketPosition = (index / 2) + 1;
                BracketMatch leftSource = previousRoundMatches.get(index);
                BracketMatch rightSource = previousRoundMatches.get(index + 1);
                BracketMatch match = bracketRepository.createMatch(new CreateBracketMatchCommand(
                        tournament.id(),
                        groupId,
                        groupId == null ? null : "upper",
                        stageName,
                        groupId != null && previousRoundMatches.size() == 2 ? "1st place" : roundName(bracketSize, roundNumber),
                        roundNumber,
                        bracketPosition,
                        "scheduled",
                        tournament.settings().bestOf(),
                        null,
                        null,
                        null,
                        null));

                bracketRepository.createSlot(winnerSlot(match.id(), 1, leftSource.id()));
                bracketRepository.createSlot(winnerSlot(match.id(), 2, rightSource.id()));
                roundMatches.add(match);
            }

            generated.addAll(roundMatches);
            previousRoundMatches = roundMatches;
            roundNumber++;
        }

        return generated;
    }

    private List<BracketMatch> createFirstRoundMatches(
            Tournament tournament,
            UUID groupId,
            String stageName,
            int bracketSize,
            int approvedTeamCount,
            Map<Integer, SeededParticipant> participantsBySeed
    ) {
        List<Integer> placement = seedPlacement(bracketSize);
        List<BracketMatch> matches = new ArrayList<>();
        for (int index = 0; index < placement.size(); index += 2) {
            SeededParticipant left = participantForSlot(placement.get(index), approvedTeamCount, participantsBySeed);
            SeededParticipant right = participantForSlot(placement.get(index + 1), approvedTeamCount, participantsBySeed);
            UUID teamAId = left == null ? null : left.participant().teamId();
            UUID teamBId = right == null ? null : right.participant().teamId();
            UUID winnerTeamId = byeWinner(left, right);
            boolean byeMatch = winnerTeamId != null;
            int bracketPosition = (index / 2) + 1;

            BracketMatch match = bracketRepository.createMatch(new CreateBracketMatchCommand(
                    tournament.id(),
                    groupId,
                    groupId == null || bracketSize == 2 ? null : "upper",
                    stageName,
                    groupId != null && bracketSize == 2 ? "1st & 2nd place" : roundName(bracketSize, 1),
                    1,
                    bracketPosition,
                    byeMatch ? "finished" : "scheduled",
                    tournament.settings().bestOf(),
                    teamAId,
                    teamBId,
                    winnerTeamId,
                    byeMatch ? OffsetDateTime.now(ZoneOffset.UTC) : null));

            bracketRepository.createSlot(seedOrByeSlot(match.id(), 1, left));
            bracketRepository.createSlot(seedOrByeSlot(match.id(), 2, right));
            matches.add(match);
        }

        return matches;
    }

    private SeededParticipant participantForSlot(
            int seed,
            int approvedTeamCount,
            Map<Integer, SeededParticipant> participantsBySeed
    ) {
        if (seed > approvedTeamCount) {
            return null;
        }

        return participantsBySeed.get(seed);
    }

    private UUID byeWinner(SeededParticipant left, SeededParticipant right) {
        if (left != null && right == null) {
            return left.participant().teamId();
        }

        if (left == null && right != null) {
            return right.participant().teamId();
        }

        return null;
    }

    private CreateMatchSlotCommand seedOrByeSlot(UUID matchId, int slotNumber, SeededParticipant participant) {
        MatchSlotName slot = MatchSlotName.fromSlotNumber(slotNumber);
        if (participant == null) {
            return new CreateMatchSlotCommand(
                    matchId,
                    slot,
                    MatchSlotSourceType.BYE,
                    null,
                    null,
                    null,
                    null,
                    "BYE");
        }

        int storedSeed = participant.participant().seedNumber() == null
                ? participant.effectiveSeed()
                : participant.participant().seedNumber();

        return new CreateMatchSlotCommand(
                matchId,
                slot,
                MatchSlotSourceType.SEED,
                participant.participant().teamId(),
                null,
                participant.participant().registrationId(),
                storedSeed,
                "Seed %d".formatted(storedSeed));
    }

    private CreateMatchSlotCommand winnerSlot(UUID matchId, int slotNumber, UUID sourceMatchId) {
        return new CreateMatchSlotCommand(
                matchId,
                MatchSlotName.fromSlotNumber(slotNumber),
                MatchSlotSourceType.WINNER,
                null,
                sourceMatchId,
                null,
                null,
                "Winner of match");
    }

    private List<SeededParticipant> seededParticipants(List<BracketParticipant> participants) {
        HashSet<Integer> seenSeeds = new HashSet<>();
        for (BracketParticipant participant : participants) {
            Integer seedNumber = participant.seedNumber();
            if (seedNumber != null && !seenSeeds.add(seedNumber)) {
                throw new ConflictException("Duplicate registration seeds make deterministic bracket generation impossible.");
            }
        }

        List<SeededParticipant> seeded = new ArrayList<>();
        for (int index = 0; index < participants.size(); index++) {
            seeded.add(new SeededParticipant(participants.get(index), index + 1));
        }

        return seeded;
    }

    private List<Integer> seedPlacement(int bracketSize) {
        if (bracketSize == 1) {
            return List.of(1);
        }

        List<Integer> previous = seedPlacement(bracketSize / 2);
        List<Integer> placement = new ArrayList<>(bracketSize);
        for (Integer seed : previous) {
            placement.add(seed);
            placement.add(bracketSize + 1 - seed);
        }

        return placement;
    }

    private int nextPowerOfTwo(int value) {
        int bracketSize = 1;
        while (bracketSize < value) {
            bracketSize *= 2;
        }

        return bracketSize;
    }

    private String roundName(int bracketSize, int roundNumber) {
        int teamsRemaining = bracketSize >> (roundNumber - 1);
        return switch (teamsRemaining) {
            case 2 -> "Final";
            case 4 -> "Semifinal";
            case 8 -> "Quarterfinal";
            default -> "Round of " + teamsRemaining;
        };
    }

    private int inferBracketSize(List<BracketMatch> matches) {
        if (matches.isEmpty()) {
            return 0;
        }

        long firstRoundMatches = matches.stream()
                .filter(match -> match.roundNumber() == 1)
                .count();

        return (int) firstRoundMatches * 2;
    }

    private void advanceGeneratedByeMatches(List<BracketMatch> matches, UUID actorProfileId) {
        matches.stream()
                .filter(match -> "finished".equals(match.status()))
                .filter(match -> match.winnerTeamId() != null)
                .forEach(match -> {
                    TournamentMatch sourceMatch = toTournamentMatch(match);
                    matchAdvancementService.advanceAfterResult(sourceMatch, sourceMatch, actorProfileId);
                });
    }

    private TournamentMatch toTournamentMatch(BracketMatch match) {
        return new TournamentMatch(
                match.id(),
                match.tournamentId(),
                match.groupId(),
                match.roundNumber(),
                match.bracketPosition(),
                match.stageName(),
                match.roundName(),
                MatchStatus.fromDatabaseValue(match.status()),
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
                null,
                null);
    }

    private Tournament findTournament(UUID tournamentId) {
        return tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament", "id", tournamentId));
    }

    private void ensureCanManage(AuthenticatedActor actor, UUID tournamentId) {
        UUID profileId = actor.requireProfileId();
        if (actor.isAdmin()) {
            return;
        }

        if (actor.role() == ProfileRole.ORGANIZER
                && tournamentRepository.canManage(tournamentId, profileId, false)) {
            return;
        }

        throw new AccessDeniedException("Only the tournament owner, tournament organizers, or admins can generate brackets.");
    }

    private static boolean isBracketPositionConflict(DataIntegrityViolationException exception) {
        String message = exception.getMostSpecificCause().getMessage();
        return message != null && message.contains("matches_bracket_position_idx");
    }

    private String normalizeStageName(String value) {
        if (value == null || value.isBlank()) {
            return DEFAULT_STAGE_NAME;
        }

        String normalized = value.trim();
        if (normalized.length() > MAX_STAGE_NAME_LENGTH) {
            throw new BadRequestException("Bracket stage name must be at most 80 characters.");
        }

        return normalized;
    }

    private record SeededParticipant(
            BracketParticipant participant,
            int effectiveSeed
    ) {
    }
}

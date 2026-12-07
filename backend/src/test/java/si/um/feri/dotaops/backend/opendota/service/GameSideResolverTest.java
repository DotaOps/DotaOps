package si.um.feri.dotaops.backend.opendota.service;

import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.domain.ResolvedSides;
import si.um.feri.dotaops.backend.opendota.domain.ResolvedSides.SideSource;
import si.um.feri.dotaops.backend.opendota.service.GameSideResolver.Evidence;
import si.um.feri.dotaops.backend.opendota.service.GameSideResolver.Resolution;
import si.um.feri.dotaops.backend.opendota.service.GameSideResolver.TeamEvidence;

import static org.assertj.core.api.Assertions.assertThat;

class GameSideResolverTest {

    private static final UUID A = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    private static final UUID B = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    private static final Set<Long> ROSTER_A = Set.of(1L, 2L, 3L, 4L, 5L);
    private static final Set<Long> ROSTER_B = Set.of(11L, 12L, 13L, 14L, 15L);

    private final GameSideResolver resolver = new GameSideResolver();

    @Test
    void teamIdsDecideBothOrders() {
        assertSides(resolve(team(A, 100L), team(B, 200L), null, 100L, 200L), A, SideSource.OPENDOTA_TEAM);
        assertSides(resolve(team(A, 100L), team(B, 200L), null, 200L, 100L), B, SideSource.OPENDOTA_TEAM);
    }

    @Test
    void oneKnownTeamIdIsEnoughWhenTheOtherSideIsUnknown() {
        // Team B has no OpenDota id, or the payload lacks the other id: A's id alone places both teams.
        assertSides(resolve(team(A, 100L), team(B, null), null, null, 100L), B, SideSource.OPENDOTA_TEAM);
        assertSides(resolve(team(A, 100L), team(B, 200L), null, 100L, null), A, SideSource.OPENDOTA_TEAM);
    }

    @Test
    void payloadTeamsThatAreNotTheMatchTeamsAreAConflict() {
        assertFailure(resolve(team(A, 100L), team(B, 200L), null, 300L, 400L), OpenDotaErrorCode.SIDE_CONFLICT);
        // A is on Radiant, but Dire is a third team instead of B.
        assertFailure(resolve(team(A, 100L), team(B, 200L), null, 100L, 999L), OpenDotaErrorCode.SIDE_CONFLICT);
        assertFailure(resolve(team(A, 100L), team(B, 200L), A, 300L, null), OpenDotaErrorCode.SIDE_CONFLICT);
        assertFailure(resolve(team(A, 100L), team(B, null), A, 300L, 400L), OpenDotaErrorCode.SIDE_CONFLICT);
    }

    @Test
    void explicitPickMustAgreeWithConclusiveTeamIds() {
        assertSides(resolve(team(A, 100L), team(B, 200L), A, 100L, 200L), A, SideSource.OPENDOTA_TEAM);
        assertFailure(resolve(team(A, 100L), team(B, 200L), B, 100L, 200L), OpenDotaErrorCode.SIDE_CONFLICT);
    }

    @Test
    void explicitPickIsUsedWhenIdsAreMissingAndWinsOverRosters() {
        Evidence evidence = new Evidence(
                new TeamEvidence(A, null, ROSTER_A),
                new TeamEvidence(B, null, ROSTER_B),
                B,
                null,
                null,
                ROSTER_A,
                ROSTER_B);

        assertSides(resolver.resolve(evidence), B, SideSource.ORGANIZER);
    }

    @Test
    void explicitPickOfATeamOutsideTheMatchIsRejected() {
        assertFailure(
                resolve(team(A, null), team(B, null), UUID.randomUUID(), null, null),
                OpenDotaErrorCode.SIDE_CONFLICT);
    }

    @Test
    void rostersDecideWhenThreeOrMorePlayersMatch() {
        Evidence evidence = new Evidence(
                new TeamEvidence(A, null, ROSTER_A),
                new TeamEvidence(B, null, ROSTER_B),
                null,
                null,
                null,
                Set.of(11L, 12L, 13L, 90L, 91L),
                Set.of(1L, 80L, 81L, 82L, 83L));

        assertSides(resolver.resolve(evidence), B, SideSource.ROSTER);
    }

    @Test
    void threeRosterMatchesDecideButTwoDoNot() {
        Evidence threeMatch = new Evidence(
                new TeamEvidence(A, null, ROSTER_A),
                new TeamEvidence(B, null, ROSTER_B),
                null, null, null,
                Set.of(1L, 2L, 3L, 70L, 71L),
                Set.of());
        Evidence twoMatch = new Evidence(
                new TeamEvidence(A, null, ROSTER_A),
                new TeamEvidence(B, null, ROSTER_B),
                null, null, null,
                Set.of(1L, 2L, 70L, 71L, 72L),
                Set.of(11L, 73L, 74L, 75L, 76L));

        assertSides(resolver.resolve(threeMatch), A, SideSource.ROSTER);
        assertFailure(resolver.resolve(twoMatch), OpenDotaErrorCode.SIDE_RESOLUTION_FAILED);
    }

    @Test
    void contradictoryRosterEvidenceIsInconclusive() {
        // Both rosters overlap Radiant by three players: a mixed lineup cannot be placed automatically.
        Evidence evidence = new Evidence(
                new TeamEvidence(A, null, ROSTER_A),
                new TeamEvidence(B, null, Set.of(1L, 2L, 3L, 14L, 15L)),
                null, null, null,
                Set.of(1L, 2L, 3L, 40L, 41L),
                Set.of());

        assertFailure(resolver.resolve(evidence), OpenDotaErrorCode.SIDE_RESOLUTION_FAILED);
    }

    @Test
    void noEvidenceAsksTheOrganizerToPick() {
        Resolution resolution = resolve(team(A, null), team(B, null), null, null, null);

        assertFailure(resolution, OpenDotaErrorCode.SIDE_RESOLUTION_FAILED);
        assertThat(resolution.message()).contains("Pick the sides");
    }

    private Resolution resolve(TeamEvidence a, TeamEvidence b, UUID pick, Long radiantId, Long direId) {
        return resolver.resolve(new Evidence(a, b, pick, radiantId, direId, Set.of(), Set.of()));
    }

    private static TeamEvidence team(UUID id, Long opendotaTeamId) {
        return new TeamEvidence(id, opendotaTeamId, Set.of());
    }

    private static void assertSides(Resolution resolution, UUID radiant, SideSource source) {
        assertThat(resolution.resolved()).isTrue();
        UUID dire = radiant.equals(A) ? B : A;
        assertThat(resolution.sides()).isEqualTo(new ResolvedSides(radiant, dire, source));
    }

    private static void assertFailure(Resolution resolution, OpenDotaErrorCode code) {
        assertThat(resolution.resolved()).isFalse();
        assertThat(resolution.errorCode()).isEqualTo(code);
    }
}

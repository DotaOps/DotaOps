package si.um.feri.dotaops.backend.opendota.service;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.domain.ResolvedSides;
import si.um.feri.dotaops.backend.opendota.domain.ResolvedSides.SideSource;

/**
 * Decides which of a match's two teams played Radiant in a linked game (#157, plan section 4.1):
 *
 * <ol>
 *   <li>OpenDota team ids in the payload against {@code teams.opendota_team_id};</li>
 *   <li>otherwise at least {@value #ROSTER_MATCH_THRESHOLD} of a side's account ids in one team's registration
 *       roster snapshot;</li>
 *   <li>otherwise the organizer's explicit pick; without one the import fails and asks for it.</li>
 * </ol>
 *
 * An explicit pick wins over roster evidence but never over conclusive team-id evidence: a pick that
 * contradicts the ids, or payload teams that are not the match's teams at all, is a {@code SIDE_CONFLICT}.
 */
@Component
public class GameSideResolver {

    static final int ROSTER_MATCH_THRESHOLD = 3;

    public Resolution resolve(Evidence evidence) {
        IdEvidence ids = idEvidence(evidence);
        if (ids.conflict()) {
            return Resolution.failed(
                    OpenDotaErrorCode.SIDE_CONFLICT,
                    "The OpenDota game was played by different teams than this match.");
        }

        UUID pick = evidence.explicitRadiantTeamId();
        if (pick != null && !evidence.teamA().id().equals(pick) && !evidence.teamB().id().equals(pick)) {
            return Resolution.failed(OpenDotaErrorCode.SIDE_CONFLICT, "The picked Radiant team is not in this match.");
        }

        if (ids.radiantTeamId() != null) {
            if (pick != null && !pick.equals(ids.radiantTeamId())) {
                return Resolution.failed(
                        OpenDotaErrorCode.SIDE_CONFLICT,
                        "The picked sides contradict the OpenDota team ids of this game.");
            }

            return resolved(evidence, ids.radiantTeamId(), SideSource.OPENDOTA_TEAM);
        }

        if (pick != null) {
            return resolved(evidence, pick, SideSource.ORGANIZER);
        }

        UUID rosterRadiant = rosterEvidence(evidence);
        if (rosterRadiant != null) {
            return resolved(evidence, rosterRadiant, SideSource.ROSTER);
        }

        return Resolution.failed(
                OpenDotaErrorCode.SIDE_RESOLUTION_FAILED,
                "Could not tell which team played Radiant. Pick the sides for this game.");
    }

    private IdEvidence idEvidence(Evidence evidence) {
        Long radiantId = evidence.payloadRadiantTeamId();
        Long direId = evidence.payloadDireTeamId();
        Long aId = evidence.teamA().opendotaTeamId();
        Long bId = evidence.teamB().opendotaTeamId();

        String aSide = side(aId, radiantId, direId);
        String bSide = side(bId, radiantId, direId);

        if (aSide != null && bSide != null) {
            if (aSide.equals(bSide)) {
                return IdEvidence.CONFLICT;
            }

            return new IdEvidence(aSide.equals("R") ? evidence.teamA().id() : evidence.teamB().id(), false);
        }

        if (aSide != null || bSide != null) {
            // One team is identified. The other side must then be unknown or belong to the other team.
            boolean aKnown = aSide != null;
            String knownSide = aKnown ? aSide : bSide;
            Long otherTeamId = aKnown ? bId : aId;
            Long otherPayloadId = knownSide.equals("R") ? direId : radiantId;
            if (otherTeamId != null && otherPayloadId != null && !otherTeamId.equals(otherPayloadId)) {
                return IdEvidence.CONFLICT;
            }

            UUID known = aKnown ? evidence.teamA().id() : evidence.teamB().id();
            UUID other = aKnown ? evidence.teamB().id() : evidence.teamA().id();
            return new IdEvidence(knownSide.equals("R") ? known : other, false);
        }

        // A known id unmatched against a complete pair on the other side is enough to rule out the game.
        boolean localPairComplete = aId != null && bId != null;
        boolean providerPairComplete = radiantId != null && direId != null;
        boolean incompatible = (localPairComplete && (radiantId != null || direId != null))
                || (providerPairComplete && (aId != null || bId != null));
        return incompatible ? IdEvidence.CONFLICT : IdEvidence.NONE;
    }

    private UUID rosterEvidence(Evidence evidence) {
        boolean aRadiant = overlap(evidence.radiantAccountIds(), evidence.teamA().rosterAccountIds()) >= ROSTER_MATCH_THRESHOLD
                || overlap(evidence.direAccountIds(), evidence.teamB().rosterAccountIds()) >= ROSTER_MATCH_THRESHOLD;
        boolean bRadiant = overlap(evidence.radiantAccountIds(), evidence.teamB().rosterAccountIds()) >= ROSTER_MATCH_THRESHOLD
                || overlap(evidence.direAccountIds(), evidence.teamA().rosterAccountIds()) >= ROSTER_MATCH_THRESHOLD;

        if (aRadiant == bRadiant) {
            return null;
        }

        return aRadiant ? evidence.teamA().id() : evidence.teamB().id();
    }

    private static String side(Long teamOpenDotaId, Long radiantId, Long direId) {
        if (teamOpenDotaId == null) {
            return null;
        }

        if (teamOpenDotaId.equals(radiantId)) {
            return "R";
        }

        return teamOpenDotaId.equals(direId) ? "D" : null;
    }

    private static long overlap(Set<Long> accounts, Set<Long> roster) {
        return accounts.stream().filter(roster::contains).count();
    }

    private static Resolution resolved(Evidence evidence, UUID radiantTeamId, SideSource source) {
        UUID direTeamId = evidence.teamA().id().equals(radiantTeamId) ? evidence.teamB().id() : evidence.teamA().id();
        return Resolution.of(new ResolvedSides(radiantTeamId, direTeamId, source));
    }

    private record IdEvidence(UUID radiantTeamId, boolean conflict) {
        static final IdEvidence NONE = new IdEvidence(null, false);
        static final IdEvidence CONFLICT = new IdEvidence(null, true);
    }

    /** A team of the linked match: its id, its OpenDota team id, and the account ids of its roster snapshot. */
    public record TeamEvidence(UUID id, Long opendotaTeamId, Set<Long> rosterAccountIds) {

        public TeamEvidence {
            Objects.requireNonNull(id, "id");
            rosterAccountIds = rosterAccountIds == null ? Set.of() : Set.copyOf(rosterAccountIds);
        }
    }

    public record Evidence(
            TeamEvidence teamA,
            TeamEvidence teamB,
            UUID explicitRadiantTeamId,
            Long payloadRadiantTeamId,
            Long payloadDireTeamId,
            Set<Long> radiantAccountIds,
            Set<Long> direAccountIds
    ) {

        public Evidence {
            Objects.requireNonNull(teamA, "teamA");
            Objects.requireNonNull(teamB, "teamB");
            radiantAccountIds = radiantAccountIds == null ? Set.of() : Set.copyOf(radiantAccountIds);
            direAccountIds = direAccountIds == null ? Set.of() : Set.copyOf(direAccountIds);
        }
    }

    public record Resolution(ResolvedSides sides, OpenDotaErrorCode errorCode, String message) {

        static Resolution of(ResolvedSides sides) {
            return new Resolution(sides, null, null);
        }

        static Resolution failed(OpenDotaErrorCode errorCode, String message) {
            return new Resolution(null, errorCode, message);
        }

        public boolean resolved() {
            return sides != null;
        }
    }
}

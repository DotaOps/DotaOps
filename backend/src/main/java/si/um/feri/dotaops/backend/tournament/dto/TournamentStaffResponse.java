package si.um.feri.dotaops.backend.tournament.dto;

import java.util.UUID;

public record TournamentStaffResponse(UUID profileId, String nickname, String role, boolean removable) {
}

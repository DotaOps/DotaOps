package si.um.feri.dotaops.backend.tournament.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import si.um.feri.dotaops.backend.tournament.domain.TournamentStaffRole;

public record AddTournamentStaffRequest(
        @NotBlank @Size(max = 60) String nickname,
        @NotNull TournamentStaffRole role
) {
}

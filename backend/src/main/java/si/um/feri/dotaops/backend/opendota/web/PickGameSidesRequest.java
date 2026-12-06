package si.um.feri.dotaops.backend.opendota.web;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

public record PickGameSidesRequest(
        @NotNull
        UUID radiantTeamId
) {
}

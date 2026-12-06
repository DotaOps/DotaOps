package si.um.feri.dotaops.backend.opendota.web;

import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * @param gameNumber    optional; the next free game of the series when omitted
 * @param radiantTeamId optional; which of the match's teams played Radiant, when the organizer already knows
 */
public record LinkMatchGameRequest(
        @NotBlank
        @Size(max = 18)
        @Pattern(regexp = "^\\s*[0-9]+\\s*$")
        String dotaMatchId,
        @Min(1)
        @Max(7)
        Integer gameNumber,
        UUID radiantTeamId
) {
}

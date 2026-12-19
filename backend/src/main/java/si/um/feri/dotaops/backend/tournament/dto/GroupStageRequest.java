package si.um.feri.dotaops.backend.tournament.dto;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record GroupStageRequest(
        @NotBlank @Size(max = 200) String expectedRevision,
        @NotNull @Size(min = 1, max = 64) List<@NotNull @Valid Group> groups,
        boolean generateMatches,
        boolean replaceFixtures
) {
    public record Group(
            @NotBlank @Size(max = 80) String name,
            @NotNull @Size(max = 128) List<@NotNull UUID> teamIds
    ) {}
}

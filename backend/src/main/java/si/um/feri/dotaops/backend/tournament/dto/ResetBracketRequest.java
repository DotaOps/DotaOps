package si.um.feri.dotaops.backend.tournament.dto;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ResetBracketRequest(
        @NotNull @Size(min = 1, max = 127) List<@NotNull UUID> expectedMatchIds
) {
}

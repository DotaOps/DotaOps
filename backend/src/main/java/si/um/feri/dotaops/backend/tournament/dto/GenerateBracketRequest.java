package si.um.feri.dotaops.backend.tournament.dto;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record GenerateBracketRequest(
        @Size(max = 80) String stageName,
        Boolean forceRegenerate,
        @Size(min = 2, max = 128) List<@NotNull UUID> teamOrder
) {
    public GenerateBracketRequest(String stageName, Boolean forceRegenerate) {
        this(stageName, forceRegenerate, null);
    }
}

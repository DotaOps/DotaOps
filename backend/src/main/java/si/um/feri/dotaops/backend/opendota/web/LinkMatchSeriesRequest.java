package si.um.feri.dotaops.backend.opendota.web;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/** Dota match ids of a series in playing order; they become the next games of the match. */
public record LinkMatchSeriesRequest(
        @NotEmpty
        @Size(max = 7)
        List<String> dotaMatchIds
) {
}

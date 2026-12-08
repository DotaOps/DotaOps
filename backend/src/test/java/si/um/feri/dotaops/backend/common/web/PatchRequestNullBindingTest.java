package si.um.feri.dotaops.backend.common.web;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import si.um.feri.dotaops.backend.profile.web.UpdateProfileRequest;
import si.um.feri.dotaops.backend.team.web.UpdateTeamManualPlayerRequest;
import si.um.feri.dotaops.backend.team.web.UpdateTeamRequest;
import si.um.feri.dotaops.backend.tournament.dto.UpdateTournamentRequest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * PATCH bodies tell "clear this field" ({@code "field": null}) from "leave it" (field absent). Jackson 3 builds these
 * requests through their setters only if it does not pick the convenience constructor, which cannot see the
 * difference (found in 39. Team management UI: clearing a manual player's nickname did nothing).
 */
class PatchRequestNullBindingTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void manualPlayerNullClearsAndAbsentLeaves() {
        var request = mapper.readValue("{\"nickname\":null,\"note\":\"x\"}", UpdateTeamManualPlayerRequest.class);

        assertThat(request.hasNickname()).isTrue();
        assertThat(request.nickname()).isNull();
        assertThat(request.hasNote()).isTrue();
        assertThat(request.hasDisplayName()).isFalse();
    }

    @Test
    void teamNullClearsAndAbsentLeaves() {
        var request = mapper.readValue("{\"tag\":null,\"description\":null}", UpdateTeamRequest.class);

        assertThat(request.hasTag()).isTrue();
        assertThat(request.hasDescription()).isTrue();
        assertThat(request.hasName()).isFalse();
    }

    @Test
    void profileNullClearsAndAbsentLeaves() {
        var request = mapper.readValue("{\"bio\":null}", UpdateProfileRequest.class);

        assertThat(request.hasBio()).isTrue();
        assertThat(request.hasNickname()).isFalse();
    }

    @Test
    void tournamentNullClearsAndAbsentLeaves() {
        var request = mapper.readValue("{\"description\":null,\"endsAt\":null}", UpdateTournamentRequest.class);

        assertThat(request.hasDescription()).isTrue();
        assertThat(request.hasEndsAt()).isTrue();
        assertThat(request.hasTitle()).isFalse();
    }
}

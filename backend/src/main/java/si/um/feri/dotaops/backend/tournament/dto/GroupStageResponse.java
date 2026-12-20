package si.um.feri.dotaops.backend.tournament.dto;

import java.util.List;

public record GroupStageResponse(
        String revision,
        List<TournamentGroupResponse> groups,
        List<TournamentGroupTeamResponse> teams,
        List<GroupStandingResponse> standings,
        List<BracketResponse> brackets,
        int matches,
        int finished,
        boolean locked,
        boolean playoffs
) {}

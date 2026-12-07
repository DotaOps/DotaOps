package si.um.feri.dotaops.backend.tournament.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.common.api.ApiResponse;
import si.um.feri.dotaops.backend.tournament.dto.AddTournamentStaffRequest;
import si.um.feri.dotaops.backend.tournament.dto.TournamentStaffResponse;
import si.um.feri.dotaops.backend.tournament.service.TournamentStaffService;

@RestController
@RequestMapping("/api/organizer/tournaments/{tournamentId}/staff")
public class TournamentStaffController {

    private final TournamentStaffService staffService;

    public TournamentStaffController(TournamentStaffService staffService) {
        this.staffService = staffService;
    }

    @GetMapping
    ApiResponse<List<TournamentStaffResponse>> list(@PathVariable UUID tournamentId) {
        return ApiResponse.of(staffService.list(tournamentId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ApiResponse<TournamentStaffResponse> add(
            @PathVariable UUID tournamentId,
            @Valid @RequestBody AddTournamentStaffRequest request
    ) {
        return ApiResponse.of(staffService.add(tournamentId, request));
    }

    @DeleteMapping("/{profileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(@PathVariable UUID tournamentId, @PathVariable UUID profileId) {
        staffService.remove(tournamentId, profileId);
    }
}

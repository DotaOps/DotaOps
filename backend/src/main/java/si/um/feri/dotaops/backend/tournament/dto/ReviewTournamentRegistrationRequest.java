package si.um.feri.dotaops.backend.tournament.dto;

import jakarta.validation.constraints.Min;

import si.um.feri.dotaops.backend.tournament.domain.TournamentRegistrationStatus;

/**
 * Body of the approve, reject and waitlist endpoints; every field is optional.
 *
 * @param seedNumber     seed to give the team; approve only
 * @param expectedAttempt the submission the reviewer saw, to distinguish a reapplication
 * @param expectedStatus the status the reviewer saw. When it is given and the registration has since moved to
 *                       another status, the review answers 409 and changes nothing (#150).
 */
public record ReviewTournamentRegistrationRequest(
        @Min(1)
        Integer seedNumber,
        TournamentRegistrationStatus expectedStatus,
        @Min(1) Integer expectedAttempt
) {
}

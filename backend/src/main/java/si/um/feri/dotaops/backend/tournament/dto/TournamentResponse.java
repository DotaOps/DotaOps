package si.um.feri.dotaops.backend.tournament.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

import si.um.feri.dotaops.backend.tournament.domain.Tournament;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStaffRole;

public record TournamentResponse(
        UUID id,
        String slug,
        String title,
        String status,
        String format,
        UUID organizerProfileId,
        String organizerNickname,
        String description,
        String rules,
        String prizePool,
        int maxTeams,
        int teamSize,
        int teamsCount,
        long registrationsCount,
        OffsetDateTime startsAt,
        OffsetDateTime endsAt,
        OffsetDateTime registrationOpensAt,
        OffsetDateTime registrationClosesAt,
        OffsetDateTime checkInOpensAt,
        OffsetDateTime checkInClosesAt,
        String timezone,
        boolean publicVisible,
        OffsetDateTime publishedAt,
        TournamentSettingsDto settings,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String imageUrl,
        TournamentStaffRole viewerRole
) {

    public TournamentResponse(
            UUID id,
            String slug,
            String title,
            String status,
            String format,
            UUID organizerProfileId,
            String organizerNickname,
            String description,
            String rules,
            String prizePool,
            int maxTeams,
            int teamsCount,
            long registrationsCount,
            OffsetDateTime startsAt,
            OffsetDateTime endsAt,
            OffsetDateTime registrationOpensAt,
            OffsetDateTime registrationClosesAt,
            OffsetDateTime checkInOpensAt,
            OffsetDateTime checkInClosesAt,
            String timezone,
            boolean publicVisible,
            OffsetDateTime publishedAt,
            TournamentSettingsDto settings,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
        this(
                id,
                slug,
                title,
                status,
                format,
                organizerProfileId,
                organizerNickname,
                description,
                rules,
                prizePool,
                maxTeams,
                settings == null || settings.teamSize() == null ? 5 : settings.teamSize(),
                teamsCount,
                registrationsCount,
                startsAt,
                endsAt,
                registrationOpensAt,
                registrationClosesAt,
                checkInOpensAt,
                checkInClosesAt,
                timezone,
                publicVisible,
                publishedAt,
                settings,
                createdAt,
                updatedAt,
                null,
                TournamentStaffRole.ORGANIZER);
    }

    public static TournamentResponse from(Tournament tournament) {
        return from(tournament, TournamentStaffRole.ORGANIZER);
    }

    public static TournamentResponse from(Tournament tournament, TournamentStaffRole viewerRole) {
        return new TournamentResponse(
                tournament.id(),
                tournament.slug(),
                tournament.title(),
                tournament.status().databaseValue(),
                tournament.format().databaseValue(),
                tournament.organizerProfileId(),
                tournament.organizerNickname(),
                tournament.description(),
                tournament.rules(),
                tournament.prizePool(),
                tournament.maxTeams(),
                tournament.settings().teamSize(),
                tournament.maxTeams(),
                tournament.registrationsCount(),
                tournament.startsAt(),
                tournament.endsAt(),
                tournament.registrationOpensAt(),
                tournament.registrationClosesAt(),
                tournament.checkInOpensAt(),
                tournament.checkInClosesAt(),
                tournament.timezone(),
                tournament.publicVisible(),
                tournament.publishedAt(),
                TournamentSettingsDto.from(tournament.settings()),
                tournament.createdAt(),
                tournament.updatedAt(),
                tournament.imageUrl(),
                viewerRole);
    }
}

package si.um.feri.dotaops.backend.opendota.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.common.security.RequestRateLimiter;
import si.um.feri.dotaops.backend.opendota.domain.MatchImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportStatus;
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;
import si.um.feri.dotaops.backend.opendota.web.CreateMatchImportRequest;
import si.um.feri.dotaops.backend.opendota.web.MatchImportEventResponse;
import si.um.feri.dotaops.backend.opendota.web.MatchImportResponse;

@Service
public class MatchImportService {

    private final MatchImportRepository matchImportRepository;
    private final CurrentUserProvider currentUserProvider;
    private final RequestRateLimiter requestRateLimiter;

    public MatchImportService(
            MatchImportRepository matchImportRepository,
            CurrentUserProvider currentUserProvider,
            RequestRateLimiter requestRateLimiter
    ) {
        this.matchImportRepository = matchImportRepository;
        this.currentUserProvider = currentUserProvider;
        this.requestRateLimiter = requestRateLimiter;
    }

    /**
     * Queues a standalone import (admin only). The background worker fetches and stores it, so the response
     * normally says {@code queued}; clients follow the import by id. A finished or in-flight import is returned
     * unchanged, and a failed one is queued again.
     */
    public MatchImportResponse importMatch(CreateMatchImportRequest request, String clientIp) {
        AuthenticatedActor actor = requireAdmin();
        String dotaMatchId = Long.toString(parseDotaMatchId(normalizeDotaMatchId(request.dotaMatchId())));
        UUID requestedBy = actor.requireProfileId();

        Optional<MatchImport> existing = matchImportRepository.findByDotaMatchId(dotaMatchId);
        if (existing.isPresent() && existing.orElseThrow().status() != MatchImportStatus.ERROR) {
            return responseFrom(existing.orElseThrow());
        }

        requestRateLimiter.checkMatchImport(requestedBy, clientIp);

        if (existing.isPresent()) {
            return responseFrom(requeue(existing.orElseThrow(), requestedBy, "Match import requested again; queued."));
        }

        return responseFrom(createQueuedImport(dotaMatchId, requestedBy));
    }

    /**
     * Queues a failed or finished import again. Allowed for admins, and for a global ORGANIZER who manages the
     * tournament the import is linked to (security model, import retry). Anyone else gets 404, so an import id
     * never confirms that the import exists.
     */
    public MatchImportResponse retryImport(UUID importId, String clientIp) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        UUID profileId = actor.requireProfileId();
        MatchImport matchImport = matchImportRepository.findById(importId)
                .filter(found -> canRead(actor, found))
                .orElseThrow(() -> new ResourceNotFoundException("Match import", "id", importId));
        if (!canRetry(actor, matchImport)) {
            throw new AccessDeniedException("Only admins or the managers of the linked tournament can retry this import.");
        }

        if (matchImport.status() == MatchImportStatus.QUEUED || matchImport.status() == MatchImportStatus.PROCESSING) {
            return responseFrom(matchImport);
        }

        requestRateLimiter.checkMatchImport(profileId, clientIp);
        return responseFrom(requeue(matchImport, profileId, "Retry requested; queued."));
    }

    private boolean canRetry(AuthenticatedActor actor, MatchImport matchImport) {
        if (actor.isAdmin()) {
            return true;
        }

        return actor.role() == ProfileRole.ORGANIZER
                && matchImportRepository.isManagedBy(matchImport.id(), actor.requireProfileId());
    }

    private MatchImport requeue(MatchImport matchImport, UUID requestedBy, String message) {
        return matchImportRepository.requeue(matchImport.id(), requestedBy, message)
                .orElseGet(() -> matchImportRepository.findById(matchImport.id())
                        .orElseThrow(() -> new ResourceNotFoundException("Match import", "id", matchImport.id())));
    }

    @Transactional(readOnly = true)
    public MatchImportResponse getImport(UUID importId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        return responseFrom(matchImportRepository.findById(importId)
                .filter(matchImport -> canRead(actor, matchImport))
                .orElseThrow(() -> new ResourceNotFoundException("Match import", "id", importId)));
    }

    @Transactional(readOnly = true)
    public MatchImportResponse getImportByDotaMatchId(String dotaMatchId) {
        String normalized = normalizeDotaMatchId(dotaMatchId);
        String canonical = Long.toString(parseDotaMatchId(normalized));
        AuthenticatedActor actor = currentUserProvider.requireActor();

        return responseFrom(matchImportRepository.findByDotaMatchId(normalized)
                .or(() -> canonical.equals(normalized)
                        ? Optional.empty()
                        : matchImportRepository.findByDotaMatchId(canonical))
                .filter(matchImport -> canRead(actor, matchImport))
                .orElseThrow(() -> new ResourceNotFoundException("Match import", "dotaMatchId", normalized)));
    }

    @Transactional(readOnly = true)
    public List<MatchImportEventResponse> getImportEvents(UUID importId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        if (matchImportRepository.findById(importId).filter(matchImport -> canRead(actor, matchImport)).isEmpty()) {
            throw new ResourceNotFoundException("Match import", "id", importId);
        }

        return eventResponses(importId);
    }

    /**
     * An import the actor may not read is reported as not found, so an arbitrary ID or Dota match ID
     * never confirms that an import exists (security model, MatchImport object scope).
     */
    private boolean canRead(AuthenticatedActor actor, MatchImport matchImport) {
        if (actor.isAdmin()) {
            return true;
        }

        return matchImportRepository.canRead(
                matchImport.id(),
                actor.requireProfileId(),
                actor.role() == ProfileRole.ORGANIZER);
    }

    private MatchImport createQueuedImport(String dotaMatchId, UUID requestedBy) {
        try {
            return matchImportRepository.createQueued(dotaMatchId, requestedBy);
        } catch (DataIntegrityViolationException exception) {
            return matchImportRepository.findByDotaMatchId(dotaMatchId)
                    .orElseThrow(() -> new BadRequestException("Match import already exists but could not be loaded."));
        }
    }

    private MatchImportResponse responseFrom(MatchImport matchImport) {
        return MatchImportResponse.from(matchImport, eventResponses(matchImport.id()));
    }

    private List<MatchImportEventResponse> eventResponses(UUID importId) {
        return matchImportRepository.findEvents(importId)
                .stream()
                .map(MatchImportEventResponse::from)
                .toList();
    }

    private AuthenticatedActor requireAdmin() {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        if (!actor.isAdmin()) {
            throw new AccessDeniedException("Only admins can import matches.");
        }

        actor.requireProfileId();
        return actor;
    }

    private String normalizeDotaMatchId(String value) {
        if (!StringUtils.hasText(value)) {
            throw new BadRequestException("Dota match id is required.");
        }

        String normalized = value.trim();
        if (!normalized.matches("^[0-9]{1,20}$")) {
            throw new BadRequestException("Dota match id must contain digits only.");
        }

        return normalized;
    }

    private long parseDotaMatchId(String value) {
        try {
            long matchId = Long.parseLong(value);
            if (matchId <= 0) {
                throw new BadRequestException("Dota match id must be positive.");
            }

            return matchId;
        } catch (NumberFormatException exception) {
            throw new BadRequestException("Dota match id is too large.");
        }
    }
}

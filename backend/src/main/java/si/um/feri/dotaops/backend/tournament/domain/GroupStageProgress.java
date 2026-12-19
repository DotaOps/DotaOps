package si.um.feri.dotaops.backend.tournament.domain;

public record GroupStageProgress(String revision, int matches, int finished, boolean locked) {}

package si.um.feri.dotaops.backend.replay;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** What one replay run wrote and found; printed by the replay command and asserted by tests. */
public final class ReplayReport {

    private final String dataset;
    private int events;
    private int profilesWritten;
    private int profilesReused;
    private int teamsWritten;
    private int teamsReused;
    private int memberships;
    private int staleMembershipsRemoved;
    private int registrations;
    private int groups;
    private int series;
    private int staleSeriesRemoved;
    private int gamesLinked;
    private int importPasses;
    private int gamesReady;
    private int winnerMismatches;
    private int heroesSynced;
    private int itemsSynced;
    private int abilitiesSynced;
    private int patchesSynced;
    private int gamesWithoutHeroes;
    private final Map<String, Integer> gamesNotReady = new TreeMap<>();
    private final List<String> problems = new ArrayList<>();

    public ReplayReport(String dataset) {
        this.dataset = dataset;
    }

    void event() {
        events++;
    }

    void profileWritten() {
        profilesWritten++;
    }

    void profileReused() {
        profilesReused++;
    }

    void teamWritten() {
        teamsWritten++;
    }

    void teamReused() {
        teamsReused++;
    }

    void membership() {
        memberships++;
    }

    void staleMembershipsRemoved(int count) {
        staleMembershipsRemoved += count;
    }

    void registration() {
        registrations++;
    }

    void group() {
        groups++;
    }

    void addSeries() {
        series++;
    }

    void staleSeriesRemoved(int count) {
        staleSeriesRemoved += count;
    }

    void gameLinked() {
        gamesLinked++;
    }

    void importPasses(int passes) {
        importPasses = passes;
    }

    void gameReady() {
        gamesReady++;
    }

    void gameNotReady(String state) {
        gamesNotReady.merge(state, 1, Integer::sum);
    }

    void heroesSynced(int count) {
        heroesSynced = count;
    }

    void catalogsSynced(int items, int abilities, int patches) {
        itemsSynced = items;
        abilitiesSynced = abilities;
        patchesSynced = patches;
    }

    void gameWithoutHeroes() {
        gamesWithoutHeroes++;
    }

    void winnerMismatch() {
        winnerMismatches++;
    }

    void problem(String problem) {
        problems.add(problem);
    }

    public int gamesLinked() {
        return gamesLinked;
    }

    public int gamesReady() {
        return gamesReady;
    }

    public int gamesWithoutHeroes() {
        return gamesWithoutHeroes;
    }

    public int itemsSynced() {
        return itemsSynced;
    }

    public int abilitiesSynced() {
        return abilitiesSynced;
    }

    public int patchesSynced() {
        return patchesSynced;
    }

    public int winnerMismatches() {
        return winnerMismatches;
    }

    public int series() {
        return series;
    }

    public int groups() {
        return groups;
    }

    public int teamsWritten() {
        return teamsWritten;
    }

    public int profilesWritten() {
        return profilesWritten;
    }

    public int staleSeriesRemoved() {
        return staleSeriesRemoved;
    }

    public Map<String, Integer> gamesNotReady() {
        return Map.copyOf(gamesNotReady);
    }

    public List<String> problems() {
        return List.copyOf(problems);
    }

    /** True when every linked game imported with the manifest's winner and a hero for every player. */
    public boolean clean() {
        return gamesNotReady.isEmpty() && winnerMismatches == 0 && gamesWithoutHeroes == 0 && gamesReady == gamesLinked;
    }

    public List<String> lines() {
        List<String> lines = new ArrayList<>();
        lines.add("Replay of %s: %d event(s)".formatted(dataset, events));
        lines.add("  heroes: %d synced from the cache".formatted(heroesSynced));
        lines.add("  catalogs: %d items, %d abilities, %d patches synced from the cache"
                .formatted(itemsSynced, abilitiesSynced, patchesSynced));
        lines.add("  profiles: %d written, %d existing reused".formatted(profilesWritten, profilesReused));
        lines.add("  teams: %d written, %d existing reused; %d membership(s), %d stale removed"
                .formatted(teamsWritten, teamsReused, memberships, staleMembershipsRemoved));
        lines.add("  registrations: %d; groups: %d; series: %d (%d stale removed)"
                .formatted(registrations, groups, series, staleSeriesRemoved));
        lines.add("  games: %d linked, %d imported (ready) in %d worker pass(es), %d winner mismatch(es)"
                .formatted(gamesLinked, gamesReady, importPasses, winnerMismatches));
        if (gamesWithoutHeroes > 0) {
            lines.add("  games with players missing a hero: %d (hero catalog incomplete?)".formatted(gamesWithoutHeroes));
        }
        gamesNotReady.forEach((state, count) -> lines.add("  not ready: %d game(s) %s".formatted(count, state)));
        problems.forEach(problem -> lines.add("  problem: " + problem));
        return lines;
    }
}

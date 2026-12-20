import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  HERO_STATS_COLUMNS,
  PLAYER_STATS_COLUMNS,
  STATS_VIEWS,
  TEAM_STATS_COLUMNS,
  formatStatsDuration,
  formatStatsValue,
  heroRowHref,
  playerRowHrefs,
  statsColorScale,
  statsCsvFileName,
  statsDelimited,
  statsLinkScope,
  statsTint,
  statsViewColumns,
  statsViewOf,
  teamRowHref,
  type StatsColumn
} from "./public-stats-table.ts";
import {
  STATS_SORT_KEYS,
  STATS_VIEW_IDS,
  parseStatsUrl,
  type StatsTableTab
} from "./public-stats-url-state.ts";

interface Row {
  avgDeaths: number | null;
  games: number | null;
  losses: number | null;
  name: string | null;
  position: number | null;
  winRate: number | null;
}

const COLUMNS: StatsColumn<Row>[] = [
  { better: null, key: "name", kind: "text", label: "Name", sortable: true, title: "Name" },
  { better: "higher", key: "games", kind: "count", label: "Games", sortable: true, title: "Games" },
  { better: "lower", key: "losses", kind: "count", label: "L", sortable: true, title: "Losses" },
  { better: "higher", key: "winRate", kind: "rate", label: "Win %", sortable: true, title: "Win rate" },
  { better: "lower", key: "avgDeaths", kind: "decimal", label: "D", sortable: true, title: "Average deaths" },
  { better: null, key: "position", kind: "position", label: "Pos", sortable: true, title: "Position" }
];

function row(name: string, games: number | null, losses: number | null, winRate: number | null, avgDeaths: number | null): Row {
  return { avgDeaths, games, losses, name, position: 1, winRate };
}

describe("column definitions", () => {
  it("every sortable column is a sort key of the API, and every sort key has a column", () => {
    const tables = [
      ["heroes", HERO_STATS_COLUMNS],
      ["players", PLAYER_STATS_COLUMNS],
      ["teams", TEAM_STATS_COLUMNS]
    ] as const;

    for (const [tab, columns] of tables) {
      const sortable = columns.filter((col) => col.sortable).map((col) => col.key as string);
      assert.deepEqual([...sortable].toSorted((left, right) => left.localeCompare(right)), [...STATS_SORT_KEYS[tab]].toSorted((left, right) => left.localeCompare(right)), tab);
    }
  });

  it("lower is better only for deaths and losses", () => {
    const lower = [...HERO_STATS_COLUMNS, ...PLAYER_STATS_COLUMNS, ...TEAM_STATS_COLUMNS]
      .filter((col) => col.better === "lower")
      .map((col) => col.key as string);

    assert.deepEqual([...new Set(lower)].toSorted((left, right) => left.localeCompare(right)), ["avgDeaths", "losses", "seriesLosses"]);
  });

  it("names, tags, positions and durations are never colored", () => {
    // A longer or shorter game is neither better nor worse.
    for (const col of [...HERO_STATS_COLUMNS, ...PLAYER_STATS_COLUMNS, ...TEAM_STATS_COLUMNS]) {
      if (col.kind === "text" || col.kind === "position" || col.kind === "duration") {
        assert.equal(col.better, null, col.key);
      } else {
        assert.notEqual(col.better, null, col.key);
      }
    }
  });
});

describe("formatStatsValue", () => {
  it("shows null as an em dash, never 0", () => {
    for (const kind of ["text", "count", "rate", "decimal", "duration", "position"] as const) {
      assert.equal(formatStatsValue(null, kind), "—");
    }
    assert.equal(formatStatsValue(0, "count"), "0");
  });

  it("formats each kind", () => {
    assert.equal(formatStatsValue(12345, "count"), "12,345");
    assert.equal(formatStatsValue(52.5, "rate"), "52.50%");
    assert.equal(formatStatsValue(0, "rate"), "0.00%");
    assert.equal(formatStatsValue(18234.567, "decimal"), "18,234.57");
    assert.equal(formatStatsValue(3.1, "decimal"), "3.10");
    assert.equal(formatStatsValue(2345.67, "duration"), "39:06");
    assert.equal(formatStatsValue(2, "position"), "2");
    assert.equal(formatStatsValue("Pudge", "text"), "Pudge");
  });

  it("formats durations as m:ss", () => {
    assert.equal(formatStatsDuration(0), "0:00");
    assert.equal(formatStatsDuration(59.6), "1:00");
    assert.equal(formatStatsDuration(605), "10:05");
    assert.equal(formatStatsDuration(3725), "62:05");
  });
});

describe("statsColorScale", () => {
  it("scales each column between its worst and best value", () => {
    const rows = [row("A", 10, 2, 80, 2), row("B", 20, 10, 50, 4), row("C", 30, 18, 40, 6)];
    const [a, b, c] = statsColorScale(rows, COLUMNS);

    assert.equal(a.games, 0);
    assert.equal(b.games, 0.5);
    assert.equal(c.games, 1);
    // Fewer losses and fewer deaths are better.
    assert.equal(a.losses, 1);
    assert.equal(c.losses, 0);
    assert.equal(a.avgDeaths, 1);
    assert.equal(c.avgDeaths, 0);
    assert.equal(a.winRate, 1);
    assert.equal(c.winRate, 0);
    // Never colored.
    assert.equal(a.name, null);
    assert.equal(a.position, null);
  });

  it("leaves rows under five games out of the scale and uncolored", () => {
    const rows = [row("A", 10, 5, 50, 3), row("B", 20, 5, 60, 5), row("Tiny", 4, 0, 100, 0), row("None", null, 0, 100, 0)];
    const [a, b, tiny, none] = statsColorScale(rows, COLUMNS);

    // The 100 % win rate of the small rows doesn't stretch the scale.
    assert.equal(a.winRate, 0);
    assert.equal(b.winRate, 1);
    assert.ok(Object.values(tiny).every((shade) => shade === null));
    assert.ok(Object.values(none).every((shade) => shade === null));
  });

  it("gives no color to missing values or a column whose values are all equal", () => {
    const rows = [row("A", 10, 5, null, 3), row("B", 20, 5, 60, 5)];
    const [a, b] = statsColorScale(rows, COLUMNS);

    assert.equal(a.winRate, null);
    assert.equal(b.winRate, null);
    assert.equal(a.losses, null);
    assert.equal(b.losses, null);
  });
});

describe("statsTint", () => {
  it("is red for the worst, clear in the middle and green for the best", () => {
    assert.equal(statsTint(null), null);
    assert.equal(statsTint(0.5), null);
    assert.equal(statsTint(1), "rgba(132, 189, 144, 0.4)");
    assert.equal(statsTint(0), "rgba(226, 72, 45, 0.4)");
    assert.equal(statsTint(0.75), "rgba(132, 189, 144, 0.2)");
    assert.equal(statsTint(2), "rgba(132, 189, 144, 0.4)");
  });
});

describe("statsDelimited", () => {
  const rows = [row('Team "Q", Ltd', 12, 3, 75, 2.5), row("=HYPERLINK(1)", 3, null, null, null)];

  it("builds CSV with a header row, quoting and raw numbers", () => {
    const csv = statsDelimited(rows, COLUMNS, "csv");

    assert.equal(
      csv,
      [
        "Name,Games,Losses,Win rate (%),Average deaths,Position",
        '"Team ""Q"", Ltd",12,3,75,2.5,1',
        "'=HYPERLINK(1),3,,,,1"
      ].join("\r\n")
    );
  });

  it("builds TSV without tabs or line breaks inside cells", () => {
    const tsv = statsDelimited([row("A\tB\nC", 1, 0, 0, 0)], COLUMNS, "tsv");

    assert.equal(tsv, ["Name\tGames\tLosses\tWin rate (%)\tAverage deaths\tPosition", "A B C\t1\t0\t0\t0\t1"].join("\n"));
  });

  it("puts the unit of durations in the header", () => {
    const header = statsDelimited([], TEAM_STATS_COLUMNS, "csv");
    assert.ok(header.includes("Average game duration (s)"));
    assert.ok(!header.includes("\r\n"));
  });

  it("uses the column names, not the tooltip descriptions, as export headers", () => {
    const header = statsDelimited([], HERO_STATS_COLUMNS, "csv");
    assert.ok(header.startsWith("Hero,Games,Wins,Losses,Win rate (%),"));
    assert.ok(header.includes(",Pick rate (%),Bans,Ban rate (%),Contest rate (%),"));
    assert.ok(header.includes(",KDA,"));
    assert.ok(!header.includes("/"));
  });

  it("names the file after the table and the day", () => {
    assert.equal(statsCsvFileName("heroes", new Date("2026-12-06T10:00:00Z")), "dotaops-hero-stats-2026-12-06.csv");
    assert.equal(statsCsvFileName("teams", new Date("2026-12-06T10:00:00Z")), "dotaops-team-stats-2026-12-06.csv");
  });
});

const TAB_COLUMNS: Record<StatsTableTab, readonly StatsColumn<never>[]> = {
  heroes: HERO_STATS_COLUMNS as readonly StatsColumn<never>[],
  players: PLAYER_STATS_COLUMNS as readonly StatsColumn<never>[],
  teams: TEAM_STATS_COLUMNS as readonly StatsColumn<never>[]
};

describe("column views", () => {
  it("match the view ids of the URL state", () => {
    for (const tab of ["heroes", "players", "teams"] as const) {
      assert.deepEqual(
        STATS_VIEWS[tab].map((view) => view.id),
        [...STATS_VIEW_IDS[tab]],
        tab
      );
    }
  });

  it("name only columns of their table, at most eight next to the name, and show every column somewhere", () => {
    for (const tab of ["heroes", "players", "teams"] as const) {
      const columns = TAB_COLUMNS[tab];
      const keys = new Set(columns.map((column) => column.key as string));
      const reached = new Set<string>([columns[0].key as string]);

      for (const view of STATS_VIEWS[tab]) {
        assert.ok(view.columns.length <= 8, `${tab}/${view.id} has ${view.columns.length} columns`);
        // A narrow table keeps at least three numbers next to the name.
        assert.ok(view.columns.filter((entry) => !entry.hide).length >= 3, `${tab}/${view.id}`);

        for (const entry of view.columns) {
          assert.ok(keys.has(entry.key), `${tab}/${view.id}: unknown column ${entry.key}`);
          reached.add(entry.key);
        }
      }

      assert.deepEqual([...keys].filter((key) => !reached.has(key)), [], `${tab}: columns in no view`);
    }
  });

  it("put the name first and keep the view's order and narrow-screen marks", () => {
    const shown = statsViewColumns(HERO_STATS_COLUMNS, statsViewOf("heroes", "farm"));

    assert.deepEqual(
      shown.map(({ column, hide }) => hide ? `${column.key}:${hide}` : column.key),
      ["name", "games:sm", "avgGpm", "avgXpm", "avgLastHits", "avgDenies:md", "avgLevel:md", "avgNetWorth:sm"]
    );
  });

  it("fall back to the first view for an unknown id", () => {
    assert.equal(statsViewOf("teams", "sides").id, "overview");
    assert.equal(statsViewOf("players", "farm").id, "farm");
  });
});

describe("name links", () => {
  const TOURNAMENT = "5d2f1a9c-0b3e-4c7d-8e6f-1a2b3c4d5e6f";
  const TEAM = "7a6b5c4d-3e2f-4a1b-9c8d-7e6f5a4b3c2d";
  const PROFILE = "9b8a7c6d-5e4f-4321-8765-43210fedcba9";
  const SCOPED = `?tournamentId=${TOURNAMENT}&patchId=60&from=2026-08-01T00%3A00%3A00Z&to=2026-09-01T00%3A00%3A00Z`;

  it("carry the tournament, patch and time range of the URL, and none of the other filters, sort or page", () => {
    const state = parseStatsUrl(
      new URLSearchParams(
        `tab=players&tournamentId=${TOURNAMENT}&patchId=60&from=2026-08-01&to=2026-09-01&teamId=${TEAM}` +
          "&position=2&q=ame&minGames=5&sort=kda&direction=asc&page=3&view=combat"
      )
    );
    const scope = statsLinkScope(state);

    assert.deepEqual(scope, {
      from: "2026-08-01T00:00:00Z",
      patchId: 60,
      to: "2026-09-01T00:00:00Z",
      tournamentId: TOURNAMENT
    });
    assert.equal(heroRowHref({ slug: "anti-mage" }, scope), `/stats/heroes/anti-mage${SCOPED}`);
    assert.deepEqual(playerRowHrefs({ profileId: PROFILE, teamSlug: "team-falcons" }, scope), {
      player: `/stats/players/${PROFILE}${SCOPED}`,
      team: `/stats/teams/team-falcons${SCOPED}`
    });
    assert.equal(teamRowHref({ slug: "team-falcons" }, scope), `/stats/teams/team-falcons${SCOPED}`);
  });

  it("are plain paths without filters", () => {
    const scope = statsLinkScope(parseStatsUrl(new URLSearchParams("tab=teams")));

    assert.equal(teamRowHref({ slug: "team-falcons" }, scope), "/stats/teams/team-falcons");
    assert.equal(heroRowHref({ slug: "axe" }, statsLinkScope(parseStatsUrl(new URLSearchParams("patchId=0")))), "/stats/heroes/axe?patchId=0");
  });

  it("are null without a page: no slug, an unlinked player, a player without a team", () => {
    const scope = statsLinkScope(parseStatsUrl(new URLSearchParams(`tournamentId=${TOURNAMENT}`)));

    assert.equal(heroRowHref({ slug: null }, scope), null);
    assert.equal(heroRowHref({ slug: "Anti Mage" }, scope), null);
    assert.deepEqual(playerRowHrefs({ profileId: null, teamSlug: null }, scope), { player: null, team: null });
    assert.deepEqual(playerRowHrefs({ profileId: PROFILE, teamSlug: null }, scope), {
      player: `/stats/players/${PROFILE}?tournamentId=${TOURNAMENT}`,
      team: null
    });
    assert.equal(teamRowHref({ slug: null }, scope), null);
  });
});

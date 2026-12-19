import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { Tournament } from "@/lib/types";

import {
  featuredDateRange,
  featuredStatusLabel,
  featuredTeamsLabel,
  featuredTournamentCard,
  sortTournamentsForLanding
} from "./homepage-featured.ts";

function tournament(patch: Partial<Tournament> = {}): Tournament {
  return {
    description: "",
    endsAt: "2026-08-23T12:08:38+00:00",
    format: "groups_playoff",
    id: "t-1",
    imageUrl: null,
    organizer: "DotaOps",
    prizePool: "TBD",
    registrationsCount: 16,
    slug: "the-international-2026",
    startsAt: "2026-08-13T03:03:26+00:00",
    status: "finished",
    teamsCount: 16,
    title: "The International 2026",
    ...patch
  };
}

const NOW = Date.parse("2026-12-06T12:00:00Z");

describe("featuredDateRange", () => {
  it("joins days in one month", () => {
    assert.equal(featuredDateRange("2026-08-13T03:03:26Z", "2026-08-23T12:08:38Z"), "Aug 13–23, 2026");
  });

  it("names both months across months and both years across years", () => {
    assert.equal(featuredDateRange("2026-08-28T10:00:00Z", "2026-09-02T10:00:00Z"), "Aug 28 – Sep 2, 2026");
    assert.equal(featuredDateRange("2026-12-28T10:00:00Z", "2027-01-03T10:00:00Z"), "Dec 28, 2026 – Jan 3, 2027");
  });

  it("shows one day without an end, with an end on the same day and with an end before the start", () => {
    assert.equal(featuredDateRange("2026-05-13T09:55:00Z", null), "May 13, 2026");
    assert.equal(featuredDateRange("2026-05-13T09:55:00Z", "2026-05-13T20:00:00Z"), "May 13, 2026");
    assert.equal(featuredDateRange("2026-05-13T09:55:00Z", "2026-05-01T00:00:00Z"), "May 13, 2026");
  });

  it("uses UTC days", () => {
    assert.equal(featuredDateRange("2026-05-13T23:30:00-05:00", undefined), "May 14, 2026");
  });

  it("says TBD without a usable start", () => {
    assert.equal(featuredDateRange(null, "2026-05-20T00:00:00Z"), "Dates TBD");
    assert.equal(featuredDateRange("not a date", null), "Dates TBD");
  });
});

describe("featuredTeamsLabel", () => {
  it("counts the teams that played once live or finished", () => {
    assert.equal(featuredTeamsLabel(tournament({ registrationsCount: 17, teamsCount: 17 })), "17 teams");
    assert.equal(featuredTeamsLabel(tournament({ registrationsCount: 14, status: "live", teamsCount: 16 })), "14 teams");
    assert.equal(featuredTeamsLabel(tournament({ registrationsCount: 0, teamsCount: 8 })), "No teams yet");
  });

  it("shows filled places while open or upcoming", () => {
    assert.equal(featuredTeamsLabel(tournament({ registrationsCount: 10, status: "registration" })), "10/16 teams");
    assert.equal(featuredTeamsLabel(tournament({ registrationsCount: 0, status: "published" })), "0/16 teams");
    assert.equal(featuredTeamsLabel(tournament({ registrationsCount: 16, status: "published" })), "16/16 teams");
  });

  it("handles a tournament without places", () => {
    assert.equal(featuredTeamsLabel(tournament({ registrationsCount: 3, teamsCount: 0 })), "3 teams");
    assert.equal(featuredTeamsLabel(tournament({ registrationsCount: 0, teamsCount: 0 })), "No teams yet");
    assert.equal(featuredTeamsLabel(tournament({ registrationsCount: 1, status: "live", teamsCount: 1 })), "1 team");
  });
});

describe("featuredStatusLabel", () => {
  it("spells out an open registration and keeps the list's other labels", () => {
    assert.equal(featuredStatusLabel(tournament({ status: "registration", registrationsCount: 15 }), NOW), "Registration open");
    assert.equal(featuredStatusLabel(tournament({ status: "registration" }), NOW), "Full");
    assert.equal(featuredStatusLabel(tournament({ status: "published" }), NOW), "Full");
    assert.equal(featuredStatusLabel(tournament({ status: "finished" }), NOW), "Finished");
    assert.equal(featuredStatusLabel(tournament({ status: "live" }), NOW), "Live");
    assert.equal(
      featuredStatusLabel(tournament({ startsAt: "2027-02-01T10:00:00Z", status: "published", registrationsCount: 2 }), NOW),
      "Upcoming"
    );
  });
});

describe("featuredTournamentCard", () => {
  it("builds the card with a human format, the dates and the teams", () => {
    const card = featuredTournamentCard(
      tournament({ description: "  The year's last major.  ", imageUrl: "https://example.test/ti.png" }),
      NOW
    );

    assert.deepEqual(card, {
      description: "The year's last major.",
      formatLabel: "Groups + playoff",
      href: "/turnirji/the-international-2026",
      id: "t-1",
      imageUrl: "https://example.test/ti.png",
      phase: "finished",
      stats: [
        { label: "Dates", value: "Aug 13–23, 2026" },
        { label: "Teams", value: "16 teams" }
      ],
      statusLabel: "Finished",
      title: "The International 2026"
    });
  });

  it("drops an empty description and photo, and adds an announced prize pool", () => {
    const card = featuredTournamentCard(tournament({ description: "   ", imageUrl: " ", prizePool: "$1,000,000" }), NOW);

    assert.equal(card.description, null);
    assert.equal(card.imageUrl, null);
    assert.deepEqual(card.stats.at(-1), { label: "Prize pool", value: "$1,000,000" });
  });
});

describe("sortTournamentsForLanding", () => {
  it("puts live, open and upcoming events first, soonest first, then finished ones, latest first", () => {
    const order = sortTournamentsForLanding([
      tournament({ id: "old", startsAt: "2026-05-13T00:00:00Z", status: "finished", title: "Old" }),
      tournament({ id: "later", startsAt: "2027-03-01T00:00:00Z", status: "published", title: "Later" }),
      tournament({ id: "new", startsAt: "2026-11-20T00:00:00Z", status: "finished", title: "New" }),
      tournament({ id: "open", startsAt: "2027-01-10T00:00:00Z", status: "registration", title: "Open" }),
      tournament({ id: "sooner", startsAt: "2027-02-01T00:00:00Z", status: "published", title: "Sooner" }),
      tournament({ id: "live", startsAt: "2026-12-01T00:00:00Z", status: "live", title: "Live" }),
      tournament({ id: "undated", startsAt: "", status: "finished", title: "Undated" })
    ]).map((entry) => entry.id);

    assert.deepEqual(order, ["live", "open", "sooner", "later", "new", "old", "undated"]);
  });
});

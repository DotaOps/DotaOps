"use client";

import { X } from "lucide-react";
import { useEffect, useState } from "react";

import { HeroIcon } from "@/components/analytics/hero-icon";
import { formatJoined, readableError, roleLabel } from "@/components/team-management/team-shared";
import { initials } from "@/components/ui/ui";
import { getTeamRosterProfile, type TeamMember, type TeamRosterProfile } from "@/lib/team-data";

type PanelState =
  | { status: "loading" }
  | { message: string; status: "error" }
  | { profile: TeamRosterProfile; status: "ready" };

function formatNumber(value: number, digits = 2) {
  return Number.isInteger(value) ? String(value) : value.toFixed(digits);
}

/** Side panel with one roster member's details and stats. */
export function TeamMemberPanel({
  isOwner,
  member,
  onClose,
  teamId
}: {
  isOwner: boolean;
  member: TeamMember;
  onClose: () => void;
  teamId: string;
}) {
  const [state, setState] = useState<PanelState>({ status: "loading" });

  useEffect(() => {
    let cancelled = false;

    getTeamRosterProfile(teamId, member.profileId)
      .then((profile) => {
        if (!cancelled) setState({ profile, status: "ready" });
      })
      .catch((caught: unknown) => {
        if (!cancelled) setState({ message: readableError(caught, "Player details couldn't be loaded."), status: "error" });
      });

    return () => {
      cancelled = true;
    };
  }, [member.profileId, teamId]);

  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      if (event.key === "Escape") onClose();
    }

    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  const profile = state.status === "ready" ? state.profile : null;
  const name = profile?.displayName || member.displayName || member.nickname;
  const stats = profile?.stats;
  const joined = formatJoined(profile?.joinedAt ?? member.joinedAt);
  const heroes = (profile?.mostPlayedHeroes ?? []).slice(0, 5);

  return (
    <div
      className="mt-backdrop"
      onClick={(event) => event.target === event.currentTarget && onClose()}
      role="presentation"
    >
      <aside aria-labelledby="mt-panel-title" aria-modal="true" className="mt-panel" role="dialog">
        <header className="mt-panel-head">
          <span
            aria-hidden="true"
            className="ui-avatar mt-panel-avatar"
            style={member.avatarUrl ? { backgroundImage: `url(${member.avatarUrl})` } : undefined}
          >
            {member.avatarUrl ? null : initials(name)}
          </span>
          <div>
            <h2 className="ui-section-title" id="mt-panel-title">{name}</h2>
            <p className="ui-muted">
              {[roleLabel(profile?.role ?? member.role), isOwner ? "Owner" : null, joined ? `Joined ${joined}` : null]
                .filter(Boolean)
                .join(" · ")}
            </p>
          </div>
          <button aria-label="Close" className="ui-button ui-button-quiet mt-panel-close" onClick={onClose} type="button">
            <X aria-hidden="true" size={18} />
          </button>
        </header>

        {state.status === "loading" ? (
          <div aria-hidden="true" className="mt-panel-stats">
            {Array.from({ length: 4 }, (_, index) => <span className="ui-bone mt-stat-bone" key={index} />)}
          </div>
        ) : null}

        {state.status === "error" ? <p className="ui-alert ui-alert-error">{state.message}</p> : null}

        {stats && stats.gamesPlayed > 0 ? (
          <>
            <dl className="mt-panel-stats">
              {([
                ["Games", String(stats.gamesPlayed)],
                ["Win rate", `${formatNumber(stats.winRate, 1)}%`],
                ["KDA", formatNumber(stats.kda)],
                ["Avg K / D / A", `${formatNumber(stats.avgKills, 1)} / ${formatNumber(stats.avgDeaths, 1)} / ${formatNumber(stats.avgAssists, 1)}`]
              ] as const).map(([label, value]) => (
                <div className="ui-stat" key={label}>
                  <dt className="ui-label">{label}</dt>
                  <dd className="mt-stat-value">{value}</dd>
                </div>
              ))}
            </dl>

            {heroes.length > 0 ? (
              <section className="ui-stack">
                <h3 className="ui-label">Most played</h3>
                <ul className="mt-heroes">
                  {heroes.map((hero) => (
                    <li key={hero.key}>
                      <span className="mt-hero">
                        <HeroIcon iconUrl={hero.iconUrl} name={hero.name} size={28} />
                        <span className="mt-hero-name">{hero.name ?? "Unknown hero"}</span>
                      </span>
                      <span className="ui-muted ui-num mt-hero-record">
                        {hero.gamesPlayed} {hero.gamesPlayed === 1 ? "game" : "games"} · {Math.round(hero.winRate)}%
                      </span>
                    </li>
                  ))}
                </ul>
              </section>
            ) : null}
          </>
        ) : null}

        {stats && stats.gamesPlayed === 0 ? (
          <p className="ui-muted">No analyzed matches yet. Stats show up once this player&apos;s tournament games are imported.</p>
        ) : null}
      </aside>
    </div>
  );
}

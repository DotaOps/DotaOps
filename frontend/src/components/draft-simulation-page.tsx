"use client";

import { ArrowLeftRight, RotateCcw, Search, X } from "lucide-react";
import Image from "next/image";
import { useEffect, useMemo, useState } from "react";

import { PageHeader } from "@/components/ui/ui";
import type { DraftHeroesResponse } from "@/lib/draft-heroes";
import type { DraftHero, DraftPredictionResult, DraftTeamSide } from "@/lib/draft-prediction";
import { classNames } from "@/lib/utils";

import "./draft-simulation.css";

type DraftTeam = "teamA" | "teamB";

type HeroesState =
  | { status: "loading" }
  | { message: string; status: "error" }
  | ({ status: "ready" } & DraftHeroesResponse);

/** A prediction (or its failure) for one exact draft, so a stale response never shows for a changed draft. */
interface PredictionOutcome {
  error?: string;
  key: string;
  prediction?: DraftPredictionResult;
}

const TEAM_SIZE = 5;
// Roughly the first screen of the hero grid: these icons load right away, the rest as you scroll.
const EAGER_ICON_COUNT = 48;

const sideOptions: Array<{ id: DraftTeamSide; label: string; title: string }> = [
  { id: "radiant", label: "Radiant", title: "Team A plays Radiant" },
  { id: "dire", label: "Dire", title: "Team A plays Dire" },
  { id: "neutral", label: "Neutral", title: "Ignore side advantage" }
];

const teamLabel: Record<DraftTeam, string> = { teamA: "Team A", teamB: "Team B" };

function normalizeQuery(value: string) {
  return value.trim().toLowerCase().replace(/[^a-z0-9]/g, "");
}

function opposingSide(side: DraftTeamSide): DraftTeamSide {
  if (side === "radiant") {
    return "dire";
  }

  return side === "dire" ? "radiant" : "neutral";
}

function sideLabel(side: DraftTeamSide) {
  return side === "neutral" ? null : side.charAt(0).toUpperCase() + side.slice(1);
}

function modelDate(value: string | null) {
  return value
    ? new Intl.DateTimeFormat("en-US", { dateStyle: "medium" }).format(new Date(value))
    : null;
}

async function readResponseMessage(response: Response, fallback: string) {
  try {
    const payload = (await response.json()) as { message?: unknown };

    return typeof payload.message === "string" ? payload.message : fallback;
  } catch {
    return fallback;
  }
}

/** `initialData` is rendered on the server; without it (or on retry) the page asks the API. */
export function DraftSimulationPage({ initialData }: { initialData?: DraftHeroesResponse | null }) {
  const [activeTeam, setActiveTeam] = useState<DraftTeam>("teamA");
  const [heroesState, setHeroesState] = useState<HeroesState>(() =>
    initialData ? { ...initialData, status: "ready" } : { status: "loading" }
  );
  const [hasServerData] = useState(Boolean(initialData));
  const [heroesToken, setHeroesToken] = useState(0);
  const [outcome, setOutcome] = useState<PredictionOutcome | null>(null);
  const [predictToken, setPredictToken] = useState(0);
  const [query, setQuery] = useState("");
  const [teamA, setTeamA] = useState<number[]>([]);
  const [teamASide, setTeamASide] = useState<DraftTeamSide>("radiant");
  const [teamB, setTeamB] = useState<number[]>([]);

  useEffect(() => {
    if (hasServerData && heroesToken === 0) {
      return;
    }

    const controller = new AbortController();

    fetch("/api/draft-simulation/heroes", { cache: "no-store", signal: controller.signal })
      .then(async (response) => {
        if (!response.ok) {
          throw new Error(await readResponseMessage(response, "Heroes couldn't be loaded."));
        }

        const payload = (await response.json()) as DraftHeroesResponse;
        setHeroesState({ ...payload, status: "ready" });
      })
      .catch((caught: unknown) => {
        if (!controller.signal.aborted) {
          setHeroesState({
            message: caught instanceof Error ? caught.message : "Heroes couldn't be loaded.",
            status: "error"
          });
        }
      });

    return () => controller.abort();
  }, [hasServerData, heroesToken]);

  const heroes = useMemo(() => (heroesState.status === "ready" ? heroesState.heroes : []), [heroesState]);
  const model = heroesState.status === "ready" ? heroesState.model : null;
  const catalogAvailable = heroesState.status === "ready" && heroesState.catalogStatus === "full";
  const heroById = useMemo(() => new Map(heroes.map((hero) => [hero.id, hero])), [heroes]);
  const unsupportedPicks = [...teamA, ...teamB].flatMap((id) => {
    const hero = heroById.get(id);
    return hero?.supportsPrediction ? [] : [hero?.name ?? `#${id}`];
  });
  const supportedHeroCount = heroes.filter((hero) => hero.supportsPrediction).length;

  // The draft identity changes when a supported pair of full rosters or the side changes.
  const draftKey = teamA.length === TEAM_SIZE && teamB.length === TEAM_SIZE && unsupportedPicks.length === 0
    ? `${teamA.join(",")}|${teamB.join(",")}|${teamASide}|${predictToken}`
    : null;

  useEffect(() => {
    if (!draftKey) {
      return;
    }

    const controller = new AbortController();

    fetch("/api/draft-simulation/predict", {
      body: JSON.stringify({ teamAHeroIds: teamA, teamASide, teamBHeroIds: teamB }),
      headers: { "Content-Type": "application/json" },
      method: "POST",
      signal: controller.signal
    })
      .then(async (response) => {
        if (!response.ok) {
          throw new Error(await readResponseMessage(response, "The prediction failed."));
        }

        setOutcome({ key: draftKey, prediction: (await response.json()) as DraftPredictionResult });
      })
      .catch((caught: unknown) => {
        if (!controller.signal.aborted) {
          setOutcome({ error: caught instanceof Error ? caught.message : "The prediction failed.", key: draftKey });
        }
      });

    return () => controller.abort();
  }, [draftKey, teamA, teamASide, teamB]);

  const teamOf = useMemo(() => {
    const map = new Map<number, DraftTeam>();
    teamA.forEach((id) => map.set(id, "teamA"));
    teamB.forEach((id) => map.set(id, "teamB"));
    return map;
  }, [teamA, teamB]);

  const filteredHeroes = useMemo(() => {
    const normalized = normalizeQuery(query);

    return normalized ? heroes.filter((hero) => hero.normalizedName.includes(normalized)) : heroes;
  }, [heroes, query]);

  const current = outcome && outcome.key === draftKey ? outcome : null;
  const isPredicting = draftKey !== null && current === null;
  const picksLeft = TEAM_SIZE * 2 - teamA.length - teamB.length;
  const isDraftEmpty = teamA.length === 0 && teamB.length === 0;

  function addHero(heroId: number) {
    if (teamOf.has(heroId)) {
      return;
    }

    const other: DraftTeam = activeTeam === "teamA" ? "teamB" : "teamA";
    const sizes = { teamA: teamA.length, teamB: teamB.length };
    // Fill the targeted team; if it's already full, the pick goes to the other one.
    const target = sizes[activeTeam] < TEAM_SIZE ? activeTeam : sizes[other] < TEAM_SIZE ? other : null;

    if (!target) {
      return;
    }

    (target === "teamA" ? setTeamA : setTeamB)((list) => [...list, heroId]);

    const targetOther: DraftTeam = target === "teamA" ? "teamB" : "teamA";

    if (sizes[target] + 1 === TEAM_SIZE && sizes[targetOther] < TEAM_SIZE) {
      setActiveTeam(targetOther);
    } else {
      setActiveTeam(target);
    }
  }

  function removeHero(team: DraftTeam, heroId: number) {
    (team === "teamA" ? setTeamA : setTeamB)((list) => list.filter((id) => id !== heroId));
    setActiveTeam(team);
  }

  function clearDraft() {
    setTeamA([]);
    setTeamB([]);
    setActiveTeam("teamA");
  }

  function swapTeams() {
    setTeamA(teamB);
    setTeamB(teamA);
    setActiveTeam((team) => (team === "teamA" ? "teamB" : "teamA"));
  }

  const teamBSide = opposingSide(teamASide);
  const version = model ? [model.version ? `Model v${model.version}` : "Model", modelDate(model.createdAt)].filter(Boolean).join(" · ") : null;

  return (
    <div className="ui-page ui-page-full ds">
      <PageHeader
        actions={
          <>
            <button className="ui-button ui-button-quiet ui-button-sm" disabled={isDraftEmpty} onClick={swapTeams} type="button">
              <ArrowLeftRight aria-hidden="true" size={15} /> Swap
            </button>
            <button className="ui-button ui-button-quiet ui-button-sm" disabled={isDraftEmpty} onClick={clearDraft} type="button">
              <RotateCcw aria-hidden="true" size={15} /> Clear
            </button>
          </>
        }
        subtitle="Pick five heroes per team to see who the model favors."
        title="Draft simulation"
      />

      <section aria-label="Draft" className="ds-board">
        <TeamDraft
          heroById={heroById}
          ids={teamA}
          isActive={activeTeam === "teamA"}
          onActivate={() => setActiveTeam("teamA")}
          onRemove={(id) => removeHero("teamA", id)}
          side={teamASide}
          team="teamA"
        />

        <div className="ds-result" aria-live="polite">
          <div aria-label="Team A side" className="ui-segmented" role="group">
            {sideOptions.map((option) => (
              <button
                aria-pressed={teamASide === option.id}
                className={classNames("ui-segment", teamASide === option.id && "is-active")}
                key={option.id}
                onClick={() => setTeamASide(option.id)}
                title={option.title}
                type="button"
              >
                {option.label}
              </button>
            ))}
          </div>

          <PredictionResult
            isPredicting={isPredicting}
            onRetry={() => setPredictToken((token) => token + 1)}
            // While a changed draft recalculates, keep showing the last result (dimmed) so the panel doesn't jump.
            outcome={current ?? (isPredicting && outcome?.prediction ? outcome : null)}
            picksLeft={picksLeft}
            teamASide={teamASide}
            teamBSide={teamBSide}
            unsupportedPicks={unsupportedPicks}
          />

          {version ? <p className="ds-model">{version}</p> : null}
        </div>

        <TeamDraft
          heroById={heroById}
          ids={teamB}
          isActive={activeTeam === "teamB"}
          onActivate={() => setActiveTeam("teamB")}
          onRemove={(id) => removeHero("teamB", id)}
          side={teamBSide}
          team="teamB"
        />
      </section>

      <section className="ui-section">
        <div className="ds-pool-head">
          <h2 className="ui-section-title">
            Heroes
            {picksLeft > 0 ? (
              <span className="ds-pool-target"> · picking for {teamLabel[activeTeam]}</span>
            ) : null}
          </h2>
          <div className="ds-search-group">
            <label className="ds-search">
              <Search aria-hidden="true" size={16} />
              <input
                aria-describedby={model ? "draft-hero-coverage" : undefined}
                aria-label="Search heroes"
                className="ui-input"
                onChange={(event) => setQuery(event.target.value)}
                placeholder="Search heroes"
                type="search"
                value={query}
              />
            </label>
            {model ? (
              <p className="ui-muted ds-search-hint" id="draft-hero-coverage">
                {catalogAvailable
                  ? `This model version supports ${supportedHeroCount} of ${heroes.length} heroes for predictions.`
                  : `Full hero catalog unavailable. Showing ${supportedHeroCount} model-supported heroes.`}
              </p>
            ) : null}
          </div>
        </div>

        {heroesState.status === "loading" ? (
          <div aria-hidden="true" className="ds-grid">
            {Array.from({ length: 24 }, (_, index) => (
              <span className="ui-bone ds-tile-bone" key={index} />
            ))}
          </div>
        ) : null}

        {heroesState.status === "error" ? (
          <div className="ui-alert ui-alert-error ds-alert" role="alert">
            <span>{heroesState.message}</span>
            <button className="ui-button ui-button-ghost ui-button-sm" onClick={() => {
              setHeroesState({ status: "loading" });
              setHeroesToken((token) => token + 1);
            }} type="button">
              Try again
            </button>
          </div>
        ) : null}

        {heroesState.status === "ready" && filteredHeroes.length === 0 ? (
          <p className="ui-muted" role="status">No hero matches &ldquo;{query}&rdquo;.</p>
        ) : null}

        {filteredHeroes.length > 0 ? (
          <div className="ds-grid">
            {filteredHeroes.map((hero, index) => {
              const pickedBy = teamOf.get(hero.id);

              return (
                <button
                  className={classNames("ds-tile", pickedBy && "is-picked")}
                  disabled={Boolean(pickedBy) || picksLeft === 0}
                  key={hero.id}
                  onClick={() => addHero(hero.id)}
                  title={pickedBy ? `${hero.name} · ${teamLabel[pickedBy]}` : hero.name}
                  type="button"
                >
                  <HeroIcon eager={index < EAGER_ICON_COUNT} hero={hero} />
                  <span className="ds-tile-label">
                    <span className="ds-tile-name">{hero.name}</span>
                    {hero.supportsPrediction ? null : <span className="ds-tile-model">No prediction</span>}
                  </span>
                  {pickedBy ? <span className="ds-tile-team">{pickedBy === "teamA" ? "A" : "B"}</span> : null}
                </button>
              );
            })}
          </div>
        ) : null}
      </section>
    </div>
  );
}

function TeamDraft({
  heroById,
  ids,
  isActive,
  onActivate,
  onRemove,
  side,
  team
}: {
  heroById: Map<number, DraftHero>;
  ids: number[];
  isActive: boolean;
  onActivate: () => void;
  onRemove: (heroId: number) => void;
  side: DraftTeamSide;
  team: DraftTeam;
}) {
  const sideName = sideLabel(side);

  return (
    <div className={classNames("ds-team", isActive && "is-active", `is-${side}`)}>
      <button aria-pressed={isActive} className="ds-team-head" onClick={onActivate} type="button">
        <span className="ds-team-name">{teamLabel[team]}</span>
        {sideName ? <span className="ds-team-side">{sideName}</span> : null}
        <span className="ds-team-count">{ids.length}/{TEAM_SIZE}</span>
      </button>

      <ol className="ds-slots">
        {Array.from({ length: TEAM_SIZE }, (_, index) => {
          const hero = ids[index] !== undefined ? heroById.get(ids[index]) : undefined;

          if (!hero) {
            return (
              <li key={`empty-${index}`}>
                <div className="ds-slot is-empty">
                  <span aria-hidden="true" className="ds-icon is-empty" />
                  {index === ids.length && isActive ? <span>Next pick</span> : null}
                </div>
              </li>
            );
          }

          return (
            <li key={hero.id}>
              <div className="ds-slot">
                <HeroIcon hero={hero} />
                <span className="ds-slot-name">{hero.name}</span>
                <button
                  aria-label={`Remove ${hero.name}`}
                  className="ds-slot-remove"
                  onClick={() => onRemove(hero.id)}
                  type="button"
                >
                  <X aria-hidden="true" size={14} />
                </button>
              </div>
            </li>
          );
        })}
      </ol>
    </div>
  );
}

function HeroIcon({ eager = false, hero }: { eager?: boolean; hero: DraftHero }) {
  const [failedUrl, setFailedUrl] = useState<string | null>(null);
  return (
    <span className="ds-icon">
      {hero.iconUrl && failedUrl !== hero.iconUrl ? (
        <Image
          alt=""
          height={32}
          loading={eager ? "eager" : "lazy"}
          onError={() => setFailedUrl(hero.iconUrl)}
          sizes="32px"
          src={hero.iconUrl}
          unoptimized={hero.iconUrl.startsWith("https://")}
          width={32}
        />
      ) : (
        <span aria-hidden="true">{hero.name.slice(0, 2).toUpperCase()}</span>
      )}
    </span>
  );
}

function PredictionResult({
  isPredicting,
  onRetry,
  outcome,
  picksLeft,
  teamASide,
  teamBSide,
  unsupportedPicks
}: {
  isPredicting: boolean;
  onRetry: () => void;
  outcome: PredictionOutcome | null;
  picksLeft: number;
  teamASide: DraftTeamSide;
  teamBSide: DraftTeamSide;
  unsupportedPicks: string[];
}) {
  if (unsupportedPicks.length > 0) {
    return (
      <div className="ds-result-body">
        <p className="ds-result-note">Prediction unavailable</p>
        <p className="ds-model">This model cannot estimate drafts that include {unsupportedPicks.join(", ")}.</p>
      </div>
    );
  }

  if (outcome?.error) {
    return (
      <div className="ds-result-body">
        <p className="ui-alert ui-alert-error" role="alert">{outcome.error}</p>
        <button className="ui-button ui-button-ghost ui-button-sm" onClick={onRetry} type="button">
          Try again
        </button>
      </div>
    );
  }

  const prediction = outcome?.prediction ?? null;
  const a = prediction ? Math.round(prediction.teamAWinProbability * 1000) / 10 : null;
  const b = prediction ? Math.round(prediction.teamBWinProbability * 1000) / 10 : null;
  const favored = a !== null && b !== null ? (a === b ? null : a > b ? "teamA" : "teamB") : null;

  return (
    <div className={classNames("ds-result-body", isPredicting && "is-pending")}>
      <div className="ds-odds">
        <span className={classNames("ds-odd", favored === "teamA" && "is-favored")}>
          {a !== null ? `${a.toFixed(1)}%` : "–"}
        </span>
        <span className="ds-vs">vs</span>
        <span className={classNames("ds-odd", favored === "teamB" && "is-favored")}>
          {b !== null ? `${b.toFixed(1)}%` : "–"}
        </span>
      </div>

      <div
        aria-label={a !== null ? `Team A ${a}% win estimate` : "No estimate yet"}
        className={classNames("ds-split", prediction && "is-live")}
        role="img"
      >
        <span className={`is-${teamASide}`} style={{ width: `${a ?? 50}%` }} />
        <span className={`is-${teamBSide}`} />
      </div>

      <p className="ds-result-note">
        {prediction
          ? favored
            ? `${teamLabel[favored]} favored`
            : "Even draft"
          : `${picksLeft} ${picksLeft === 1 ? "pick" : "picks"} left`}
      </p>
    </div>
  );
}

import type { ReactNode } from "react";

import { formatDecimal, formatRate, formatRecord, formatWhole } from "@/components/analytics/personal/personal-analytics-format";
import type { HeroMasteryResponse, HeroMasteryVerdict } from "@/lib/analytics-data";

const VERDICT: Record<HeroMasteryVerdict, { label: string; pill: string; text: string }> = {
  INSUFFICIENT_DATA: {
    label: "Not enough games",
    pill: "ui-pill",
    text: "Too few games on this hero for a verdict. The numbers below are still exact."
  },
  NEEDS_WORK: {
    label: "Focus area",
    pill: "ui-pill ui-pill-accent",
    text: "At least one part of your game on this hero is below your own average."
  },
  STABLE: {
    label: "Stable pick",
    pill: "ui-pill",
    text: "You play this hero about as well as your heroes overall."
  },
  STRONG: {
    label: "Strong hero",
    pill: "ui-pill ui-pill-ok",
    text: "You play this hero better than your heroes overall."
  }
};

function Stat({ children, detail, label }: Readonly<{ children: ReactNode; detail?: string; label: string }>) {
  return (
    <div className="ui-stat">
      <span className="ui-label">{label}</span>
      <strong className="ui-stat-value">{children}</strong>
      {detail ? <span className="ui-muted">{detail}</span> : null}
    </div>
  );
}

/** The verdict, the four headline numbers (as in Me's summary) and the other per-game averages. */
export function HeroMasterySummary({ mastery }: Readonly<{ mastery: HeroMasteryResponse }>) {
  const verdict = VERDICT[mastery.masteryVerdict];
  const leadingNote = mastery.deterministicNotes.find((note) => note.message.trim())?.message;

  return (
    <>
      <div className="ui-card an-hero-verdict" data-testid="hero-mastery-verdict">
        <span className={verdict.pill} data-verdict={mastery.masteryVerdict}>
          {verdict.label}
        </span>
        <p>
          {verdict.text}
          {leadingNote ? <span className="ui-muted"> {leadingNote}</span> : null}
        </p>
      </div>

      <div className="ui-card an-stats" data-testid="hero-mastery-summary">
        <Stat detail={`${formatRecord(mastery.wins, mastery.losses)} W–L`} label="Games">
          {formatWhole(mastery.games)}
        </Stat>
        <Stat detail="of these games won" label="Win rate">
          {formatRate(mastery.winRate)}
        </Stat>
        <Stat
          detail={`${formatDecimal(mastery.avgKills, 1)} / ${formatDecimal(mastery.avgDeaths, 1)} / ${formatDecimal(mastery.avgAssists, 1)}`}
          label="KDA"
        >
          {formatDecimal(mastery.kda)}
        </Stat>
        <Stat detail={`XPM ${formatWhole(mastery.avgXpPerMin)}`} label="GPM">
          {formatWhole(mastery.avgGoldPerMin)}
        </Stat>
      </div>

      <div className="ui-card an-hero-averages" data-testid="hero-mastery-averages">
        <Stat label="Hero damage">{formatWhole(mastery.avgHeroDamage)}</Stat>
        <Stat label="Tower damage">{formatWhole(mastery.avgTowerDamage)}</Stat>
        <Stat label="Healing">{formatWhole(mastery.avgHeroHealing)}</Stat>
        <Stat label="Net worth">{formatWhole(mastery.avgNetWorth)}</Stat>
        <Stat label="Last hits / denies">
          {formatWhole(mastery.avgLastHits)} / {formatWhole(mastery.avgDenies)}
        </Stat>
        <Stat label="Level">{formatDecimal(mastery.avgLevel, 1)}</Stat>
      </div>
    </>
  );
}

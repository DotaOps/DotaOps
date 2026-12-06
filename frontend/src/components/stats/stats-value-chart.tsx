import type { StatsColumnKind } from "@/lib/public-stats-table";
import { formatStatsValue } from "@/lib/public-stats-table";

const WIDTH = 220;
const HEIGHT = 56;
const PAD = 3;

export interface StatsValueSpread {
  /** Better first: 1 is the best on the page. `null` when the column has no better side (durations). */
  rank: number | null;
  sorted: number[];
  value: number;
}

/** Where `value` stands among the page's `values`: sorted low to high, and its rank by the better side. */
export function statsValueSpread(values: readonly number[], value: number, better: "higher" | "lower" | null): StatsValueSpread {
  const sorted = [...values].sort((a, b) => a - b);
  const rank = better === null ? null : 1 + values.filter((other) => (better === "higher" ? other > value : other < value)).length;

  return { rank, sorted, value };
}

/**
 * The hover chart of a stats cell: every value of the column on this page, low to high, as an area, with the hovered
 * value marked; under it the lowest, this and the highest value, and the rank.
 */
export function StatsValueChart({
  kind,
  spread,
  title
}: Readonly<{ kind: StatsColumnKind; spread: StatsValueSpread; title: string }>) {
  const { rank, sorted, value } = spread;
  const min = sorted[0] ?? value;
  const max = sorted.at(-1) ?? value;
  const range = max - min || 1;
  const step = sorted.length > 1 ? (WIDTH - PAD * 2) / (sorted.length - 1) : 0;
  const x = (index: number) => PAD + index * step;
  const y = (v: number) => HEIGHT - PAD - ((v - min) / range) * (HEIGHT - PAD * 2);
  const line = sorted.map((v, index) => `${x(index).toFixed(1)},${y(v).toFixed(1)}`).join(" L");
  const area = `M${x(0).toFixed(1)},${HEIGHT} L${line} L${x(sorted.length - 1).toFixed(1)},${HEIGHT} Z`;
  // Equal values share a spot: mark the middle one.
  const first = sorted.indexOf(value);
  const last = sorted.lastIndexOf(value);
  const at = first < 0 ? 0 : Math.round((first + last) / 2);
  const markX = sorted.length > 1 ? x(at) : WIDTH / 2;
  const markY = y(value);

  return (
    <div className="st-spread">
      <strong className="ui-tip-title">{title}</strong>
      {sorted.length > 1 ? (
        <svg aria-hidden="true" className="st-spread-chart" focusable="false" viewBox={`0 0 ${WIDTH} ${HEIGHT}`}>
          <path className="st-spread-area" d={area} />
          <path className="st-spread-line" d={`M${line}`} />
          <line className="st-spread-mark" x1={markX} x2={markX} y1={0} y2={HEIGHT} />
          <circle className="st-spread-dot" cx={markX} cy={markY} r={3.5} />
        </svg>
      ) : null}
      <dl className="st-spread-values">
        <div>
          <dt>min</dt>
          <dd>{formatStatsValue(min, kind)}</dd>
        </div>
        <div className="is-current">
          <dt>val</dt>
          <dd>{formatStatsValue(value, kind)}</dd>
        </div>
        <div>
          <dt>max</dt>
          <dd>{formatStatsValue(max, kind)}</dd>
        </div>
      </dl>
      <span className="ui-tip-text">
        {rank === null
          ? `Lowest to highest of ${sorted.length} on this page.`
          : `Rank #${rank} of ${sorted.length} on this page.`}
      </span>
    </div>
  );
}

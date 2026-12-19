/** Number of automatic advances when rounding the first round up to a full bracket. */
export function bracketByes(teams: number) {
  if (teams < 2) return 0;
  return 2 ** Math.ceil(Math.log2(teams)) - teams;
}

export function finalScores(bestOf: number): [number, number][] {
  const wins = Math.floor(bestOf / 2) + 1;
  const left: [number, number][] = Array.from({ length: wins }, (_, losses) => [wins, losses]);
  return [...left, ...left.toReversed().map(([a, b]): [number, number] => [b, a])];
}

export function seriesWinner(bestOf: number, left: string, right: string) {
  if (left.trim() === "" || right.trim() === "") return null;
  const a = Number(left);
  const b = Number(right);
  if (!finalScores(bestOf).some(([x, y]) => a === x && b === y)) return null;
  return a > b ? "A" : "B";
}

/**
 * Short explanations of the numbers on the stats and analytics pages, for the hover tooltip (TooltipLayer). Keys are
 * labels as shown in table headers and stat labels, compared in lower case without punctuation; see `glossaryTip`.
 * Definitions follow docs/reference/analytics-metric-dictionary.md.
 */
const GLOSSARY: Record<string, { text: string; title?: string }> = {
  a: { text: "Assists per game: kills you helped with.", title: "Assists" },
  "a b": { text: "Player A minus player B. Green means A is ahead, red means B is ahead.", title: "A − B" },
  assists: { text: "Assists per game: kills you helped with." },
  "average weight": {
    text: "How much these games count for the verdict, from 0 to 1. Rough games and stomp losses count less."
  },
  "avg kda": { text: "(Kills + assists) ÷ deaths, averaged over the games." },
  "ban rate": { text: "Share of the games with a draft in which the hero was banned." },
  bans: { text: "Games with a draft in which the hero was banned." },
  "better than": { text: "Share of players on the same hero you did better than, from OpenDota's benchmarks." },
  change: { text: "Now minus before. Green is better, red is worse; for deaths, fewer is better." },
  "contest rate": { text: "Share of the games with a draft in which the hero was picked or banned." },
  context: { text: "How the game went for your team. Rough games and stomp losses count less for the verdict." },
  d: { text: "Deaths per game. Fewer is better.", title: "Deaths" },
  deaths: { text: "Deaths per game. Fewer is better." },
  denies: { text: "Own creeps you killed per game, so the enemy gets no gold for them." },
  difference: { text: "This hero minus your average. Green is better, red is worse." },
  dire: { text: "Games the hero played on the Dire side." },
  "dire win": { text: "Share of Dire-side games the hero won." },
  dn: { text: "Denies per game: own creeps you killed, so the enemy gets no gold for them.", title: "Denies" },
  duration: { text: "Game length in minutes and seconds." },
  games: { text: "Games counted with the current filters." },
  gpm: { text: "Gold per minute: all gold earned divided by the game's length.", title: "GPM" },
  "gpm xpm": { text: "Gold and experience earned per minute of the game.", title: "GPM / XPM" },
  hd: { text: "Hero damage per game: damage dealt to enemy heroes.", title: "Hero damage" },
  healing: { text: "Healing done to allied heroes per game." },
  hero: { text: "Click a hero to open its page with these filters." },
  "hero damage": { text: "Damage dealt to enemy heroes per game." },
  "hero dmg": { text: "Damage dealt to enemy heroes per game." },
  "hero healing": { text: "Healing done to allied heroes per game." },
  hh: { text: "Hero healing per game: healing done to allied heroes.", title: "Hero healing" },
  "in losses": { text: "Average length of the games the team lost." },
  "in wins": { text: "Average length of the games the team won." },
  k: { text: "Kills per game.", title: "Kills" },
  "k d a": { text: "Kills / deaths / assists in the game.", title: "K/D/A" },
  kda: { text: "(Kills + assists) ÷ deaths. Higher means you take part in kills without dying.", title: "KDA" },
  kills: { text: "Kills per game." },
  l: { text: "Losses. Fewer is better." },
  "last hits": { text: "Creeps you killed per game. Each one gives gold." },
  "last hits denies": { text: "Creeps you killed, and own creeps you denied, per game." },
  "last played": { text: "When you last played this hero in a tournament game." },
  length: { text: "Game length in minutes and seconds." },
  level: { text: "Hero level at the end of the game." },
  lh: { text: "Last hits per game: creeps you killed. Each one gives gold.", title: "Last hits" },
  "lh dn": { text: "Last hits and denies per game.", title: "LH / DN" },
  losses: { text: "Losses. Fewer is better." },
  "low confidence": { text: "Games with too little data to judge how they went." },
  lvl: { text: "Hero level at the end of the game.", title: "Level" },
  "net worth": { text: "Gold plus the value of your items at the end of the game." },
  "normal games": { text: "Games that went normally. They count fully for the verdict." },
  "pick rate": { text: "Share of all games in scope in which the hero was picked." },
  picks: { text: "Games in which the hero was picked." },
  player: { text: "Click a player to open their page with these filters." },
  pos: { text: "The position played most: 1 carry, 2 mid, 3 offlane, 4 soft support, 5 hard support." },
  position: { text: "The role played: 1 carry, 2 mid, 3 offlane, 4 soft support, 5 hard support." },
  radiant: { text: "Games the hero played on the Radiant side." },
  "radiant win": { text: "Share of Radiant-side games the hero won." },
  rank: { text: "The row's place in the current sort order." },
  result: { text: "Win or loss." },
  "rough games": { text: "Games where your team was far behind. They count less for the verdict." },
  series: { text: "Best-of series played, counting every game in them as one." },
  "series l": { text: "Series lost." },
  "series w": { text: "Series won." },
  "stomp losses": { text: "Losses that were one-sided from early on. They count less for the verdict." },
  tag: { text: "The team's short tag." },
  td: { text: "Tower damage per game: damage dealt to buildings.", title: "Tower damage" },
  team: { text: "For players, the team they played the most games for." },
  "this hero": { text: "Your average on this hero." },
  "top hero": { text: "The hero you played most in these games." },
  "tower damage": { text: "Damage dealt to enemy buildings per game." },
  "tower dmg": { text: "Damage dealt to enemy buildings per game." },
  verdict: { text: "Whether this number is better, similar or worse than your average, by fixed rules." },
  w: { text: "Wins.", title: "Wins" },
  "w l": { text: "Wins and losses.", title: "W–L" },
  win: { text: "Share of the games won." },
  "win rate": { text: "Share of the games won." },
  wins: { text: "Games won." },
  "wr": { text: "Share of the games won.", title: "Win rate" },
  xpm: { text: "Experience per minute: all experience earned divided by the game's length.", title: "XPM" },
  "your average": { text: "Your average over all heroes with the same filters." },
  "your median": { text: "Your middle value over these games: half were higher, half lower." }
};

const WINDOW_PATTERN = /^(last|previous|now)( \d+)?$/;

function normalize(label: string) {
  return label
    .toLowerCase()
    .replace(/[−–/·:%()]/g, " ")
    .replace(/[^a-z0-9 ]/g, "")
    .replace(/\s+/g, " ")
    .trim();
}

/** The explanation for a label, or `null` when there is none. "Last 5" and "Previous 5" get a generated one. */
export function glossaryTip(label: string): { text: string; title: string } | null {
  const clean = label.replace(/\s+/g, " ").trim();
  const key = normalize(clean);

  if (!key) {
    return null;
  }

  const entry = GLOSSARY[key];

  if (entry) {
    return { text: entry.text, title: entry.title ?? clean };
  }

  const window = WINDOW_PATTERN.exec(key);

  if (window) {
    const count = window[2]?.trim();

    if (window[1] === "now") {
      return { text: "Your latest games in the window.", title: clean };
    }

    return {
      text: window[1] === "last" ? `Your latest ${count ?? ""} games.`.replace("  ", " ") : `The ${count ?? ""} games before those.`.replace("  ", " "),
      title: clean
    };
  }

  return null;
}

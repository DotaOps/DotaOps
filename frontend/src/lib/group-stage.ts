export interface GroupPlan {
  name: string;
  teamIds: string[];
}

interface Entry {
  teamId: string;
  teamName: string;
  seedNumber: number | null;
  createdAt: string | null;
}

export function orderedTeams(entries: Entry[]) {
  return [...entries].sort((a, b) => (a.seedNumber ?? Infinity) - (b.seedNumber ?? Infinity) ||
    (a.createdAt ?? "").localeCompare(b.createdAt ?? "") || a.teamName.localeCompare(b.teamName));
}

export function swapSeeds(order: string[], position: number, selected: string) {
  const other = order.indexOf(selected);
  if (other < 0 || position < 0 || position >= order.length) return order;
  const next = [...order];
  [next[position], next[other]] = [next[other], next[position]];
  return next;
}

export function groupName(index: number) {
  return index < 26 ? `Group ${String.fromCodePoint(65 + index)}` : `Group ${index + 1}`;
}

/** Reverse the direction on every pass so the highest seeds go into different groups. */
export function distributeTeams(teamIds: string[], count: number, names: string[] = []): GroupPlan[] {
  const groups: GroupPlan[] = Array.from({ length: count }, (_, i) => ({ name: names[i] ?? groupName(i), teamIds: [] }));
  teamIds.forEach((id, i) => {
    const position = i % count;
    groups[Math.floor(i / count) % 2 ? count - 1 - position : position].teamIds.push(id);
  });
  return groups;
}

export function moveTeam<T extends GroupPlan>(groups: T[], teamId: string, target: number): T[] {
  return groups.map((group, i) => {
    const teamIds = group.teamIds.filter((id) => id !== teamId);
    if (i === target) teamIds.push(teamId);
    return { ...group, teamIds };
  });
}

/** Fill the smallest open group first, preserving the organizer's manual assignments. */
export function fillGroups<T extends GroupPlan>(groups: T[], remaining: string[], fixed: boolean[]): T[] {
  const next = groups.map((group) => ({ ...group, teamIds: [...group.teamIds] }));
  for (const id of remaining) {
    const target = next.reduce<GroupPlan | null>((smallest, group, index) =>
      !fixed[index] && (!smallest || group.teamIds.length < smallest.teamIds.length) ? group : smallest, null);
    target?.teamIds.push(id);
  }
  return next;
}

export function fixtureCount(groups: GroupPlan[], knockout = false) {
  // n-1 upper matches and n-2 lower matches, excluding automatic advances.
  if (knockout) return groups.reduce((sum, group) => sum + Math.max(0, 2 * group.teamIds.length - 3), 0);
  return groups.reduce((sum, group) => sum + group.teamIds.length * (group.teamIds.length - 1) / 2, 0);
}

export function stageProblem(groups: GroupPlan[], approved: string[], minimum: number, missingCheckIns: number) {
  const names = groups.map((group) => group.name.trim().toLowerCase());
  if (names.some((name) => !name) || new Set(names).size !== names.length) return "Give each group a unique name.";
  if (approved.length < minimum) return `Approve at least ${minimum} teams first.`;
  const assigned = groups.flatMap((group) => group.teamIds);
  if (assigned.length !== approved.length || approved.some((id) => !assigned.includes(id))) {
    return "Assign every approved team to one group.";
  }
  if (groups.some((group) => group.teamIds.length < 2)) return "Each group needs at least two teams.";
  if (missingCheckIns) return `Confirm attendance in Registrations (${missingCheckIns} remaining).`;
  return null;
}

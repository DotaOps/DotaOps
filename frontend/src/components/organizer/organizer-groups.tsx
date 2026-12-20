"use client";

import { useSearchParams } from "next/navigation";
import { useCallback, useEffect, useRef, useState, type ReactNode } from "react";

import { TournamentTeamLink } from "@/components/tournaments/tournament-team-link";
import { useOrganizerFeedback } from "@/hooks/use-organizer-feedback";
import { apiProblem } from "@/components/organizer/organizer-shared";
import { BracketView, GroupPlaces, StandingsView } from "@/components/tournaments/tournament-views";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";
import { useTournamentLiveRefresh } from "@/hooks/use-tournament-live-refresh";
import {
  distributeTeams, fillGroups, fixtureCount, groupName, moveTeam, orderedTeams, stageProblem, type GroupPlan
} from "@/lib/group-stage";
import { replaceTournamentView } from "@/lib/organizer-links";
import type { OrganizerTournament } from "@/lib/organizer-tournament-data";
import { getOrganizerGroupsData, saveGroupStage, type OrganizerGroupsData } from "@/lib/tournament-group-data";
import type { TournamentRegistration } from "@/lib/tournament-registration-data";

interface Props {
  approved: TournamentRegistration[];
  children: (reload: () => void) => ReactNode;
  onChanged: () => void;
  onMatches: (id?: string) => void;
  tournament: OrganizerTournament;
}

export function OrganizerGroups(props: Readonly<Props>) {
  const [stage, setStage] = useState<OrganizerGroupsData | null>(null);
  const [error, setError] = useState<string | null>(null);
  const id = props.tournament.id;
  const load = useCallback(async () => {
    try {
      setStage(await getOrganizerGroupsData(id));
      setError(null);
    } catch (error_) {
      setError(apiProblem(error_, "Groups couldn't be loaded.").message);
    }
  }, [id]);

  useEffect(() => {
    void Promise.resolve().then(load);
  }, [load]);

  useTournamentLiveRefresh({
    enabled: Boolean(stage && stage.matches > stage.finished && stage.groups.every((group) => group.hasMatches))
      && props.tournament.status === "live",
    hiddenIntervalMs: 0,
    intervalMs: 30_000,
    label: "group standings",
    onRefresh: load
  });

  if (error && !stage) return (
    <div className="ui-alert ui-alert-error" role="alert">
      {error} <button className="ui-button ui-button-quiet" onClick={load} type="button">Retry</button>
    </div>
  );
  if (!stage) return <span aria-hidden="true" className="ui-bone org-block-bone" />;
  return (
    <>
      {error ? <p role="alert" className="ui-alert ui-alert-error">{error}</p> : null}
      <StageEditor {...props} stage={stage} reload={load} onSave={setStage} />
    </>
  );
}

function groupSaveMessage(clear: boolean, generate: boolean, live: boolean) {
  if (clear) return "Schedule cleared. You can now update registrations and groups.";
  if (!generate) return "Groups saved.";
  return live ? "Matches ready. Open Matches to enter results." : "Matches ready. Select Start tournament to enter results.";
}

function formatDescription(robin: boolean, knockout: boolean) {
  if (robin) return "Every team plays every opponent once. First place wins the tournament.";
  if (knockout) return "The upper winner qualifies first. The upper finalist plays the lower winner for second place. In a two-team group, one match decides both places.";
  return "Every team plays its group once. The top two in each group advance to opposite halves of the playoffs.";
}

function GroupBrackets({ stage, onMatches }: Readonly<{
  stage: OrganizerGroupsData;
  onMatches: (id?: string) => void;
}>) {
  const chosen = useSearchParams().get("stage");
  const groups = stage.groups.flatMap((group) => {
    const bracket = stage.brackets.find((item) => item.matches[0]?.groupId === group.id);
    return bracket ? [{ group, bracket }] : [];
  });
  const selected = chosen ? groups.find(({ bracket }) => bracket.stageName === chosen) : null;

  return (
    <>
      {groups.length > 1 ? (
        <fieldset aria-label="Group brackets" className="ui-segmented org-tabs">
          <button type="button" aria-pressed={!selected} className={selected ? "ui-segment" : "ui-segment is-active"}
            onClick={() => replaceTournamentView({ stage: null })}>All groups</button>
          {groups.map(({ group, bracket }) => (
            <button type="button" key={group.id} aria-pressed={selected?.group.id === group.id}
              className={selected?.group.id === group.id ? "ui-segment is-active" : "ui-segment"}
              onClick={() => replaceTournamentView({ stage: bracket.stageName })}>{group.name}</button>
          ))}
        </fieldset>
      ) : null}
      {(selected ? [selected] : groups).map(({ group, bracket }) => (
        <section key={group.id} className="ui-section">
          <div className="ui-section-head">
            <h3 className="ui-section-title">{group.name}</h3>
            <GroupPlaces matches={bracket.matches} />
          </div>
          <BracketView bracket={bracket} label={group.name} onMatch={onMatches} />
        </section>
      ))}
    </>
  );
}

type EditableGroup = GroupPlan & { key: string };

function groupAssignments(
  approved: TournamentRegistration[],
  tournament: OrganizerTournament,
  stage: OrganizerGroupsData,
  draft: EditableGroup[] | null
) {
  const robin = tournament.format === "round_robin";
  const canEdit = tournament.status !== "finished" && tournament.status !== "archived" && !stage.playoffs;
  const teams = orderedTeams(approved);
  const ids = teams.map((team) => team.teamId);
  const teamNames = new Map(teams.map((team) => [team.teamId, team.teamName]));
  const saved = stage.groups.map((group) => ({
    key: group.id, name: group.name, teamIds: group.teams.map((team) => team.teamId)
  }));
  const partial = stage.locked && stage.groups.some((group) => !group.hasMatches);
  const editable = canEdit && (stage.matches === 0 || partial);
  const initialGroups = saved.length ? saved : distributeTeams(ids, 2).map((group) => ({ ...group, key: group.name }));
  const groups = robin
    ? [{ key: "robin", name: saved[0]?.name ?? "Round robin", teamIds: ids }]
    : (draft ?? initialGroups)
      .map((group) => ({ ...group, teamIds: group.teamIds.filter((id) => teamNames.has(id)) }));
  const assigned = new Set(groups.flatMap((group) => group.teamIds));
  const waiting = teams.filter((team) => !assigned.has(team.teamId));
  return { assigned, canEdit, editable, groups, ids, partial, robin, saved, teamNames, teams, waiting };
}

function groupProgress(
  approved: TournamentRegistration[],
  tournament: OrganizerTournament,
  stage: OrganizerGroupsData,
  { groups, saved, ids, robin }: ReturnType<typeof groupAssignments>
) {
  const minimum = Math.max(robin ? 2 : 4, tournament.settings.minTeams);
  const missing = tournament.settings.checkInEnabled ? approved.filter((team) => !team.checkedInAt).length : 0;
  const issue = !robin && groups.length < 2 ? "Create a second group before generating matches."
    : stageProblem(groups, ids, minimum, missing);
  const knockout = !robin && (stage.matches === 0 || stage.brackets.length > 0);
  const expected = fixtureCount(groups, knockout);
  const complete = stage.matches > 0 && stage.finished === stage.matches && stage.matches === fixtureCount(saved, knockout)
    && stage.groups.every((group) => group.hasMatches) && (robin || stage.groups.length >= 2);
  return { complete, expected, issue, knockout };
}

function fixtureActionLabel(busy: boolean, partial: boolean, knockout: boolean) {
  if (busy) return "Saving…";
  if (partial) return "Generate missing matches";
  return knockout ? "Generate group brackets" : "Generate schedule";
}

function fixtureLabels(knockout: boolean) {
  if (knockout) {
    return {
      refresh: "Refresh brackets", reset: "Reset group brackets", title: "Clear the unplayed group brackets?",
      confirm: "Clear brackets", replacement: "new brackets"
    };
  }
  return {
    refresh: "Refresh standings", reset: "Reset schedule", title: "Clear the unplayed schedule?",
    confirm: "Clear schedule", replacement: "a new schedule"
  };
}

function StageEditor({ approved, children, onChanged, onMatches, onSave, reload, stage, tournament }: Readonly<Props & {
  onSave: (stage: OrganizerGroupsData) => void;
  reload: () => Promise<void>;
  stage: OrganizerGroupsData;
}>) {
  const nextId = useRef(0);
  const [draft, setDraft] = useState<EditableGroup[] | null>(null);
  const [busy, setBusy] = useState(false);
  const [confirmClear, setConfirmClear] = useState(false);
  const [error, setError] = useOrganizerFeedback();
  const [notice, setNotice] = useOrganizerFeedback("success");
  const plan = groupAssignments(approved, tournament, stage, draft);
  const { assigned, canEdit, editable, groups, ids, partial, robin, saved, teamNames, teams, waiting } = plan;
  const { complete, expected, issue, knockout } = groupProgress(approved, tournament, stage, plan);
  const labels = fixtureLabels(knockout);
  const rounds = teams.length % 2 ? teams.length : teams.length - 1;
  const qualifiers = robin ? 1 : 2;
  const generateLabel = fixtureActionLabel(busy, partial, knockout);
  const maxGroups = Math.min(64, Math.max(2, Math.floor(tournament.maxTeams / 2)));

  function edit(next: EditableGroup[]) {
    setDraft(next);
    setNotice(null);
    setError(null);
  }

  async function save(generateMatches: boolean, clear = false) {
    if (busy) return;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const updated = await saveGroupStage(tournament.id, {
        expectedRevision: stage.revision,
        generateMatches,
        groups: (clear ? saved : groups).map(({ name, teamIds }) => ({ name, teamIds })),
        replaceFixtures: clear
      });
      onSave(updated);
      setDraft(null);
      setNotice(groupSaveMessage(clear, generateMatches, tournament.status === "live"));
      onChanged();
    } catch (error_) {
      setError(apiProblem(error_, "The group stage couldn't be saved.").message);
    } finally {
      setConfirmClear(false);
      setBusy(false);
    }
  }

  function nextKey() {
    nextId.current += 1;
    return `draft-${nextId.current}`;
  }

  function spread(count: number) {
    const distributed = distributeTeams(ids, count, groups.map((group) => group.name));
    edit(distributed.map((group, i) => ({ ...group, key: groups[i]?.key ?? nextKey() })));
  }

  function picker(teamId: string, index: number) {
    return (
      <li key={teamId}>
        <span className="org-group-team" title={teamNames.get(teamId)}>
          <TournamentTeamLink teamId={teamId}>{teamNames.get(teamId)}</TournamentTeamLink>
        </span>
        {partial && stage.groups[index]?.hasMatches ? null : (
          <select
            className="ui-input"
            aria-label={`Group for ${teamNames.get(teamId)}`}
            onChange={(event) => edit(moveTeam(groups, teamId, Number(event.target.value)))}
            value={index}
          >
            <option value={-1}>Unassigned</option>
            {groups.map((group, i) => (
              <option key={group.key} value={i} disabled={partial && stage.groups[i]?.hasMatches}>
                {group.name || groupName(i)}
              </option>
            ))}
          </select>
        )}
      </li>
    );
  }

  return (
    <div className="ui-stack org-stack-lg">
      <section className="ui-section">
        <div className="ui-section-head">
          <h2 className="ui-section-title">{robin ? "Round robin" : "Group stage"}</h2>
        </div>
        <p className="ui-muted">
          {formatDescription(robin, knockout)}
          {stage.matches > 0 ? ` ${stage.finished} of ${stage.matches} matches completed.` : null}
        </p>

        {notice && <output className="ui-alert ui-alert-success">{notice}</output>}
        {error && (
          <p role="alert" className="ui-alert ui-alert-error">
            {error}{" "}
            <button className="ui-button ui-button-quiet ui-button-sm" type="button" onClick={() => {
              setDraft(null);
              setError(null);
              void reload();
            }}>Reload saved groups</button>
          </p>
        )}
        {editable && (
          <fieldset className="org-fieldset" disabled={busy}>
            {!robin && (
              <>
                <div className="ui-row org-stage-tools">
                  {!partial && (
                    <>
                      <label className="ui-row">
                        <span>Groups</span>
                        <select
                          className="ui-input"
                          aria-label="Number of groups for automatic distribution"
                          value={groups.length}
                          onChange={(event) => spread(Number(event.target.value))}
                        >
                          {groups.length === 1 && <option value={1} disabled>1</option>}
                          {Array.from({ length: Math.max(groups.length, maxGroups) - 1 }, (_, i) => i + 2).map((size) =>
                            <option key={size} value={size}>{size}</option>)}
                        </select>
                      </label>
                      <button className="ui-button ui-button-ghost ui-button-sm" onClick={() => spread(groups.length)} type="button">
                        Auto-assign all
                      </button>
                    </>
                  )}
                  <button type="button" className="ui-button ui-button-ghost ui-button-sm" disabled={groups.length >= maxGroups}
                    onClick={() => edit([...groups, { key: nextKey(), name: groupName(groups.length), teamIds: [] }])}>
                    Add empty group
                  </button>
                  {waiting.length > 0 && (
                    <button className="ui-button ui-button-ghost ui-button-sm" type="button" onClick={() =>
                      edit(fillGroups(groups, waiting.map((team) => team.teamId), stage.groups.map((group) => partial && group.hasMatches)))}>
                      Assign remaining ({waiting.length})
                    </button>
                  )}
                  {draft && <button className="ui-button ui-button-quiet ui-button-sm" type="button"
                    onClick={() => { setDraft(null); setError(null); }}>Discard edits</button>}
                </div>
                <span className="ui-field-hint">
                  {partial ? "Scheduled groups are locked. Complete the remaining groups below."
                    : "Changing the group count redistributes all approved teams. Use the menu beside a team to move it."}
                </span>
                <div className="org-groups">
                  {waiting.length > 0 && (
                    <article className="ui-card ui-card-flush">
                      <h3 className="org-group-head org-group-name">Unassigned · {waiting.length}</h3>
                      <ul className="org-group-teams">{waiting.map((team) => picker(team.teamId, -1))}</ul>
                    </article>
                  )}
                  {groups.map((group, i) => (
                    <article className="ui-card ui-card-flush" key={group.key}>
                      <div className="org-group-head">
                        <input
                          className="ui-input"
                          aria-label={`Name of group ${i + 1}`}
                          value={group.name}
                          maxLength={80}
                          disabled={partial && stage.groups[i]?.hasMatches}
                          onChange={(event) => edit(groups.map((item, index) =>
                            index === i ? { ...item, name: event.target.value } : item))}
                        />
                        <span className="ui-muted">{group.teamIds.length}</span>
                        {!partial && groups.length > 2 && (
                          <button
                            aria-label={`Remove ${group.name} and unassign its teams`}
                            className="ui-button ui-button-quiet ui-button-sm org-danger-text"
                            onClick={() => edit(groups.filter((_, index) => index !== i))}
                            type="button"
                          >Remove</button>
                        )}
                      </div>
                      <ul className="org-group-teams">
                        {group.teamIds.map((id) => picker(id, i))}
                        {!group.teamIds.length && <li className="ui-muted">Move a team here or use auto-assign.</li>}
                      </ul>
                    </article>
                  ))}
                </div>
              </>
            )}
            <p className="ui-muted">
              {assigned.size} of {teams.length} approved teams · {expected} matches · BO{tournament.settings.bestOf}
              {robin && teams.length >= 2 ? ` · ${rounds} rounds` : ""}
              {robin && teams.length % 2 === 1 ? " · One team rests each round" : ""}
            </p>
            {issue && <output className="ui-alert">{issue}</output>}
            <div className="ui-row org-stage-tools">
              {!robin && !partial && (
                <button className="ui-button ui-button-ghost" disabled={groups.length < 2} onClick={() => void save(false)} type="button">
                  Save groups
                </button>
              )}
              <button type="button" className="ui-button ui-button-primary" disabled={Boolean(issue)}
                onClick={() => void save(true)}>
                {generateLabel}
              </button>
              {draft && <span className="ui-muted">Unsaved changes</span>}
            </div>
          </fieldset>
        )}
        {(stage.matches > 0 || !canEdit) && (
          <>
            {complete && robin && tournament.status === "live" && (
              <p className="ui-alert">All results are in. Review the standings and select Finish tournament.</p>
            )}
            {knockout ? <GroupBrackets stage={stage} onMatches={onMatches} /> : <StandingsView
              advanceCount={complete ? qualifiers : 0}
              groups={stage.groups.map((group) => ({
                groupName: group.name, groupId: group.id, displayOrder: group.sortOrder,
                tournamentId: group.tournamentId, format: "round_robin", teams: [], stageName: "Group stage"
              }))}
              standings={stage.standings}
            />}
            <div className="ui-row org-stage-tools">
              <button className="ui-button ui-button-quiet ui-button-sm" onClick={() => void reload()} type="button">
                {labels.refresh}
              </button>
              {stage.matches > 0 && canEdit && !stage.locked && (
                <button type="button" className="ui-button ui-button-ghost ui-button-sm org-danger-text" disabled={busy} onClick={() => setConfirmClear(true)}>
                  {labels.reset}
                </button>
              )}
            </div>
          </>
        )}
      </section>

      {complete || stage.playoffs ? children(() => void reload()) : null}

      {confirmClear && (
        <ConfirmDialog
          title={labels.title}
          confirmLabel={labels.confirm}
          danger
          isWorking={busy}
          onCancel={() => setConfirmClear(false)}
          onConfirm={() => void save(false, true)}
        >
          <p className="ui-muted">
            Your groups will be kept. All {stage.matches} fixtures and individual series settings will be removed.
            You can move teams and generate {labels.replacement}.
          </p>
        </ConfirmDialog>
      )}
    </div>
  );
}

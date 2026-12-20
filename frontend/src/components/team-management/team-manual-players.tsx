"use client";

import { UserPlus } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import type { SubmitEvent } from "react";

import { roleLabel, roleOptions } from "@/components/team-management/team-shared";
import { initials } from "@/components/ui/ui";
import {
  createTeamManualPlayer,
  deleteTeamManualPlayer,
  updateTeamManualPlayer,
  type TeamManualPlayer
} from "@/lib/team-data";
import {
  EMPTY_MANUAL_PLAYER,
  MANUAL_PLAYER_NAME_MAX,
  MANUAL_PLAYER_NICKNAME_MAX,
  MANUAL_PLAYER_NOTE_MAX,
  manualPlayerInputFrom,
  manualPlayerPatch,
  validateManualPlayer,
  type ManualPlayerErrors,
  type ManualPlayerInput
} from "@/lib/team-manual-players";

/** Runs one mutation through the page (one at a time, reload after); resolves to whether it succeeded. */
type RunMutation = (action: () => Promise<unknown>, success: string, fallback: string) => Promise<boolean>;

/**
 * Roster rows for players without an account, and for the captain the forms to add, edit and remove them
 * (39. Team management UI). Only one row is edited or confirmed at a time.
 */
export function TeamManualPlayerRows({
  canManage,
  isMutating,
  players,
  rosterFull,
  run,
  teamId
}: Readonly<{
  canManage: boolean;
  isMutating: boolean;
  players: TeamManualPlayer[];
  rosterFull: boolean;
  run: RunMutation;
  teamId: string;
}>) {
  const [editingId, setEditingId] = useState<string | null>(null);
  const [confirmDeleteId, setConfirmDeleteId] = useState<string | null>(null);
  const [adding, setAdding] = useState(false);

  function startEdit(id: string) {
    setConfirmDeleteId(null);
    setAdding(false);
    setEditingId(id);
  }

  return (
    <>
      {players.map((player) => {
        const name = player.nickname ?? player.displayName;

        if (canManage && editingId === player.id) {
          return (
            <li className="mt-row mt-row-form" key={player.id}>
              <ManualPlayerForm
                initial={manualPlayerInputFrom(player)}
                isMutating={isMutating}
                label={`Edit ${name}`}
                onCancel={() => setEditingId(null)}
                onSubmit={async (input) => {
                  const patch = manualPlayerPatch(player, input);
                  if (Object.keys(patch).length === 0) {
                    setEditingId(null);
                    return;
                  }
                  if (await run(() => updateTeamManualPlayer(teamId, player.id, patch), `${input.displayName.trim()} saved.`, "The player couldn't be saved.")) {
                    setEditingId(null);
                  }
                }}
                submitLabel="Save"
              />
            </li>
          );
        }

        if (canManage && confirmDeleteId === player.id) {
          return (
            <li className="mt-row mt-row-confirm" key={player.id}>
              <span>Remove <strong>{name}</strong> from the roster?</span>
              <div className="ui-row">
                <button className="ui-button ui-button-quiet ui-button-sm" onClick={() => setConfirmDeleteId(null)} type="button">
                  Cancel
                </button>
                <button
                  className="ui-button ui-button-danger ui-button-sm"
                  disabled={isMutating}
                  onClick={() =>
                    void run(() => deleteTeamManualPlayer(teamId, player.id), `${name} was removed from the roster.`, "The player couldn't be removed.").then(
                      (ok) => ok && setConfirmDeleteId(null)
                    )
                  }
                  type="button"
                >
                  Remove
                </button>
              </div>
            </li>
          );
        }

        return (
          <li className="mt-row" data-testid="manual-player-row" key={player.id}>
            <span aria-hidden="true" className="ui-avatar">{initials(player.displayName)}</span>
            <div className="mt-row-main">
              <span className="mt-name">{name}</span>
              <span className="ui-muted mt-sub">
                {[player.nickname ? player.displayName : null, "No account", player.role ? roleLabel(player.role) : "Position needed", player.note].filter(Boolean).join(" · ")}
              </span>
            </div>
            <div className="mt-row-role">
              {canManage ? (
                <button
                  aria-label={`Edit ${name}`}
                  className="ui-button ui-button-quiet ui-button-sm"
                  disabled={isMutating}
                  onClick={() => startEdit(player.id)}
                  type="button"
                >
                  Edit
                </button>
              ) : null}
            </div>
            <div className="mt-row-actions">
              {canManage ? (
                <button
                  aria-label={`Remove ${name} from the roster`}
                  className="ui-button ui-button-quiet ui-button-sm mt-kick"
                  disabled={isMutating}
                  onClick={() => {
                    setEditingId(null);
                    setConfirmDeleteId(player.id);
                  }}
                  type="button"
                >
                  Remove
                </button>
              ) : null}
            </div>
          </li>
        );
      })}

      {canManage && adding ? (
        <li className="mt-row mt-row-form">
          <ManualPlayerForm
            initial={EMPTY_MANUAL_PLAYER}
            isMutating={isMutating}
            label="Add a player without an account"
            onCancel={() => setAdding(false)}
            onSubmit={async (input) => {
              if (await run(() => createTeamManualPlayer(teamId, input), `${input.displayName.trim()} added to the roster.`, "The player couldn't be added.")) {
                setAdding(false);
              }
            }}
            submitLabel="Add player"
          />
        </li>
      ) : null}

      {canManage && !adding ? (
        <li className="mt-row mt-manual-add">
          <button
            className="ui-button ui-button-quiet ui-button-sm"
            disabled={isMutating || rosterFull}
            onClick={() => {
              setEditingId(null);
              setConfirmDeleteId(null);
              setAdding(true);
            }}
            type="button"
          >
            <UserPlus aria-hidden="true" size={14} />
            Add player without an account
          </button>
          <span className="ui-muted mt-sub">
            {rosterFull ? "The roster is full." : "For someone who plays with you but hasn't signed up."}
          </span>
        </li>
      ) : null}
    </>
  );
}

function ManualPlayerForm({
  initial,
  isMutating,
  label,
  onCancel,
  onSubmit,
  submitLabel
}: Readonly<{
  initial: ManualPlayerInput;
  isMutating: boolean;
  label: string;
  onCancel: () => void;
  onSubmit: (input: ManualPlayerInput) => Promise<void>;
  submitLabel: string;
}>) {
  const [input, setInput] = useState(initial);
  const [errors, setErrors] = useState<ManualPlayerErrors>({});
  const nameRef = useRef<HTMLInputElement>(null);

  // The form opens in place of a row or under the roster; put the cursor in it, as the button that opened it is gone.
  useEffect(() => {
    nameRef.current?.focus();
  }, []);

  function setField(field: keyof ManualPlayerInput, value: string) {
    setInput((current) => ({ ...current, [field]: value }));
    setErrors((current) => ({ ...current, [field]: undefined }));
  }

  async function submit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    const found = validateManualPlayer(input);
    setErrors(found);
    if (Object.keys(found).length === 0) {
      await onSubmit(input);
    }
  }

  return (
    <form aria-label={label} className="mt-manual-form" noValidate onSubmit={submit}>
      <div className="mt-form-pair">
        <label className="ui-field">
          <span>Name</span>
          <input
            aria-invalid={Boolean(errors.displayName)}
            className="ui-input"
            disabled={isMutating}
            maxLength={MANUAL_PLAYER_NAME_MAX}
            onChange={(event) => setField("displayName", event.target.value)}
            ref={nameRef}
            value={input.displayName}
          />
          {errors.displayName ? <span className="mt-field-error">{errors.displayName}</span> : null}
        </label>
        <label className="ui-field">
          <span>Nickname</span>
          <input
            aria-invalid={Boolean(errors.nickname)}
            className="ui-input"
            disabled={isMutating}
            maxLength={MANUAL_PLAYER_NICKNAME_MAX}
            onChange={(event) => setField("nickname", event.target.value)}
            placeholder="Optional"
            value={input.nickname}
          />
          {errors.nickname ? <span className="mt-field-error">{errors.nickname}</span> : null}
        </label>
      </div>
      <label className="ui-field">
        <span>Position</span>
        <select className="ui-input" value={input.role ?? ""} disabled={isMutating}
          onChange={(event) => setField("role", event.target.value)}>
          <option value="" disabled>Choose position</option>
          {roleOptions.map(({ value, label }) => <option key={value} value={value}>{label}</option>)}
        </select>
      </label>
      <label className="ui-field">
        <span>Note</span>
        <input
          aria-invalid={Boolean(errors.note)}
          className="ui-input"
          disabled={isMutating}
          maxLength={MANUAL_PLAYER_NOTE_MAX}
          onChange={(event) => setField("note", event.target.value)}
          placeholder="Optional, for example: subs on weekends"
          value={input.note}
        />
        {errors.note ? <span className="mt-field-error">{errors.note}</span> : null}
      </label>
      <div className="ui-row">
        <button className="ui-button ui-button-primary ui-button-sm" disabled={isMutating} type="submit">
          {isMutating ? "Saving…" : submitLabel}
        </button>
        <button className="ui-button ui-button-quiet ui-button-sm" disabled={isMutating} onClick={onCancel} type="button">
          Cancel
        </button>
      </div>
    </form>
  );
}

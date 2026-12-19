"use client";

import type { FormEvent, ReactNode } from "react";

import { fieldError, formatOptions, openDateTimePicker, type TournamentFormState } from "@/components/organizer/organizer-shared";
import type { ApiFieldError } from "@/lib/api";
import type { OrganizerTournamentFormat } from "@/lib/organizer-tournament-data";
import { scheduleIssue } from "@/lib/tournament-operations";
import { classNames } from "@/lib/utils";

type Change = <K extends keyof TournamentFormState>(key: K, value: TournamentFormState[K]) => void;

/** Create/edit form: Basics, Schedule, Details, with rarely-changed options folded away. */
export function OrganizerForm({
  actions,
  approvedTeams = 0,
  disabled = false,
  errors,
  form,
  onChange,
  onSubmit
}: {
  actions: ReactNode;
  approvedTeams?: number;
  disabled?: boolean;
  errors: ApiFieldError[];
  form: TournamentFormState;
  onChange: Change;
  onSubmit: () => void;
}) {
  const scheduleProblem = scheduleIssue(form);
  const minimumCapacity = Math.max(form.format === "groups_playoff" ? 4 : 2, approvedTeams);
  const formatHint = {
    round_robin: "Every team plays every opponent once. The standings decide the winner.",
    groups_playoff: "Create at least two groups. The top two in each advance to single elimination.",
    best_of_three_playoff: "Start directly in the knockout stage. Best of 3 is selected by default.",
    single_elimination: "One loss eliminates a team. Top seeds advance automatically when needed."
  }[form.format];

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!scheduleProblem) onSubmit();
  }

  const unmatched = errors.filter(
    (error) => !error.field || !Object.keys(form).some((key) => error.field === key || error.field?.endsWith(`.${key}`))
  );

  return (
    <form className="org-form" onSubmit={submit}>
      <fieldset className="org-fieldset" disabled={disabled}>
        <legend className="ui-section-title">Basics</legend>
        <div className="ui-form-grid">
          <Field className="ui-field-wide" error={fieldError(errors, "title")} label="Name">
            <input
              className="ui-input"
              maxLength={120}
              onChange={(event) => onChange("title", event.target.value)}
              placeholder="Spring Cup 2027"
              required
              value={form.title}
            />
          </Field>
          <Field error={fieldError(errors, "format")} hint={formatHint} label="Format">
            <select
              className="ui-input"
              onChange={(event) => {
                const format = event.target.value as OrganizerTournamentFormat;
                onChange("format", format);
                if (format === "best_of_three_playoff") onChange("bestOf", "3");
                if (format === "groups_playoff" && Number(form.maxTeams) < 4) onChange("maxTeams", "4");
                if (format === "groups_playoff" && Number(form.minTeams) < 4) onChange("minTeams", "4");
              }}
              value={form.format}
            >
              {formatOptions.map((option) => (
                <option key={option.value} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
          </Field>
          <Field error={fieldError(errors, "bestOf")} hint="You can change individual series in Matches." label="Default series">
            <select className="ui-input" onChange={(event) => onChange("bestOf", event.target.value)} value={form.bestOf}>
              <option value="1">Best of 1</option>
              <option value="3">Best of 3</option>
              <option value="5">Best of 5</option>
            </select>
          </Field>
          <Field
            error={fieldError(errors, "maxTeams")}
            hint={approvedTeams > 0 ? `${approvedTeams} approved · ${minimumCapacity} to 128` : `${minimumCapacity} to 128`}
            label="Max teams"
          >
            <input
              className="ui-input"
              max={128}
              min={minimumCapacity}
              onChange={(event) => onChange("maxTeams", event.target.value)}
              onFocus={(event) => event.currentTarget.select()}
              required
              type="number"
              value={form.maxTeams}
            />
          </Field>
          <Field error={fieldError(errors, "teamSize")} label="Players per team">
            <select className="ui-input" onChange={(event) => onChange("teamSize", event.target.value)} value={form.teamSize}>
              <option value="1">1 player</option>
              <option value="3">3 players</option>
              <option value="5">5 players</option>
            </select>
          </Field>
        </div>
      </fieldset>

      <fieldset className="org-fieldset" disabled={disabled}>
        <legend className="ui-section-title">Schedule</legend>
        <span className="ui-field-hint">Enter dates and times in your device’s local time.</span>
        {scheduleProblem ? <p className="ui-alert ui-alert-error" role="alert">{scheduleProblem}</p> : null}
        <div className="ui-form-grid">
          <Field error={fieldError(errors, "startsAt")} label="Starts">
            <input
              className="ui-input"
              onChange={(event) => onChange("startsAt", event.target.value)}
              required
              onClick={openDateTimePicker}
              type="datetime-local"
              value={form.startsAt}
            />
          </Field>
          <Field error={fieldError(errors, "endsAt")} label="Ends (optional)">
            <input
              className="ui-input"
              onChange={(event) => onChange("endsAt", event.target.value)}
              onClick={openDateTimePicker}
              type="datetime-local"
              min={form.startsAt || undefined}
              value={form.endsAt}
            />
          </Field>
          <Field error={fieldError(errors, "registrationOpensAt")} label="Registration opens">
            <input
              className="ui-input"
              onChange={(event) => onChange("registrationOpensAt", event.target.value)}
              onClick={openDateTimePicker}
              type="datetime-local"
              value={form.registrationOpensAt}
            />
          </Field>
          <Field error={fieldError(errors, "registrationClosesAt")} label="Registration closes">
            <input
              className="ui-input"
              onChange={(event) => onChange("registrationClosesAt", event.target.value)}
              onClick={openDateTimePicker}
              type="datetime-local"
              min={form.registrationOpensAt || undefined}
              max={form.startsAt || undefined}
              value={form.registrationClosesAt}
            />
          </Field>
          <label className="org-check ui-field-wide">
            <input
              checked={form.checkInEnabled}
              onChange={(event) => onChange("checkInEnabled", event.target.checked)}
              type="checkbox"
            />
            <span>Require the organizer to confirm team attendance before the start</span>
          </label>
          {form.checkInEnabled ? (
            <>
              <p className="ui-section-desc ui-field-wide">
                During check-in, open Registrations and confirm each team once you see they are present.
              </p>
              <Field error={fieldError(errors, "checkInOpensAt")} label="Check-in opens">
                <input
                  className="ui-input"
                  onChange={(event) => onChange("checkInOpensAt", event.target.value)}
                  onClick={openDateTimePicker}
                  type="datetime-local"
                  min={form.registrationClosesAt || undefined}
                  required
                  value={form.checkInOpensAt}
                />
              </Field>
              <Field error={fieldError(errors, "checkInClosesAt")} label="Check-in closes">
                <input
                  className="ui-input"
                  onChange={(event) => onChange("checkInClosesAt", event.target.value)}
                  onClick={openDateTimePicker}
                  type="datetime-local"
                  min={form.checkInOpensAt || undefined}
                  max={form.startsAt || undefined}
                  required
                  value={form.checkInClosesAt}
                />
              </Field>
            </>
          ) : null}
        </div>
      </fieldset>

      <fieldset className="org-fieldset" disabled={disabled}>
        <legend className="ui-section-title">Details</legend>
        <div className="ui-form-grid">
          <Field className="ui-field-wide" error={fieldError(errors, "description")} label="Description">
            <textarea
              className="ui-input"
              onChange={(event) => onChange("description", event.target.value)}
              placeholder="What players should know at a glance"
              rows={3}
              value={form.description}
            />
          </Field>
          <Field className="ui-field-wide" error={fieldError(errors, "rules")} label="Rules">
            <textarea
              className="ui-input"
              onChange={(event) => onChange("rules", event.target.value)}
              placeholder="Pauses, remakes, stand-ins…"
              rows={4}
              value={form.rules}
            />
          </Field>
          <Field error={fieldError(errors, "prizePool")} label="Prize (optional)">
            <input
              className="ui-input"
              onChange={(event) => onChange("prizePool", event.target.value)}
              placeholder="€500"
              value={form.prizePool}
            />
          </Field>
        </div>
      </fieldset>

      <details className="org-more">
        <summary>More options</summary>
        <fieldset className="org-fieldset" disabled={disabled}>
          <div className="ui-form-grid">
            <Field error={fieldError(errors, "slug")} hint="Leave empty to generate it from the name." label="URL slug">
              <input
                className="ui-input"
                onChange={(event) => onChange("slug", event.target.value)}
                pattern="[a-z0-9]+(-[a-z0-9]+)*"
                placeholder="spring-cup-2027"
                value={form.slug}
              />
            </Field>
            <Field error={fieldError(errors, "timezone")} label="Timezone">
              <input className="ui-input" onChange={(event) => onChange("timezone", event.target.value)} value={form.timezone} />
            </Field>
            <Field error={fieldError(errors, "minTeams")} label="Minimum teams">
              <input
                className="ui-input"
                min={form.format === "groups_playoff" ? 4 : 2}
                max={form.maxTeams || 128}
                onChange={(event) => onChange("minTeams", event.target.value)}
                onFocus={(event) => event.currentTarget.select()}
                type="number"
                value={form.minTeams}
              />
            </Field>
            <label className="org-check">
              <input
                checked={form.allowSubstitutes}
                onChange={(event) => onChange("allowSubstitutes", event.target.checked)}
                type="checkbox"
              />
              <span>Allow substitutes</span>
            </label>
          </div>
        </fieldset>
      </details>

      {unmatched.length > 0 ? (
        <ul className="ui-alert ui-alert-error org-error-list" role="alert">
          {unmatched.map((error, index) => (
            <li key={`${error.field ?? "request"}-${index}`}>{error.message ?? "Invalid value."}</li>
          ))}
        </ul>
      ) : null}

      <div className="ui-row">{actions}</div>
    </form>
  );
}

function Field({
  children,
  className,
  error,
  hint,
  label
}: {
  children: ReactNode;
  className?: string;
  error: string | null;
  hint?: string;
  label: string;
}) {
  return (
    <label className={classNames("ui-field", className)}>
      <span>{label}</span>
      {children}
      {error ? <span className="org-field-error">{error}</span> : hint ? <span className="ui-field-hint">{hint}</span> : null}
    </label>
  );
}

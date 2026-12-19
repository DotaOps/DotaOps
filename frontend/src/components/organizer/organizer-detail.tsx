"use client";

import { ArrowLeft } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useRef, useState } from "react";
import type { MouseEvent } from "react";

import { AssignedTournamentAnalytics } from "@/components/analytics/staff/staff-analytics";
import { OrganizerBracket } from "@/components/organizer/organizer-bracket";
import { OrganizerForm } from "@/components/organizer/organizer-form";
import { OrganizerMatches } from "@/components/organizer/organizer-matches";
import { OrganizerRegistrations, type ReviewAction } from "@/components/organizer/organizer-registrations";
import { OrganizerStaff } from "@/components/organizer/organizer-staff";
import { OrganizerTournamentImage } from "@/components/organizer/organizer-tournament-image";
import {
  apiProblem,
  canArchive,
  canPublish,
  formFromTournament,
  formatLabel,
  formatWhen,
  payloadFromForm,
  tournamentStatusPill,
  tournamentStatusText,
  useOrganizerTimeZone,
  type ApiProblem,
  type DetailTab,
  type TournamentFormState
} from "@/components/organizer/organizer-shared";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";
import { useTournamentLiveRefresh } from "@/hooks/use-tournament-live-refresh";
import { isStaleState } from "@/lib/api";
import {
  archiveOrganizerTournament,
  canManageOrganizerTournament,
  deleteOrganizerTournament,
  finishOrganizerTournament,
  getOrganizerTournament,
  publishOrganizerTournament,
  removeOrganizerTournamentImage,
  resetOrganizerTournament,
  startOrganizerTournament,
  updateOrganizerTournament,
  uploadOrganizerTournamentImage,
  type OrganizerTournament
} from "@/lib/organizer-tournament-data";
import {
  checkInTournamentRegistration,
  listOrganizerTournamentRegistrations,
  reviewTournamentRegistration,
  type TournamentRegistration
} from "@/lib/tournament-registration-data";
import { refreshUnreadCount } from "@/lib/notification-unread";
import { acceptsRegistrationChanges, organizerCheckInPhase } from "@/lib/tournament-phase";
import { classNames } from "@/lib/utils";

const reviewNotice: Record<ReviewAction, string> = {
  approve: "approved",
  "check-in": "checked in",
  reject: "rejected",
  waitlist: "waitlisted"
};

const lifecycleActions = {
  archive: {
    action: archiveOrganizerTournament,
    description: "It's hidden from active lists and can no longer be edited or published.",
    label: "Archive",
    success: "Archived."
  },
  finish: {
    action: finishOrganizerTournament,
    description: "The tournament is marked finished and match results are closed for editing.",
    label: "Finish tournament",
    success: "The tournament is finished."
  },
  publish: {
    action: publishOrganizerTournament,
    description: "It becomes visible on the Tournaments page.",
    label: "Publish",
    success: "Published. Teams can now find it."
  },
  start: {
    action: startOrganizerTournament,
    description: "The tournament goes live and team registration, reviews, and check-in close.",
    label: "Start tournament",
    success: "The tournament is live."
  }
};

/** One tournament: header with the next lifecycle step, then Registrations, Bracket, Matches and Settings. */
export function OrganizerDetail({
  isAdmin,
  onBack,
  onDeleted,
  onListChanged,
  onTabChange,
  tab,
  tournament: initialTournament
}: {
  isAdmin: boolean;
  onBack: (event: MouseEvent<HTMLAnchorElement>) => void;
  onDeleted: () => void;
  onListChanged: () => void;
  onTabChange: (tab: DetailTab) => void;
  tab: DetailTab | null;
  tournament: OrganizerTournament;
}) {
  const router = useRouter();
  const timeZone = useOrganizerTimeZone();
  const [tournament, setTournament] = useState(initialTournament);
  const [registrations, setRegistrations] = useState<TournamentRegistration[] | null>(null);
  const [problem, setProblem] = useState<ApiProblem | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [isMutating, setIsMutating] = useState(false);
  const [confirm, setConfirm] = useState<keyof typeof lifecycleActions | null>(null);
  const [selectedMatch, setSelectedMatch] = useState<string | null>(null);
  const [resetVersion, setResetVersion] = useState<string | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [deleteError, setDeleteError] = useState<string | null>(null);
  const [rejecting, setRejecting] = useState<TournamentRegistration | null>(null);
  const [referenceTime, setReferenceTime] = useState(0);
  const loadVersion = useRef(0);

  const reload = useCallback(async () => {
    const version = ++loadVersion.current;
    const nextTournament = await getOrganizerTournament(initialTournament.id);
    const nextRegistrations = canManageOrganizerTournament(nextTournament)
      ? await listOrganizerTournamentRegistrations(initialTournament.id) : [];
    if (version !== loadVersion.current) return;
    setTournament(canManageOrganizerTournament(nextTournament) ? {
      ...nextTournament,
      registrationsCount: nextRegistrations.filter((team) => team.status === "approved").length
    } : nextTournament);
    setRegistrations(nextRegistrations);
    setReferenceTime(Date.now());
  }, [initialTournament.id]);

  useEffect(() => {
    Promise.resolve()
      .then(reload)
      .catch((caught: unknown) => setProblem(apiProblem(caught, "This tournament couldn't be loaded.")));
  }, [reload]);

  useTournamentLiveRefresh({
    enabled: tournament.status !== "archived",
    hiddenIntervalMs: 60_000,
    intervalMs: 15_000,
    label: "organizer tournament detail",
    onRefresh: reload
  });

  const pending = (registrations ?? []).filter((registration) => registration.status === "pending").length;
  const approved = (registrations ?? []).filter((registration) => registration.status === "approved");
  const checkInPhase = organizerCheckInPhase(referenceTime, tournament);
  const missingCheckIns = tournament.settings.checkInEnabled ? approved.filter((team) => !team.checkedInAt).length : 0;
  const remainingTeams = `${missingCheckIns} ${missingCheckIns === 1 ? "team" : "teams"}`;
  const minimum = Math.max(tournament.settings.minTeams, tournament.format === "groups_playoff" ? 4 : 2);
  const belowMinimum = approved.length < minimum;
  const beforeStart = Boolean(tournament.startsAt && Date.parse(tournament.startsAt) > referenceTime);
  const startBlocked = beforeStart || belowMinimum || missingCheckIns > 0;
  const canManage = canManageOrganizerTournament(tournament);
  const canOfficiate = canManage || tournament.viewerRole === "referee";
  const canViewAnalytics = isAdmin || tournament.viewerRole === "analyst";
  const matchTab: DetailTab = canOfficiate ? "matches" : "analytics";
  const defaultTab: DetailTab = canManage && tournament.status === "finished" ? "bracket"
    : canManage && tournament.status !== "live" ? "registrations" : matchTab;
  const confirmedAction = confirm ? lifecycleActions[confirm] : null;

  async function resetTournament() {
    if (isMutating || !resetVersion) return;
    setIsMutating(true);
    setProblem(null);
    setNotice(null);
    try {
      const updated = await resetOrganizerTournament(tournament.id, resetVersion);
      // Ignore any detail refresh that began before the reset completed.
      loadVersion.current++;
      setTournament(updated);
      setSelectedMatch(null);
      onTabChange("registrations");
      setNotice("Tournament reset. Approvals and attendance are saved. You can now create a new schedule.");
      onListChanged();
      router.refresh();
      void refreshUnreadCount(true);
    } catch (caught) {
      setProblem(apiProblem(caught, "The tournament couldn't be reset."));
      if (isStaleState(caught)) void reload();
    } finally {
      setResetVersion(null);
      setIsMutating(false);
      window.scrollTo({ top: 0 });
    }
  }

  async function permanentlyDelete() {
    if (isMutating) return;
    setIsMutating(true);
    setDeleteError(null);
    try {
      await deleteOrganizerTournament(tournament.id);
      loadVersion.current++;
      onDeleted();
      void refreshUnreadCount(true);
    } catch (caught) {
      setDeleteError(apiProblem(caught, "The tournament couldn't be deleted.").message);
      setIsMutating(false);
    }
  }

  async function run(action: () => Promise<unknown>, success: string, fallback: string) {
    if (isMutating) return false;
    setIsMutating(true);
    setProblem(null);
    setNotice(null);

    try {
      await action();
      await reload();
      onListChanged();
      router.refresh();
      setNotice(success);
      return true;
    } catch (caught) {
      setProblem(apiProblem(caught, fallback));
      if (isStaleState(caught)) {
        // Another organizer decided first: show the registration as it is now.
        void reload();
      }
      return false;
    } finally {
      setIsMutating(false);
    }
  }

  function review(registration: TournamentRegistration, action: ReviewAction) {
    if (action === "reject") {
      setRejecting(registration);
      return;
    }
    void submitReview(registration, action);
  }

  function submitReview(registration: TournamentRegistration, action: ReviewAction) {
    return run(
      () =>
        action === "check-in"
          ? checkInTournamentRegistration(tournament.id, registration.id)
          : reviewTournamentRegistration(tournament.id, registration.id, action, {
              expectedAttempt: registration.attempt,
              expectedStatus: registration.status
            }).then(() => refreshUnreadCount(true)),
      `${registration.teamName} ${reviewNotice[action]}.`,
      "That review action didn't go through."
    );
  }

  const when = formatWhen(tournament.startsAt, timeZone);
  const isPublic = tournament.publicVisible && tournament.status !== "draft" && tournament.status !== "archived";
  const facts = [
    formatLabel(tournament.format),
    `Best of ${tournament.settings.bestOf}`,
    when ? `Starts ${when}` : "No start date",
    `${tournament.registrationsCount}/${tournament.maxTeams} approved`,
    isPublic ? "Public" : "Not public"
  ];
  const allTabs: Array<{ badge?: number; id: DetailTab; label: string }> = [
    { badge: pending, id: "registrations", label: "Registrations" },
    { id: "bracket", label: tournament.format === "round_robin" ? "Schedule & standings" : tournament.format === "groups_playoff" ? "Groups & bracket" : "Bracket" },
    { id: "matches", label: "Matches" },
    { id: "analytics", label: "Analytics" },
    { id: "settings", label: "Settings" }
  ];
  const tabs = allTabs.filter((item) => item.id === "analytics" ? canViewAnalytics : canManage || item.id === defaultTab);
  const activeTab = tab && tabs.some((item) => item.id === tab) ? tab : defaultTab;

  return (
    <div className="ui-page ui-page-full org">
      <a className="ui-link org-back" href="/organizator" onClick={onBack}>
        <ArrowLeft aria-hidden="true" size={14} /> All tournaments
      </a>

      <header className="ui-page-header">
        <div>
          <div className="ui-row org-title-row">
            <h1 className="ui-page-title">{tournament.title}</h1>
            <span className={tournamentStatusPill(tournament)}>{tournamentStatusText(tournament)}</span>
          </div>
          <p className="ui-page-subtitle">{facts.join(" · ")}</p>
        </div>
        <div className="ui-row">
          {isPublic && tournament.slug ? (
            <Link className="ui-button ui-button-quiet" href={`/turnirji/${tournament.slug}`}>
              Public page
            </Link>
          ) : null}
          {canManage && canPublish(tournament) ? (
            <button className="ui-button ui-button-primary" disabled={isMutating} onClick={() => setConfirm("publish")} type="button">
              Publish
            </button>
          ) : null}
          {canManage && acceptsRegistrationChanges(tournament.status) ? (
            <button
              className="ui-button ui-button-primary"
              disabled={isMutating || !registrations || startBlocked}
              onClick={() => setConfirm("start")}
              type="button"
            >
              Start tournament
            </button>
          ) : null}
          {canManage && tournament.status === "live" ? (
            <button className="ui-button ui-button-primary" disabled={isMutating} onClick={() => setConfirm("finish")} type="button">
              Finish tournament
            </button>
          ) : null}
        </div>
      </header>

      {tournament.status === "archived" ? (
        <p className="ui-alert">This tournament is archived. It can no longer be edited or published.</p>
      ) : null}
      {canManage && registrations && acceptsRegistrationChanges(tournament.status) && (startBlocked || pending > 0) ? (
        <div className="ui-row ui-muted" aria-label="Start requirements">
          {beforeStart ? <span>Start unlocks at the scheduled time ({when}).</span> : null}
          {belowMinimum ? (
            <span>Approve at least {minimum} teams to start.</span>
          ) : null}
          {missingCheckIns > 0 && checkInPhase === "upcoming" ? (
            <span>Check-in for {remainingTeams} opens {formatWhen(tournament.checkInOpensAt, timeZone)}.</span>
          ) : null}
          {missingCheckIns > 0 && checkInPhase === "open" ? (
            <span>
              Confirm attendance for {remainingTeams} in Registrations.
              {tournament.checkInClosesAt ? ` Check-in closes ${formatWhen(tournament.checkInClosesAt, timeZone)}.` : ""}
            </span>
          ) : null}
          {missingCheckIns > 0 && checkInPhase === "closed" ? (
            <span>Check-in closed with {remainingTeams} unconfirmed. Review no-shows in Registrations.</span>
          ) : null}
          {pending > 0 ? <span>{pending} pending {pending === 1 ? "application" : "applications"}.</span> : null}
        </div>
      ) : null}
      {problem ? <p className="ui-alert ui-alert-error" role="alert">{problem.message}</p> : null}
      {notice ? <p className="ui-alert ui-alert-success" role="status">{notice}</p> : null}

      <div aria-label="Tournament sections" className="ui-segmented org-tabs" role="tablist">
        {tabs.map((item) => (
          <button
            aria-selected={activeTab === item.id}
            className={classNames("ui-segment", activeTab === item.id && "is-active")}
            key={item.id}
            onClick={() => { setSelectedMatch(null); onTabChange(item.id); }}
            role="tab"
            type="button"
          >
            {item.label}
            {item.badge ? <span className="org-tab-badge">{item.badge}</span> : null}
          </button>
        ))}
      </div>

      <div role="tabpanel">
        {canManage && activeTab === "registrations" && acceptsRegistrationChanges(tournament.status)
          && !belowMinimum && !missingCheckIns ? (
          <div className="ui-section-head">
            <p className="ui-muted">
              {tournament.format === "round_robin" ? "Ready to schedule every pair of teams."
                : tournament.format === "groups_playoff" ? "Ready to assign the approved teams to groups."
                : "Ready to review seeds and generate the bracket."}
            </p>
            <button type="button" className="ui-button ui-button-ghost ui-button-sm" onClick={() => onTabChange("bracket")}>
              {tournament.format === "round_robin" ? "Review schedule" : tournament.format === "groups_playoff" ? "Review groups" : "Review bracket"}
            </button>
          </div>
        ) : null}
        {canManage && activeTab === "registrations" ? (
          registrations === null ? (
            <span aria-hidden="true" className="ui-bone org-block-bone" />
          ) : (
            <OrganizerRegistrations
              checkInPhase={checkInPhase}
              isMutating={isMutating}
              onReview={review}
              registrations={registrations}
              tournament={tournament}
            />
          )
        ) : null}
        {canManage && activeTab === "bracket" ? (
          registrations ? (
            <OrganizerBracket
              key={`${tournament.format}-${tournament.status}`}
              onChanged={() => void reload().then(() => router.refresh())}
              onMatches={(id) => { setSelectedMatch(id ?? null); onTabChange("matches"); }}
              registrations={registrations}
              tournament={tournament}
            />
          ) : <span aria-hidden="true" className="ui-bone org-block-bone" />
        ) : null}
        {canOfficiate && activeTab === "matches" ? (
          <OrganizerMatches
            key={tournament.status}
            selectedMatch={selectedMatch}
            onShowAll={() => setSelectedMatch(null)}
            onSetup={canManage ? () => onTabChange("bracket") : undefined}
            canImportStandalone={isAdmin}
            onChanged={() => void reload().then(() => router.refresh())}
            tournament={tournament}
          />
        ) : null}
        {canViewAnalytics && activeTab === "analytics" ? <AssignedTournamentAnalytics tournamentId={tournament.id} /> : null}
        {canManage && activeTab === "settings" ? (
          <SettingsTab
            isMutating={isMutating}
            key={tournament.updatedAt ?? tournament.id}
            onArchive={() => setConfirm("archive")}
            onReset={() => setResetVersion(tournament.updatedAt)}
            onDelete={() => { setDeleteError(null); setDeleting(true); }}
            onRemoveImage={() =>
              run(() => removeOrganizerTournamentImage(tournament.id), "Photo removed.", "The photo couldn't be removed.")
            }
            onUploadImage={(file) =>
              run(() => uploadOrganizerTournamentImage(tournament.id, file), "Photo updated.", "The photo couldn't be uploaded.")
            }
            onSave={(form) =>
              run(() => updateOrganizerTournament(tournament.id, payloadFromForm(form)), "Changes saved.", "The changes couldn't be saved.")
            }
            problem={problem}
            tournament={tournament}
          />
        ) : null}
      </div>

      {canManage && resetVersion ? (
        <ConfirmDialog
          cancelLabel="No"
          confirmLabel="Yes, reset tournament"
          danger
          isWorking={isMutating}
          onCancel={() => setResetVersion(null)}
          onConfirm={() => void resetTournament()}
          title="Reset this tournament?"
        >
          <p className="ui-muted">
            <strong>{tournament.title}</strong> will return to Published. All registrations, approvals,
            check-ins, dates and tournament settings will be kept.
          </p>
          <p className="ui-alert">
            All groups, brackets, matches, linked games and results will be permanently removed.
            This cannot be undone.
          </p>
        </ConfirmDialog>
      ) : null}

      {canManage && deleting ? (
        <ConfirmDialog
          cancelLabel="No"
          confirmLabel="Yes"
          danger
          isWorking={isMutating}
          onCancel={() => setDeleting(false)}
          onConfirm={() => void permanentlyDelete()}
          title="Are you sure you want to permanently delete this tournament?"
        >
          <p className="ui-muted">
            <strong>{tournament.title}</strong> and all its registrations, groups, matches and results will be removed.
            This cannot be undone. Teams and player accounts will be kept.
          </p>
          {deleteError ? <p className="ui-alert ui-alert-error" role="alert">{deleteError}</p> : null}
        </ConfirmDialog>
      ) : null}

      {canManage && rejecting ? (
        <ConfirmDialog
          confirmLabel="Reject application"
          danger
          isWorking={isMutating}
          onCancel={() => setRejecting(null)}
          onConfirm={() => void submitReview(rejecting, "reject").then(() => setRejecting(null))}
          title={`Reject ${rejecting.teamName}?`}
        >
          <p className="ui-muted">
            {rejecting.attempt === 1
              ? "You cannot approve this application later. The captain can reapply once while registration is open."
              : "This is the final application. This team will not be able to register again for this tournament."}
          </p>
        </ConfirmDialog>
      ) : null}

      {canManage && confirmedAction ? (
        <ConfirmDialog
          confirmLabel={confirmedAction.label}
          danger={confirm === "archive"}
          isWorking={isMutating}
          onCancel={() => setConfirm(null)}
          onConfirm={() =>
            void run(
              () => confirmedAction.action(tournament.id),
              confirmedAction.success,
              "That tournament action didn't go through."
            ).then(() => setConfirm(null))
          }
          title={`${confirm === "start" ? "Start" : confirm === "finish" ? "Finish" : confirmedAction.label} ${tournament.title}?`}
        >
          <p className="ui-muted">{confirmedAction.description}</p>
          {confirm === "start" && pending > 0 ? (
            <p className="ui-alert">{pending} pending {pending === 1 ? "application will" : "applications will"} be left out.</p>
          ) : null}
        </ConfirmDialog>
      ) : null}
    </div>
  );
}

function SettingsTab({
  isMutating,
  onArchive,
  onDelete,
  onReset,
  onRemoveImage,
  onSave,
  onUploadImage,
  problem,
  tournament
}: {
  isMutating: boolean;
  onArchive: () => void;
  onDelete: () => void;
  onReset: () => void;
  onRemoveImage: () => Promise<boolean>;
  onSave: (form: TournamentFormState) => Promise<boolean>;
  onUploadImage: (file: File) => Promise<boolean>;
  problem: ApiProblem | null;
  tournament: OrganizerTournament;
}) {
  const [initial] = useState(() => formFromTournament(tournament));
  const [form, setForm] = useState(initial);
  const isArchived = tournament.status === "archived";
  const isDirty = JSON.stringify(form) !== JSON.stringify(initial);

  return (
    <div className="ui-stack org-stack-lg">
      <OrganizerTournamentImage
        disabled={isArchived}
        imageUrl={tournament.imageUrl}
        isMutating={isMutating}
        onRemove={onRemoveImage}
        onUpload={onUploadImage}
        title={tournament.title}
      />

      <OrganizerStaff archived={isArchived} tournamentId={tournament.id} />

      <OrganizerForm
        approvedTeams={tournament.registrationsCount}
        actions={
          <>
            <button className="ui-button ui-button-primary" disabled={isMutating || !isDirty || isArchived} type="submit">
              {isMutating ? "Saving…" : "Save changes"}
            </button>
            {isDirty ? (
              <button className="ui-button ui-button-quiet" disabled={isMutating} onClick={() => setForm(initial)} type="button">
                Discard
              </button>
            ) : null}
          </>
        }
        disabled={isArchived}
        errors={problem?.fieldErrors ?? []}
        form={form}
        onChange={(key, value) => setForm((current) => ({ ...current, [key]: value }))}
        onSubmit={() => void onSave(form)}
      />

      {tournament.status === "live" ? (
        <section className="org-danger">
          <div>
            <h2 className="ui-section-title">Start over with the same teams</h2>
            <p className="ui-section-desc">Clear the schedule and results. Keep registrations and check-ins.</p>
          </div>
          <button className="ui-button ui-button-danger" disabled={isMutating || !tournament.updatedAt}
            onClick={onReset} type="button">
            Reset tournament
          </button>
        </section>
      ) : null}

      {canArchive(tournament.status) ? (
        <section className="org-danger">
          <div>
            <h2 className="ui-section-title">Archive tournament</h2>
            <p className="ui-section-desc">Hides it from active lists. Archived tournaments can&apos;t be edited or published again.</p>
          </div>
          <button className="ui-button ui-button-danger" disabled={isMutating} onClick={onArchive} type="button">
            Archive
          </button>
        </section>
      ) : null}

      <section className="org-danger">
        <p className="ui-section-desc">Permanently remove this tournament and all its results.</p>
        <button className="ui-button ui-button-danger" disabled={isMutating} onClick={onDelete} type="button">
          Delete tournament
        </button>
      </section>
    </div>
  );
}

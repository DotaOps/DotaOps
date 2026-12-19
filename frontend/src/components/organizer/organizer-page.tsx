"use client";

import { ArrowLeft } from "lucide-react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";
import type { MouseEvent } from "react";

import { useCurrentUserProfile } from "@/components/current-user-profile-context";
import { OrganizerDetail } from "@/components/organizer/organizer-detail";
import { OrganizerForm } from "@/components/organizer/organizer-form";
import { OrganizerList } from "@/components/organizer/organizer-list";
import {
  apiProblem,
  emptyForm,
  isActiveStatus,
  organizerHref,
  payloadFromForm,
  tabFromParam,
  type ApiProblem,
  type DetailTab
} from "@/components/organizer/organizer-shared";
import { EmptyState, PageHeader } from "@/components/ui/ui";
import { ApiRequestError } from "@/lib/api";
import {
  createOrganizerTournament,
  canManageOrganizerTournament,
  listOrganizerTournaments,
  type OrganizerTournament
} from "@/lib/organizer-tournament-data";
import { isOrganizerRole } from "@/lib/route-access";
import { listOrganizerTournamentRegistrations } from "@/lib/tournament-registration-data";

import "./organizer.css";

type LoadState = "loading" | "ready" | "login" | "permission" | "error";

/** Client-side navigation inside the organizer page; useSearchParams follows pushState. */
function go(href: string) {
  window.history.pushState(null, "", href);
  window.scrollTo({ top: 0 });
}

/** `initialTournaments` comes from the server render; undefined means the client loads the list itself. */
export function OrganizerPage({ initialTournaments }: { initialTournaments?: OrganizerTournament[] }) {
  const params = useSearchParams();
  const router = useRouter();
  const profile = useCurrentUserProfile();
  const [loadState, setLoadState] = useState<LoadState>(initialTournaments ? "ready" : "loading");
  const [tournaments, setTournaments] = useState<OrganizerTournament[]>(initialTournaments ?? []);
  const [pendingById, setPendingById] = useState<Record<string, number>>({});

  const tournamentId = params.get("tournamentId");
  const slug = params.get("slug");
  const isCreating = params.get("new") === "1";
  const tab = tabFromParam(params.get("view"));

  // Pending counts aren't on the list endpoint; fetch them per active tournament in the background.
  const loadPendingCounts = useCallback(async (list: OrganizerTournament[]) => {
    const active = list.filter((tournament) => canManageOrganizerTournament(tournament) && isActiveStatus(tournament.status));
    const results = await Promise.allSettled(active.map((tournament) => listOrganizerTournamentRegistrations(tournament.id)));
    const counts: Record<string, number> = {};
    results.forEach((result, index) => {
      if (result.status === "fulfilled") {
        counts[active[index].id] = result.value.filter((registration) => registration.status === "pending").length;
      }
    });
    setPendingById(counts);
  }, []);

  const loadList = useCallback(async () => {
    try {
      const next = await listOrganizerTournaments();
      setTournaments(next);
      setLoadState("ready");
      await loadPendingCounts(next);
    } catch (caught) {
      if (caught instanceof ApiRequestError && caught.status === 401) setLoadState("login");
      else if (caught instanceof ApiRequestError && caught.status === 403) setLoadState("permission");
      else setLoadState("error");
    }
  }, [loadPendingCounts]);

  const [serverList] = useState(initialTournaments);

  useEffect(() => {
    void Promise.resolve().then(() => (serverList ? loadPendingCounts(serverList) : loadList()));
  }, [loadList, loadPendingCounts, serverList]);

  const back = (event: MouseEvent<HTMLAnchorElement>) => {
    event.preventDefault();
    go("/organizator");
  };

  if (profile && !isOrganizerRole(profile.role)) {
    return <AccessState state="permission" />;
  }

  if (loadState !== "ready") {
    return loadState === "loading" ? <OrganizerLoading /> : <AccessState onRetry={() => void loadList()} state={loadState} />;
  }

  if (isCreating) {
    return (
      <CreateTournament
        onBack={back}
        onCreated={(created) => {
          setTournaments((current) => [created, ...current.filter((item) => item.id !== created.id)]);
          void loadList();
          router.refresh();
          go(organizerHref(created, "settings"));
        }}
      />
    );
  }

  if (tournamentId || slug) {
    const tournament = tournaments.find((item) => item.id === tournamentId || (slug && item.slug === slug));

    if (!tournament) {
      return (
        <div className="ui-page ui-page-full org">
          <EmptyState
            action={
              <a className="ui-button ui-button-ghost" href="/organizator" onClick={back}>
                All tournaments
              </a>
            }
            detail="It may have been removed, or it belongs to another organizer."
            title="Tournament not found."
          />
        </div>
      );
    }

    return (
      <OrganizerDetail
        key={tournament.id}
        isAdmin={profile?.role === "admin"}
        onBack={back}
        onDeleted={() => {
          setTournaments((current) => current.filter((item) => item.id !== tournament.id));
          window.history.replaceState(null, "", "/organizator");
          window.scrollTo({ top: 0 });
          router.refresh();
        }}
        onListChanged={() => void loadList()}
        onTabChange={(next: DetailTab) => window.history.replaceState(null, "", organizerHref(tournament, next))}
        tab={tab}
        tournament={tournament}
      />
    );
  }

  return (
    <OrganizerList
      onCreate={() => go("/organizator?new=1")}
      onOpen={(href) => go(href)}
      pendingById={pendingById}
      tournaments={tournaments}
    />
  );
}

function CreateTournament({
  onBack,
  onCreated
}: {
  onBack: (event: MouseEvent<HTMLAnchorElement>) => void;
  onCreated: (tournament: OrganizerTournament) => void;
}) {
  const [form, setForm] = useState(() => emptyForm());
  const [problem, setProblem] = useState<ApiProblem | null>(null);
  const [isSaving, setIsSaving] = useState(false);

  async function submit() {
    if (isSaving) return;
    setIsSaving(true);
    setProblem(null);

    try {
      onCreated(await createOrganizerTournament(payloadFromForm(form)));
    } catch (caught) {
      setProblem(apiProblem(caught, "The tournament couldn't be created."));
      setIsSaving(false);
    }
  }

  return (
    <div className="ui-page ui-page-full org">
      <a className="ui-link org-back" href="/organizator" onClick={onBack}>
        <ArrowLeft aria-hidden="true" size={14} /> All tournaments
      </a>
      <PageHeader subtitle="It's saved as a draft. Publish it when you're ready to open registration." title="New tournament" />
      {problem ? <p className="ui-alert ui-alert-error" role="alert">{problem.message}</p> : null}
      <OrganizerForm
        actions={
          <>
            <button className="ui-button ui-button-primary" disabled={isSaving} type="submit">
              {isSaving ? "Creating…" : "Create draft"}
            </button>
            <a className="ui-button ui-button-quiet" href="/organizator" onClick={onBack}>
              Cancel
            </a>
          </>
        }
        disabled={isSaving}
        errors={problem?.fieldErrors ?? []}
        form={form}
        onChange={(key, value) => setForm((current) => ({ ...current, [key]: value }))}
        onSubmit={() => void submit()}
      />
    </div>
  );
}

function AccessState({ onRetry, state }: { onRetry?: () => void; state: Exclude<LoadState, "loading" | "ready"> }) {
  const copy = {
    error: { detail: "The organizer service didn't respond. Try again in a moment.", title: "Couldn't load your tournaments." },
    login: { detail: "Your session has expired.", title: "Sign in to manage tournaments." },
    permission: { detail: "This page is for tournament organizers and admins.", title: "You don't have organizer access." }
  }[state];

  return (
    <div className="ui-page ui-page-full org">
      <EmptyState
        action={
          state === "login" ? (
            <Link className="ui-button ui-button-primary" href="/login?next=%2Forganizator">
              Sign in
            </Link>
          ) : state === "error" && onRetry ? (
            <button className="ui-button ui-button-ghost" onClick={onRetry} type="button">
              Try again
            </button>
          ) : null
        }
        detail={copy.detail}
        title={copy.title}
      />
    </div>
  );
}

export function OrganizerLoading() {
  return (
    <div aria-busy="true" aria-label="Loading tournaments" className="ui-page ui-page-full org" role="status">
      <span aria-hidden="true" className="ui-bone org-title-bone" />
      <div className="ui-card ui-card-flush org-list">
        {[0, 1, 2, 3].map((index) => (
          <span aria-hidden="true" className="ui-bone org-row-bone" key={index} />
        ))}
      </div>
    </div>
  );
}

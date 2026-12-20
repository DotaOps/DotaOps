"use client";

import { ArrowLeft } from "lucide-react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";

import { useOrganizerProblem } from "@/hooks/use-organizer-feedback";
import { useCurrentUserProfile } from "@/components/current-user-profile-context";
import { OrganizerDetail } from "@/components/organizer/organizer-detail";
import { OrganizerForm } from "@/components/organizer/organizer-form";
import { OrganizerList } from "@/components/organizer/organizer-list";
import {
  apiProblem,
  emptyForm,
  isActiveStatus,
  payloadFromForm
} from "@/components/organizer/organizer-shared";
import { EmptyState, PageHeader } from "@/components/ui/ui";
import { ApiRequestError } from "@/lib/api";
import { organizerHref, resolveOrganizerTournament, tabFromParam, type DetailTab } from "@/lib/organizer-links";
import {
  createOrganizerTournament,
  canManageOrganizerTournament,
  getOrganizerTournament,
  listOrganizerTournaments,
  type OrganizerTournament
} from "@/lib/organizer-tournament-data";
import { isOrganizerRole, loginHref } from "@/lib/route-access";
import { listOrganizerTournamentRegistrations } from "@/lib/tournament-registration-data";

import "./organizer.css";

type LoadError = "login" | "permission" | "error" | "missing";

function loadError(error: unknown): LoadError {
  if (error instanceof ApiRequestError) {
    if (error.status === 401) return "login";
    if (error.status === 403) return "permission";
    if (error.status === 404) return "missing";
  }
  return "error";
}

type ListProps = { initialTournaments?: OrganizerTournament[] };

export function OrganizerPage({ initialTournaments }: Readonly<ListProps>) {
  const params = useSearchParams();
  const router = useRouter();
  const profile = useCurrentUserProfile();
  const id = params.get("tournamentId");
  const slug = params.get("slug");

  if (profile && !isOrganizerRole(profile.role)) return <AccessState state="permission" />;
  if (id || slug) {
    return (
      <TournamentRoute
        key={id ? `id:${id}` : `slug:${slug}`}
        id={id}
        isAdmin={profile?.role === "admin"}
        slug={id ? null : slug}
        matchId={params.get("matchId")}
        tab={tabFromParam(params.get("view"))}
      />
    );
  }
  if (params.get("new") === "1") {
    return <CreateTournament onCreated={(created) => router.replace(organizerHref(created, "settings"))} />;
  }
  return <TournamentIndex initialTournaments={initialTournaments} />;
}

function TournamentRoute({ id, isAdmin, matchId, slug, tab }: Readonly<{
  id: string | null;
  isAdmin: boolean;
  matchId: string | null;
  slug: string | null;
  tab: DetailTab | null;
}>) {
  const router = useRouter();
  const [tournament, setTournament] = useState<OrganizerTournament | null>(null);
  const [problem, setProblem] = useState<LoadError | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let current = true;
    void resolveOrganizerTournament(id, slug, getOrganizerTournament, listOrganizerTournaments)
      .then((result) => {
        if (!current) return;
        if (result) setTournament(result);
        else setProblem("missing");
      })
      .catch((error: unknown) => {
        if (current) setProblem(loadError(error));
      });
    return () => { current = false; };
  }, [attempt, id, slug]);

  if (problem) {
    return <AccessState onRetry={() => { setProblem(null); setAttempt((value) => value + 1); }} state={problem} />;
  }
  if (!tournament) return <OrganizerLoading />;

  return (
    <OrganizerDetail
      isAdmin={isAdmin}
      onDeleted={() => router.replace("/organizator")}
      selectedMatch={tab === "matches" ? matchId : null}
      onTabChange={(next, selected) => {
        const href = organizerHref(tournament, next, selected);
        if (selected) window.history.pushState(null, "", href);
        else window.history.replaceState(null, "", href);
        if (selected) document.getElementById("org-sections")?.scrollIntoView({ block: "start" });
      }}
      tab={tab}
      tournament={tournament}
    />
  );
}

async function pendingCounts(list: OrganizerTournament[]) {
  const active = list.filter((item) => canManageOrganizerTournament(item) && isActiveStatus(item.status));
  const results = await Promise.allSettled(active.map((item) => listOrganizerTournamentRegistrations(item.id)));
  const counts: Record<string, number> = {};
  results.forEach((result, index) => {
    if (result.status === "fulfilled") {
      counts[active[index].id] = result.value.filter((registration) => registration.status === "pending").length;
    }
  });
  return counts;
}

function TournamentIndex({ initialTournaments }: Readonly<ListProps>) {
  const [tournaments, setTournaments] = useState(initialTournaments);
  const [pendingById, setPendingById] = useState<Record<string, number>>({});
  const [problem, setProblem] = useState<LoadError | null>(null);
  const [attempt, setAttempt] = useState(0);

  // The router may restore an old server snapshot after a create, delete or Back navigation.
  useEffect(() => {
    let current = true;
    void listOrganizerTournaments()
      .then(async (list) => {
        if (!current) return;
        setTournaments(list);
        const counts = await pendingCounts(list);
        if (current) setPendingById(counts);
      })
      .catch((error: unknown) => {
        if (current) setProblem(loadError(error));
      });
    return () => { current = false; };
  }, [attempt]);

  if (problem) {
    return <AccessState onRetry={() => { setProblem(null); setAttempt((value) => value + 1); }} state={problem} />;
  }
  if (!tournaments) return <OrganizerLoading />;
  return <OrganizerList pendingById={pendingById} tournaments={tournaments} />;
}

function CreateTournament({ onCreated }: Readonly<{ onCreated: (tournament: OrganizerTournament) => void }>) {
  const [form, setForm] = useState(() => emptyForm());
  const { message, fieldErrors, setProblem } = useOrganizerProblem();
  const [isSaving, setIsSaving] = useState(false);

  async function submit() {
    if (isSaving) return;
    setIsSaving(true);
    setProblem(null);

    try {
      onCreated(await createOrganizerTournament(payloadFromForm(form)));
    } catch (error_) {
      setProblem(apiProblem(error_, "The tournament couldn't be created."));
      setIsSaving(false);
    }
  }

  return (
    <div className="ui-page ui-page-full org">
      <Link className="ui-link org-back" href="/organizator">
        <ArrowLeft aria-hidden="true" size={14} /> All tournaments
      </Link>
      <PageHeader subtitle="It's saved as a draft. Publish it when you're ready to open registration." title="New tournament" />
      {message ? <p className="ui-alert ui-alert-error" role="alert">{message}</p> : null}
      <OrganizerForm
        actions={
          <>
            <button className="ui-button ui-button-primary" disabled={isSaving} type="submit">
              {isSaving ? "Creating…" : "Create draft"}
            </button>
            <Link className="ui-button ui-button-quiet" href="/organizator">
              Cancel
            </Link>
          </>
        }
        disabled={isSaving}
        errors={fieldErrors}
        form={form}
        onChange={(key, value) => setForm((current) => ({ ...current, [key]: value }))}
        onSubmit={() => void submit()}
      />
    </div>
  );
}

function AccessState({ onRetry, state }: Readonly<{ onRetry?: () => void; state: LoadError }>) {
  const params = useSearchParams();
  const copy = {
    error: { detail: "The organizer service didn't respond. Try again in a moment.", title: "Couldn't load tournament data." },
    login: { detail: "Your session has expired.", title: "Sign in to manage tournaments." },
    missing: { detail: "It may have been removed, or it belongs to another organizer.", title: "Tournament not found." },
    permission: { detail: "This account cannot manage this tournament.", title: "You don't have organizer access." }
  }[state];
  let action = <Link className="ui-button ui-button-ghost" href="/organizator">All tournaments</Link>;
  if (state === "login") {
    const next = params.size ? `/organizator?${params}` : "/organizator";
    action = <Link className="ui-button ui-button-primary" href={loginHref(next)}>Sign in</Link>;
  } else if (state === "error" && onRetry) {
    action = <button className="ui-button ui-button-ghost" onClick={onRetry} type="button">Try again</button>;
  } else if (state === "permission" && !params.size) {
    action = <Link className="ui-button ui-button-ghost" href="/dashboard">Dashboard</Link>;
  }

  return (
    <div className="ui-page ui-page-full org">
      <EmptyState
        action={action}
        detail={copy.detail}
        title={copy.title}
      />
    </div>
  );
}

export function OrganizerLoading() {
  return (
    <output aria-busy="true" aria-label="Loading tournaments" className="ui-page ui-page-full org">
      <span aria-hidden="true" className="ui-bone org-title-bone" />
      <span className="ui-card ui-card-flush org-list">
        {[0, 1, 2, 3].map((index) => (
          <span aria-hidden="true" className="ui-bone org-row-bone" key={index} />
        ))}
      </span>
    </output>
  );
}

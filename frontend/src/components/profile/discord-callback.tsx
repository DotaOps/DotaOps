"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";

import { PageHeader } from "@/components/ui/ui";
import { ApiRequestError } from "@/lib/api";
import { DISCORD_CONNECTED_HREF, readDiscordCallback } from "@/lib/discord-link";
import { completeDiscordLink } from "@/lib/discord-link-data";

import "./profile.css";

const CANCELLED = "You cancelled the Discord connection. Nothing was changed.";
const NOT_A_CALLBACK = "This page finishes a Discord connection that was started from your profile. Start it again there.";

function problemOf(caught: unknown) {
  if (caught instanceof ApiRequestError && caught.status === 401) {
    return "Sign in, then connect Discord again from your profile.";
  }

  return caught instanceof Error && caught.message ? caught.message : "Discord connection could not be completed.";
}

/**
 * Finishes a Discord link (docs/reference/notifications.md): sends the code and state Discord returned to the backend, which
 * checks that this user started the link, and goes back to the profile.
 */
export function DiscordCallback() {
  const router = useRouter();
  const [problem, setProblem] = useState<string | null>(null);
  const started = useRef(false);

  useEffect(() => {
    // Discord accepts a code once, and React runs an effect twice in development: the request is sent once.
    if (started.current) {
      return;
    }
    started.current = true;

    const callback = readDiscordCallback(window.location.search);
    // The code and the state do not stay in the address bar or the history.
    window.history.replaceState(null, "", window.location.pathname);

    if (callback.kind !== "code") {
      void Promise.resolve().then(() => setProblem(callback.kind === "cancelled" ? CANCELLED : NOT_A_CALLBACK));
      return;
    }

    completeDiscordLink(callback.code, callback.state)
      .then(() => router.replace(DISCORD_CONNECTED_HREF))
      .catch((error_) => setProblem(problemOf(error_)));
  }, [router]);

  return (
    <div className="ui-page profile">
      <PageHeader
        subtitle={problem ? undefined : "Finishing the connection with Discord…"}
        title={problem ? "Discord was not connected" : "Connecting Discord"}
      />
      {problem ? (
        <>
          <p className="ui-alert ui-alert-error" role="alert">{problem}</p>
          <div>
            <Link className="ui-button ui-button-primary" href="/profile">
              Back to profile
            </Link>
          </div>
        </>
      ) : (
        <output className="ui-muted">This takes a moment.</output>
      )}
    </div>
  );
}

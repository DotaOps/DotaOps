"use client";

import { useEffect } from "react";

import { getBackendApiUrl } from "@/lib/api";
import { buildReport, createErrorReporter, type ClientErrorReport } from "@/lib/error-reporting";

const RELEASE = process.env.NEXT_PUBLIC_APP_RELEASE ?? null;

/**
 * Sends uncaught errors and unhandled promise rejections to the backend (46. Uvedi observability, health, metrics in
 * SLO). React reports render errors that no error boundary caught on window as well. Renders nothing.
 */
export function ErrorReporter() {
  useEffect(() => {
    const apiUrl = getBackendApiUrl();
    if (!apiUrl) {
      return;
    }

    const report = createErrorReporter((body: ClientErrorReport) => {
      // The API base URL already ends in /api.
      fetch(`${apiUrl}/client-errors`, {
        body: JSON.stringify(body),
        cache: "no-store",
        credentials: "omit",
        headers: { "Content-Type": "application/json" },
        keepalive: true,
        method: "POST"
      }).catch(() => {
        // Reporting must never cause another error.
      });
    });

    function onError(event: ErrorEvent) {
      report(buildReport("error", event.error ?? event.message, window.location.pathname, RELEASE));
    }

    function onRejection(event: PromiseRejectionEvent) {
      report(buildReport("unhandledrejection", event.reason, window.location.pathname, RELEASE));
    }

    window.addEventListener("error", onError);
    window.addEventListener("unhandledrejection", onRejection);
    return () => {
      window.removeEventListener("error", onError);
      window.removeEventListener("unhandledrejection", onRejection);
    };
  }, []);

  return null;
}

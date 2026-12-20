"use client";

import { useCallback, useEffect, useState } from "react";

import type { ApiProblem } from "@/components/organizer/organizer-shared";

/** Feedback for an action. Keep blocking load errors and invalid field hints with their controls. */
export function useOrganizerFeedback(tone: "success" | "error" = "error") {
  const [entry, setEntry] = useState<{ value: string } | null>(null);
  const show = useCallback((value: string | null) => setEntry(value === null ? null : { value }), []);

  useEffect(() => {
    if (!entry) return;
    let timer: number | undefined;
    function schedule() {
      window.clearTimeout(timer);
      if (!document.hidden) {
        timer = window.setTimeout(() => setEntry((latest) => latest === entry ? null : latest),
          tone === "success" ? 5000 : 10000);
      }
    }

    schedule();
    document.addEventListener("visibilitychange", schedule);
    return () => {
      window.clearTimeout(timer);
      document.removeEventListener("visibilitychange", schedule);
    };
  }, [entry, tone]);

  return [entry?.value ?? null, show] as const;
}

/** Dismiss the banner but keep the field hints until the form is submitted again. */
export function useOrganizerProblem() {
  const [message, show] = useOrganizerFeedback();
  const [fieldErrors, setFieldErrors] = useState<ApiProblem["fieldErrors"]>([]);
  const setProblem = useCallback((problem: ApiProblem | null) => {
    show(problem?.message ?? null);
    setFieldErrors(problem?.fieldErrors ?? []);
  }, [show]);

  return { message, fieldErrors, setProblem };
}

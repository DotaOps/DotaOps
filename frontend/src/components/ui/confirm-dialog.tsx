"use client";

import { useEffect } from "react";
import type { ReactNode } from "react";

/** Modal confirmation for consequential actions. Escape or the backdrop cancels. */
export function ConfirmDialog({
  cancelLabel = "Cancel",
  children,
  confirmLabel,
  danger = false,
  isWorking,
  onCancel,
  onConfirm,
  title
}: {
  cancelLabel?: string;
  children?: ReactNode;
  confirmLabel: string;
  danger?: boolean;
  isWorking: boolean;
  onCancel: () => void;
  onConfirm: () => void;
  title: string;
}) {
  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      if (event.key === "Escape" && !isWorking) onCancel();
    }

    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [isWorking, onCancel]);

  return (
    <div
      className="ui-backdrop"
      onClick={(event) => event.target === event.currentTarget && !isWorking && onCancel()}
      role="presentation"
    >
      <section aria-labelledby="ui-dialog-title" aria-modal="true" className="ui-card ui-dialog" role="dialog">
        <h2 className="ui-section-title" id="ui-dialog-title">{title}</h2>
        {children}
        <div className="ui-row ui-dialog-actions">
          <button autoFocus={danger} className="ui-button ui-button-quiet" disabled={isWorking} onClick={onCancel} type="button">
            {cancelLabel}
          </button>
          <button
            autoFocus={!danger}
            className={danger ? "ui-button ui-button-danger" : "ui-button ui-button-primary"}
            disabled={isWorking}
            onClick={onConfirm}
            type="button"
          >
            {isWorking ? "Working…" : confirmLabel}
          </button>
        </div>
      </section>
    </div>
  );
}

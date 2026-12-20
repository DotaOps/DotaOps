"use client";

import type { ReactNode } from "react";

import { Modal } from "@/components/ui/modal";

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
}: Readonly<{
  cancelLabel?: string;
  children?: ReactNode;
  confirmLabel: string;
  danger?: boolean;
  isWorking: boolean;
  onCancel: () => void;
  onConfirm: () => void;
  title: string;
}>) {
  return (
    <Modal busy={isWorking} className="ui-backdrop" labelledBy="ui-dialog-title" onDismiss={onCancel}>
      <div className="ui-card ui-dialog">
        <h2 className="ui-section-title" id="ui-dialog-title">{title}</h2>
        {children}
        <div className="ui-row ui-dialog-actions">
          <button data-initial-focus={danger || undefined} className="ui-button ui-button-quiet" disabled={isWorking} onClick={onCancel} type="button">
            {cancelLabel}
          </button>
          <button
            data-initial-focus={!danger || undefined}
            className={danger ? "ui-button ui-button-danger" : "ui-button ui-button-primary"}
            disabled={isWorking}
            onClick={onConfirm}
            type="button"
          >
            {isWorking ? "Working…" : confirmLabel}
          </button>
        </div>
      </div>
    </Modal>
  );
}

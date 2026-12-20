"use client";

import { useLayoutEffect, useRef, type ReactNode } from "react";

/** The native dialog confines keyboard focus and restores it when the panel closes. */
export function Modal({ busy = false, children, className, labelledBy, onDismiss }: Readonly<{
  busy?: boolean;
  children: ReactNode;
  className: string;
  labelledBy: string;
  onDismiss: () => void;
}>) {
  const ref = useRef<HTMLDialogElement>(null);
  const backdropPress = useRef(false);

  useLayoutEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    dialog.showModal();
    dialog.querySelector<HTMLButtonElement>("[data-initial-focus]")?.focus();
    return () => dialog.close();
  }, []);

  return (
    <dialog
      aria-labelledby={labelledBy}
      className={`ui-modal ${className}`}
      onCancel={(event) => {
        event.preventDefault();
        if (!busy) onDismiss();
      }}
      onPointerDown={(event) => {
        backdropPress.current = event.target === event.currentTarget && event.button === 0;
      }}
      onPointerUp={(event) => {
        const dismiss = backdropPress.current && event.target === event.currentTarget;
        backdropPress.current = false;
        if (dismiss && !busy) onDismiss();
      }}
      ref={ref}
    >
      {children}
    </dialog>
  );
}

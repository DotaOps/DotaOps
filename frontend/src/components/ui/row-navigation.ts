import type { MouseEvent } from "react";

const controls = "a, button, input, select, textarea, label, summary, details, [contenteditable], [role=button], [role=link]";

/** Extend the designated link or button to the row without changing its table semantics or tab order. */
function activateRow(event: MouseEvent<HTMLElement>) {
  const { target, currentTarget } = event;
  if (event.defaultPrevented || event.button > 1 || event.altKey || !(target instanceof Element)) {
    return;
  }
  if (target.closest(controls) || target.closest("[data-nav-row]") !== currentTarget || window.getSelection()?.toString()) {
    return;
  }

  // Only an explicit primary action can open a row. A team link must never take over for a missing game.
  const action = currentTarget.querySelector<HTMLElement>("a[data-row-link], button[data-row-link], [data-row-link] a");
  if (!action) {
    return;
  }
  if (event.button === 1 || event.ctrlKey || event.metaKey || event.shiftKey) {
    if (action instanceof HTMLAnchorElement) {
      event.preventDefault();
      window.open(action.href, "_blank", "noopener");
    }
    return;
  }
  action.click();
}

export const rowNavigation = {
  "data-nav-row": "",
  onClick: activateRow,
  onAuxClick: activateRow
};

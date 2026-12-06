"use client";

import { useCallback, useEffect, useLayoutEffect, useRef, useState } from "react";
import type { ReactNode } from "react";
import { createPortal } from "react-dom";

import { glossaryTip } from "@/lib/stat-glossary";

/** Pages whose numbers get explained on hover. */
const SCOPE = ".an-page, .st-page, .gm-page, .dt-page";
/** Elements that can carry a tip: an explicit one, a native title, or a header or label found in the glossary. */
const CANDIDATE = "[data-tip], [data-tip-title], [title], th, .ui-label";
/** Inside these, the owner shows its own popover (the stats table's value chart). */
const OWNER = "[data-tip-owner]";
const SHOW_DELAY_MS = 180;
const GAP = 8;
const EDGE = 8;

export interface TipContent {
  text?: string;
  title?: string;
}

/** Where a bubble of `size` goes for an anchor: above it, or below when there is no room; kept inside the window. */
export function placeTip(anchor: DOMRect, size: { height: number; width: number }) {
  const above = anchor.top - size.height - GAP;
  const top = above >= EDGE ? above : Math.min(anchor.bottom + GAP, window.innerHeight - size.height - EDGE);
  const centered = anchor.left + anchor.width / 2 - size.width / 2;
  const left = Math.max(EDGE, Math.min(centered, window.innerWidth - size.width - EDGE));

  return { left, top };
}

/** The bubble itself, placed next to `anchor`. Also used by the stats table for its value chart. */
export function TipBubble({ anchor, children, id }: Readonly<{ anchor: DOMRect; children: ReactNode; id?: string }>) {
  const ref = useRef<HTMLDivElement | null>(null);
  const [position, setPosition] = useState<{ left: number; top: number } | null>(null);

  useLayoutEffect(() => {
    const bubble = ref.current;

    if (bubble) {
      setPosition(placeTip(anchor, { height: bubble.offsetHeight, width: bubble.offsetWidth }));
    }
  }, [anchor, children]);

  return createPortal(
    <div
      className="ui-tip"
      id={id}
      ref={ref}
      role="tooltip"
      style={position ? { left: position.left, top: position.top } : { left: -9999, top: -9999 }}
    >
      {children}
    </div>,
    document.body
  );
}

function tipFromTitle(value: string): TipContent {
  // "Hero healing: healing done to allies" reads as a name and its explanation.
  const colon = value.indexOf(": ");

  if (colon > 0 && colon < 40) {
    return { text: value.slice(colon + 2), title: value.slice(0, colon) };
  }

  return { text: value };
}

/** The tip of one element, or `null`. A native title moves to data-tip, so the browser's own tooltip stays away. */
function tipOf(element: HTMLElement): TipContent | null {
  const title = element.getAttribute("title");

  if (title) {
    element.removeAttribute("title");
    if (!element.hasAttribute("data-tip")) {
      const parsed = tipFromTitle(title);
      element.setAttribute("data-tip", parsed.text ?? "");
      if (parsed.title && !element.hasAttribute("data-tip-title")) {
        element.setAttribute("data-tip-title", parsed.title);
      }
    }
  }

  const text = element.getAttribute("data-tip") ?? undefined;
  const heading = element.getAttribute("data-tip-title") ?? undefined;

  if (text || heading) {
    if (!text && heading) {
      const known = glossaryTip(heading);
      return known ? { text: known.text, title: heading } : { title: heading };
    }

    return { text, title: heading };
  }

  if (element.matches("th, .ui-label")) {
    const known = glossaryTip(element.textContent ?? "");
    return known ? { text: known.text, title: known.title } : null;
  }

  return null;
}

function findTip(start: EventTarget | null): { content: TipContent; element: HTMLElement } | null {
  let node = start instanceof Element ? start.closest<HTMLElement>(CANDIDATE) : null;

  while (node && node.closest(SCOPE)) {
    if (node.closest(OWNER) && !node.matches("th, th *")) {
      return null;
    }

    const content = tipOf(node);

    if (content) {
      return { content, element: node };
    }

    node = node.parentElement?.closest<HTMLElement>(CANDIDATE) ?? null;
  }

  return null;
}

const TIP_ID = "ui-tip-layer";

/**
 * One tooltip for the stats and analytics pages: on hover or keyboard focus, an element's `data-tip` (with an optional
 * `data-tip-title`), its native `title`, or the glossary entry of a table header or stat label shows in a styled
 * bubble. Mounted once in the root layout; elsewhere it does nothing.
 */
export function TooltipLayer() {
  const [active, setActive] = useState<{ anchor: DOMRect; content: TipContent; element: HTMLElement } | null>(null);
  const timer = useRef<number | null>(null);
  const current = useRef<HTMLElement | null>(null);

  const hide = useCallback(() => {
    if (timer.current !== null) {
      window.clearTimeout(timer.current);
      timer.current = null;
    }
    current.current?.removeAttribute("aria-describedby");
    current.current = null;
    setActive(null);
  }, []);

  useEffect(() => {
    function show(target: EventTarget | null, immediate: boolean) {
      const found = findTip(target);

      if (!found) {
        if (current.current && !(target instanceof Node && current.current.contains(target))) {
          hide();
        }
        return;
      }

      if (found.element === current.current) {
        return;
      }

      hide();
      current.current = found.element;
      const open = () => {
        if (current.current !== found.element || !found.element.isConnected) {
          return;
        }
        found.element.setAttribute("aria-describedby", TIP_ID);
        setActive({ anchor: found.element.getBoundingClientRect(), content: found.content, element: found.element });
      };

      if (immediate) {
        open();
      } else {
        timer.current = window.setTimeout(open, SHOW_DELAY_MS);
      }
    }

    const onOver = (event: PointerEvent) => show(event.target, false);
    const onFocus = (event: FocusEvent) => {
      if (event.target instanceof HTMLElement && event.target.matches(":focus-visible")) {
        show(event.target, true);
      }
    };
    const onOut = (event: PointerEvent) => {
      if (current.current && !(event.relatedTarget instanceof Node && current.current.contains(event.relatedTarget))) {
        hide();
      }
    };
    const onKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        hide();
      }
    };

    document.addEventListener("pointerover", onOver);
    document.addEventListener("pointerout", onOut);
    document.addEventListener("focusin", onFocus);
    document.addEventListener("focusout", hide);
    document.addEventListener("keydown", onKey);
    window.addEventListener("scroll", hide, true);

    return () => {
      document.removeEventListener("pointerover", onOver);
      document.removeEventListener("pointerout", onOut);
      document.removeEventListener("focusin", onFocus);
      document.removeEventListener("focusout", hide);
      document.removeEventListener("keydown", onKey);
      window.removeEventListener("scroll", hide, true);
      hide();
    };
  }, [hide]);

  if (!active) {
    return null;
  }

  return (
    <TipBubble anchor={active.anchor} id={TIP_ID}>
      {active.content.title ? <strong className="ui-tip-title">{active.content.title}</strong> : null}
      {active.content.text ? <span className="ui-tip-text">{active.content.text}</span> : null}
    </TipBubble>
  );
}

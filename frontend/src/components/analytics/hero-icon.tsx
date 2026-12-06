"use client";

import Image from "next/image";
import { useCallback, useState } from "react";

import { LOCAL_HERO_ICON_NAMES } from "@/lib/local-hero-icons";

// Same local icon files and alias as the draft page (lib/draft-prediction.ts).
const LOCAL_ICON_ALIASES: Record<string, string> = {
  "Outworld Devourer": "Outworld Destroyer"
};

function iconSources(name: string | null, iconUrl: string | null) {
  const localName = name ? (LOCAL_ICON_ALIASES[name] ?? name) : null;
  // Only heroes with a bundled file: asking for a missing one costs a 404 before the iconUrl.
  const local =
    localName && LOCAL_HERO_ICON_NAMES.has(localName)
      ? `/dota2_hero_icons/${encodeURIComponent(`${localName} icon dota2 gameasset.png`)}`
      : null;

  return [local, iconUrl].filter((source): source is string => Boolean(source));
}

function initials(name: string | null) {
  if (!name) {
    return "?";
  }

  return name
    .split(/[\s-]+/)
    .filter(Boolean)
    .map((word) => word[0])
    .join("")
    .slice(0, 2)
    .toUpperCase();
}

/**
 * A hero's icon: the app's local icon for the hero name first when there is one (as on the draft page), then the icon
 * URL from the API, then the hero's initials.
 */
export function HeroIcon({
  iconUrl = null,
  name,
  size = 32
}: Readonly<{ iconUrl?: string | null; name: string | null; size?: number }>) {
  const [failed, setFailed] = useState<string[]>([]);
  const source = iconSources(name, iconUrl).find((candidate) => !failed.includes(candidate)) ?? null;
  const markFailed = useCallback(
    (broken: string) => setFailed((current) => (current.includes(broken) ? current : [...current, broken])),
    []
  );
  // A server-rendered picture can fail before React is listening, and then onError never fires: check once mounted.
  const checkLoaded = useCallback(
    (image: HTMLImageElement | null) => {
      if (source && image?.complete && image.naturalWidth === 0) {
        markFailed(source);
      }
    },
    [markFailed, source]
  );

  return (
    <span aria-hidden="true" className="an-hero-icon" style={{ height: size, width: size }}>
      {source ? (
        <Image
          alt=""
          height={size}
          key={source}
          onError={() => markFailed(source)}
          ref={checkLoaded}
          src={source}
          unoptimized
          width={size}
        />
      ) : (
        initials(name)
      )}
    </span>
  );
}

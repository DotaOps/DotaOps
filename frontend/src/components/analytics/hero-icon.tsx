"use client";

import Image from "next/image";
import { useState } from "react";

// Same local icon files and alias as the draft page (lib/draft-prediction.ts).
const LOCAL_ICON_ALIASES: Record<string, string> = {
  "Outworld Devourer": "Outworld Destroyer"
};

function iconSources(name: string | null, iconUrl: string | null) {
  const local = name
    ? `/dota2_hero_icons/${encodeURIComponent(`${LOCAL_ICON_ALIASES[name] ?? name} icon dota2 gameasset.png`)}`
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
 * A hero's icon: the app's local icon for the hero name first (as on the draft page), then the icon URL from the API,
 * then the hero's initials.
 */
export function HeroIcon({
  iconUrl = null,
  name,
  size = 32
}: Readonly<{ iconUrl?: string | null; name: string | null; size?: number }>) {
  const [failed, setFailed] = useState<string[]>([]);
  const source = iconSources(name, iconUrl).find((candidate) => !failed.includes(candidate)) ?? null;

  return (
    <span aria-hidden="true" className="an-hero-icon" style={{ height: size, width: size }}>
      {source ? (
        <Image
          alt=""
          height={size}
          key={source}
          onError={() => setFailed((current) => [...current, source])}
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

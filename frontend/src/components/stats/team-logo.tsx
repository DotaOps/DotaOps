"use client";

import Image from "next/image";
import { useCallback, useState } from "react";

import { initials } from "@/components/ui/ui";

/** A team's logo from its URL, or the team's initials when there is none or it fails to load. */
export function TeamLogo({
  logoUrl,
  name,
  size = 24
}: Readonly<{ logoUrl: string | null; name: string | null; size?: number }>) {
  const [failedUrl, setFailedUrl] = useState<string | null>(null);
  const source = logoUrl && logoUrl !== failedUrl ? logoUrl : null;
  // A server-rendered picture can fail before React is listening, and then onError never fires: check once mounted.
  const checkLoaded = useCallback(
    (image: HTMLImageElement | null) => {
      if (source && image?.complete && image.naturalWidth === 0) {
        setFailedUrl(source);
      }
    },
    [source]
  );

  return (
    <span aria-hidden="true" className="st-team-logo" style={{ height: size, width: size }}>
      {source ? (
        <Image
          alt=""
          height={size}
          key={source}
          onError={() => setFailedUrl(source)}
          ref={checkLoaded}
          src={source}
          unoptimized
          width={size}
        />
      ) : (
        initials(name ?? "?")
      )}
    </span>
  );
}

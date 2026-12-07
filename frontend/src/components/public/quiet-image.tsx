"use client";

import Image from "next/image";
import { useCallback, useState } from "react";

type QuietImageSize = { fill: true; sizes: string } | { fill?: false; height: number; width: number };

/**
 * A decorative picture from a remote URL (a hero portrait, a tournament photo, a team logo). When there is no URL or
 * it fails to load, nothing is rendered and the box behind it stays as the page styles it: no broken-image icon and
 * no initials.
 */
export function QuietImage({
  className,
  src,
  ...size
}: Readonly<{ className?: string; src: string | null | undefined } & QuietImageSize>) {
  const [failedSrc, setFailedSrc] = useState<string | null>(null);
  const source = src && src !== failedSrc ? src : null;
  // A server-rendered picture can fail before React is listening, and then onError never fires: check once mounted.
  const checkLoaded = useCallback(
    (image: HTMLImageElement | null) => {
      if (source && image?.complete && image.naturalWidth === 0) {
        setFailedSrc(source);
      }
    },
    [source]
  );

  if (!source) {
    return null;
  }

  return (
    <Image
      alt=""
      className={className}
      key={source}
      onError={() => setFailedSrc(source)}
      ref={checkLoaded}
      src={source}
      unoptimized
      {...size}
    />
  );
}

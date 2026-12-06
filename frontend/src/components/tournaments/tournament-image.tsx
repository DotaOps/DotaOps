"use client";

import Image from "next/image";
import { useCallback, useState } from "react";

import { initials } from "@/components/ui/ui";

/** The source to show: the photo's URL until it fails to load, then none. */
function useImageSource(imageUrl: string | null | undefined) {
  const [failedUrl, setFailedUrl] = useState<string | null>(null);
  const source = imageUrl && imageUrl !== failedUrl ? imageUrl : null;
  // A server-rendered picture can fail before React is listening, and then onError never fires: check once mounted.
  const checkLoaded = useCallback(
    (image: HTMLImageElement | null) => {
      if (source && image?.complete && image.naturalWidth === 0) {
        setFailedUrl(source);
      }
    },
    [source]
  );

  return { checkLoaded, markFailed: () => setFailedUrl(source), source };
}

/** A small photo for a tournament row, or the title's initials when there is no photo. */
export function TournamentThumb({ imageUrl, title }: Readonly<{ imageUrl?: string | null; title: string }>) {
  const { checkLoaded, markFailed, source } = useImageSource(imageUrl);

  return (
    <span aria-hidden="true" className="tl-thumb">
      {source ? (
        <Image alt="" fill key={source} onError={markFailed} ref={checkLoaded} sizes="64px" src={source} unoptimized />
      ) : (
        initials(title)
      )}
    </span>
  );
}

/**
 * The photo filling a card's media area (the home page's featured tournaments), or the title's initials on a gradient
 * when there is no photo or it fails to load. Decorative: the card names the tournament in its text.
 */
export function TournamentCover({
  className,
  imageUrl,
  sizes,
  title
}: Readonly<{ className?: string; imageUrl?: string | null; sizes: string; title: string }>) {
  const { checkLoaded, markFailed, source } = useImageSource(imageUrl);

  return source ? (
    <Image
      alt=""
      className={className}
      fill
      key={source}
      onError={markFailed}
      ref={checkLoaded}
      sizes={sizes}
      src={source}
      unoptimized
    />
  ) : (
    <span aria-hidden="true" className={className ? `${className} tournament-cover-fallback` : "tournament-cover-fallback"}>
      {initials(title)}
    </span>
  );
}

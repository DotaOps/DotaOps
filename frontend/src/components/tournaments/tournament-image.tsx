"use client";

import Image from "next/image";
import { useCallback, useState } from "react";

import { initials } from "@/components/ui/ui";
import { tournamentImageSource } from "@/lib/tournament-image";

/** The source to show: the photo's URL until it fails to load, then none. */
function useImageSource(imageUrl: string | null | undefined) {
  const [failedUrl, setFailedUrl] = useState<string | null>(null);
  const source = tournamentImageSource(imageUrl, failedUrl);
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

/** The detail header keeps its compact layout when the photo is missing or fails to load. */
export function TournamentBanner({ imageUrl }: Readonly<{ imageUrl?: string | null }>) {
  const { checkLoaded, markFailed, source } = useImageSource(imageUrl);

  if (!source) return null;

  return (
    <div className="td-banner">
      <Image
        alt=""
        fill
        key={source}
        loading="eager"
        onError={markFailed}
        ref={checkLoaded}
        sizes="(max-width: 860px) 100vw, 64vw"
        src={source}
        unoptimized
      />
    </div>
  );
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

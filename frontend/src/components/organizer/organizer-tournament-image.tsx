"use client";

import { ImagePlus, Trash2 } from "lucide-react";
import { useRef } from "react";
import type { ChangeEvent } from "react";

import { useOrganizerFeedback } from "@/hooks/use-organizer-feedback";
import { TournamentCover } from "@/components/tournaments/tournament-image";
import { TOURNAMENT_IMAGE_TYPES, tournamentImageProblem } from "@/lib/tournament-image";

/**
 * The Settings tab's photo section: a preview as the home page's card crops it, Upload (or Replace) and Remove. The file
 * is checked here first (type and size) and uploads as soon as it's picked.
 */
export function OrganizerTournamentImage({
  disabled,
  imageUrl,
  isMutating,
  onRemove,
  onUpload,
  title
}: Readonly<{
  disabled: boolean;
  imageUrl: string | null;
  isMutating: boolean;
  onRemove: () => Promise<boolean>;
  onUpload: (file: File) => Promise<boolean>;
  title: string;
}>) {
  const inputRef = useRef<HTMLInputElement>(null);
  const [fileProblem, setFileProblem] = useOrganizerFeedback();

  async function pick(event: ChangeEvent<HTMLInputElement>) {
    const file = event.target.files?.[0];
    // Let the same file be picked again after a failed upload.
    event.target.value = "";

    if (!file) {
      return;
    }

    const problem = tournamentImageProblem(file);
    setFileProblem(problem);

    if (!problem) {
      await onUpload(file);
    }
  }

  return (
    <section className="ui-card org-image">
      <div className="org-image-head">
        <div>
          <h2 className="ui-section-title">Tournament photo</h2>
          <p className="ui-section-desc">
            Shown at the top of the tournament page, on the home page and in the tournaments list.
            Use a wide photo (about 16:7) with the subject near the center. PNG, JPEG or WebP, up to 5 MB.
          </p>
        </div>
        <div className="ui-row">
          <input
            accept={TOURNAMENT_IMAGE_TYPES.join(",")}
            aria-label="Choose a tournament photo"
            className="org-image-input"
            disabled={disabled || isMutating}
            onChange={(event) => void pick(event)}
            ref={inputRef}
            type="file"
          />
          <button
            className="ui-button ui-button-ghost"
            disabled={disabled || isMutating}
            onClick={() => inputRef.current?.click()}
            type="button"
          >
            <ImagePlus aria-hidden="true" size={16} />
            {imageUrl ? "Replace photo" : "Upload photo"}
          </button>
          {imageUrl ? (
            <button className="ui-button ui-button-quiet" disabled={disabled || isMutating} onClick={() => void onRemove()} type="button">
              <Trash2 aria-hidden="true" size={16} />
              Remove
            </button>
          ) : null}
        </div>
      </div>

      {fileProblem ? <p className="ui-alert ui-alert-error" role="alert">{fileProblem}</p> : null}

      {imageUrl ? (
        <div className="org-image-preview">
          <TournamentCover imageUrl={imageUrl} sizes="440px" title={title} />
        </div>
      ) : (
        <p className="org-image-empty ui-muted">No photo yet. The tournament page will show a text header.</p>
      )}
    </section>
  );
}

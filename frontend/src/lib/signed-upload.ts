/**
 * The one image upload flow (41. Konsolidiraj in utrdi storage upload pipeline): ask the backend for a signed URL,
 * send the file straight to Supabase Storage, then let the backend check the stored object and save it. Nothing is
 * referenced until the confirm succeeds. See docs/reference/backend-storage-upload-api.md.
 */

/** What `POST <endpoint>/upload-url` returns. */
export type SignedUploadTicket = {
  bucket: string;
  path: string;
  uploadUrl: string;
  uploadMethod?: string | null;
  requiredHeaders?: Record<string, string> | null;
  publicUrl?: string | null;
  maxFileSizeBytes?: number | null;
};

export type SignedUploadDeps = {
  /** An authenticated JSON POST to the backend that returns the unwrapped `data`. */
  post: <T>(path: string, body: unknown) => Promise<T>;
  /** Sends the file to the signed URL; usually `fetch`. */
  send: (url: string, init: RequestInit) => Promise<Pick<Response, "ok" | "status">>;
};

export const IMAGE_CONTENT_TYPES = ["image/png", "image/jpeg", "image/webp"] as const;

/** The image types every upload accepts, for an `<input type="file" accept>`. */
export const IMAGE_ACCEPT = IMAGE_CONTENT_TYPES.join(",");

/** A short reason the file cannot be uploaded, or null. The backend checks the same again. */
export function imageFileProblem(file: Pick<File, "size" | "type">, maxBytes: number): string | null {
  if (!(IMAGE_CONTENT_TYPES as readonly string[]).includes(file.type)) {
    return "Choose a PNG, JPEG or WebP image.";
  }
  if (file.size <= 0) {
    return "The file is empty.";
  }
  if (file.size > maxBytes) {
    return `The image must be ${Math.floor(maxBytes / 1024 / 1024)} MB or smaller.`;
  }
  return null;
}

/**
 * Uploads `file` through `<endpoint>/upload-url` and `<endpoint>/confirm`, for example `/me/avatar` or
 * `/teams/<id>/logo`, and returns what the confirm returns.
 */
export async function uploadImageWithSignedUrl<T>(
  endpoint: string,
  file: File,
  deps: SignedUploadDeps
): Promise<T> {
  const ticket = await deps.post<SignedUploadTicket>(`${endpoint}/upload-url`, {
    contentType: file.type,
    fileName: file.name,
    fileSizeBytes: file.size
  });
  if (!ticket?.uploadUrl || !ticket.path || !ticket.bucket) {
    throw new Error("The upload could not be started. Try again.");
  }

  let sent: Pick<Response, "ok" | "status">;
  try {
    sent = await deps.send(ticket.uploadUrl, {
      body: file,
      headers: ticket.requiredHeaders ?? { "content-type": file.type },
      method: ticket.uploadMethod || "PUT"
    });
  } catch {
    throw new Error("The image could not be uploaded. Check your connection and try again.");
  }
  if (!sent.ok) {
    throw new Error("The image could not be uploaded. Try again.");
  }

  return deps.post<T>(`${endpoint}/confirm`, {
    bucket: ticket.bucket,
    path: ticket.path,
    publicUrl: ticket.publicUrl ?? null
  });
}

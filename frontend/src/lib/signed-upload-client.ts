import { postApiAuthenticated } from "@/lib/api";
import type { SignedUploadDeps } from "@/lib/signed-upload";

/** The backend and Storage calls of a signed upload, for the signed-in user. */
export function signedUploadDeps(): SignedUploadDeps {
  return {
    post: <T,>(path: string, body: unknown) => postApiAuthenticated<T>(path, body),
    send: (url, init) => fetch(url, { ...init, cache: "no-store" })
  };
}

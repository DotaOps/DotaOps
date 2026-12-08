import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { IMAGE_ACCEPT, imageFileProblem, uploadImageWithSignedUrl, type SignedUploadDeps } from "./signed-upload.ts";

const ticket = {
  bucket: "avatars",
  maxFileSizeBytes: 2097152,
  path: "profiles/p/avatar-1.png",
  publicUrl: "https://x.supabase.co/storage/v1/object/public/avatars/profiles/p/avatar-1.png",
  requiredHeaders: { "cache-control": "max-age=3600", "content-type": "image/png" },
  uploadMethod: "PUT",
  uploadUrl: "https://x.supabase.co/storage/v1/object/upload/sign/avatars/profiles/p/avatar-1.png?token=t"
};

function recorder(sendOk = true) {
  const calls: { kind: string; path: string; body: unknown }[] = [];
  const deps: SignedUploadDeps = {
    post: async <T,>(path: string, body: unknown) => {
      calls.push({ body, kind: "post", path });
      return (path.endsWith("/upload-url") ? ticket : { avatarUrl: ticket.publicUrl, persisted: true }) as T;
    },
    send: async (url, init) => {
      calls.push({ body: init, kind: "send", path: url });
      return { ok: sendOk, status: sendOk ? 200 : 409 };
    }
  };
  return { calls, deps };
}

describe("uploadImageWithSignedUrl", () => {
  it("asks for a URL, sends the file there, then confirms the returned path", async () => {
    const { calls, deps } = recorder();
    const file = new File([new Uint8Array([0x89, 0x50])], "me.png", { type: "image/png" });

    const result = await uploadImageWithSignedUrl<{ persisted: boolean }>("/me/avatar", file, deps);

    assert.equal(result.persisted, true);
    assert.deepEqual(calls.map((call) => `${call.kind} ${call.path}`), [
      "post /me/avatar/upload-url",
      `send ${ticket.uploadUrl}`,
      "post /me/avatar/confirm"
    ]);
    assert.deepEqual(calls[0].body, { contentType: "image/png", fileName: "me.png", fileSizeBytes: 2 });
    const init = calls[1].body as RequestInit;
    assert.equal(init.method, "PUT");
    assert.equal(init.body, file);
    assert.deepEqual(init.headers, ticket.requiredHeaders);
    assert.deepEqual(calls[2].body, { bucket: "avatars", path: ticket.path, publicUrl: ticket.publicUrl });
  });

  it("does not confirm when the upload to Storage fails", async () => {
    const { calls, deps } = recorder(false);
    const file = new File([new Uint8Array([1])], "logo.png", { type: "image/png" });

    await assert.rejects(uploadImageWithSignedUrl("/teams/t/logo", file, deps), /could not be uploaded/);
    assert.equal(calls.filter((call) => call.path.endsWith("/confirm")).length, 0);
  });
});

describe("imageFileProblem", () => {
  it("accepts PNG, JPEG and WebP within the limit", () => {
    assert.equal(imageFileProblem({ size: 10, type: "image/webp" }, 100), null);
    assert.equal(IMAGE_ACCEPT, "image/png,image/jpeg,image/webp");
  });

  it("names the problem for other types, empty and large files", () => {
    assert.match(imageFileProblem({ size: 10, type: "image/svg+xml" }, 100) ?? "", /PNG, JPEG or WebP/);
    assert.match(imageFileProblem({ size: 0, type: "image/png" }, 100) ?? "", /empty/);
    assert.match(imageFileProblem({ size: 3 * 1024 * 1024, type: "image/png" }, 2 * 1024 * 1024) ?? "", /2 MB/);
  });
});

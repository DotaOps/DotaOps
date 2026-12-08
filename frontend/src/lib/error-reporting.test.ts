import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  MAX_REPORTS_PER_PAGE,
  buildReport,
  cleanText,
  createErrorReporter,
  describeThrown,
  type ClientErrorReport
} from "./error-reporting.ts";

describe("frontend error reports", () => {
  it("cuts query strings and fragments from URLs and paths but keeps ordinary question marks", () => {
    assert.equal(cleanText("/ekipe/join?token=raw-invite#step", 200), "/ekipe/join");
    assert.equal(
      cleanText("at load (https://dotaops.example/_next/static/chunk.js?v=3:12:7)", 200),
      "at load (https://dotaops.example/_next/static/chunk.js)"
    );
    assert.equal(cleanText("Why is x undefined?", 200), "Why is x undefined?");
    assert.equal(cleanText("issue #5 on /turnirji/abc#zapisnik?x=1 and 'a?b/c?d'", 200), "issue #5 on /turnirji/abc and 'a?b/c'");
    assert.equal(cleanText("load@https://dotaops.example/chunk.js?v=3:1:2", 200), "load@https://dotaops.example/chunk.js");
  });

  it("cleans long texts without an address or query in one pass", () => {
    const slashes = "/a".repeat(50_000);
    assert.equal(cleanText(slashes, 200_000), slashes);
    const word = "a".repeat(100_000);
    assert.equal(cleanText(word, 200_000), word);
    assert.ok(cleanText(`${"x".repeat(100)}@example.com`, 200).endsWith("[REDACTED_EMAIL]"));
  });

  it("removes tokens and email addresses", () => {
    const cleaned = cleanText(
      "Failed for player@example.com with Bearer abcdefgh12345678 and eyJhbGciOi.eyJzdWIiOi.c2lnbmF0dXJl token=secret1",
      500
    );
    assert.equal(cleaned, "Failed for [REDACTED_EMAIL] with Bearer [REDACTED] and [REDACTED] token=[REDACTED]");
  });

  it("shortens long texts", () => {
    const cleaned = cleanText("x".repeat(50), 10);
    assert.equal(cleaned.length, 10);
    assert.ok(cleaned.endsWith("…"));
  });

  it("describes errors, strings and other rejection reasons", () => {
    const error = new TypeError("x is undefined");
    assert.equal(describeThrown(error).message, "TypeError: x is undefined");
    assert.equal(describeThrown(error).stack, error.stack);
    assert.equal(describeThrown(new Error("plain")).message, "plain");
    assert.deepEqual(describeThrown("failed"), { message: "failed", stack: null });
    assert.deepEqual(describeThrown({ message: "shaped" }), { message: "shaped", stack: null });
    assert.equal(describeThrown(undefined).message, "Rejected without a reason");
    assert.equal(describeThrown(42).message, "Non-error value: number");
  });

  it("builds a report the backend accepts", () => {
    const report = buildReport("unhandledrejection", new Error("boom"), "/turnirji/abc", "2026.12.1");
    assert.ok(report);
    assert.equal(report.kind, "unhandledrejection");
    assert.equal(report.message, "boom");
    assert.equal(report.path, "/turnirji/abc");
    assert.equal(report.release, "2026.12.1");
  });

  it("drops a release the backend would reject", () => {
    assert.equal(buildReport("error", "boom", "/", "1.0; rm -rf")?.release, null);
    assert.equal(buildReport("error", "boom", "/", undefined)?.release, null);
  });

  it("ignores cross-origin script errors and browser extensions", () => {
    assert.equal(buildReport("error", "Script error.", "/", null), null);
    const fromExtension = new Error("injected");
    fromExtension.stack = "Error: injected\n    at x (chrome-extension://abcdef/content.js:1:1)";
    assert.equal(buildReport("error", fromExtension, "/", null), null);
  });

  it("sends each error once and at most ten per page", () => {
    const sent: ClientErrorReport[] = [];
    const report = createErrorReporter((body) => sent.push(body));

    assert.equal(report(buildReport("error", "same", "/", null)), true);
    assert.equal(report(buildReport("error", "same", "/", null)), false);
    assert.equal(report(null), false);
    for (let i = 0; i < 20; i++) {
      report(buildReport("error", `error ${i}`, "/", null));
    }

    assert.equal(sent.length, MAX_REPORTS_PER_PAGE);
    assert.equal(sent[0].message, "same");
  });
});

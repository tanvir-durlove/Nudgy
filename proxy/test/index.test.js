// PR #261 Major: body byte limit enforced during the stream read.
import { test } from "node:test";
import assert from "node:assert/strict";
import { MAX_BODY_BYTES, readJsonBody } from "../src/index.js";

function streamRequest(chunks, headers = {}) {
  let pulls = 0;
  const stream = new ReadableStream({
    pull(controller) {
      if (pulls < chunks.length) controller.enqueue(chunks[pulls++]);
      else controller.close();
    },
  });
  return {
    request: new Request("https://proxy.test/v1/chat", {
      method: "POST", body: stream, duplex: "half", headers,
    }),
    pulls: () => pulls,
  };
}

test("oversized body: 413 and stream cancelled before buffering all", async () => {
  const chunk = new Uint8Array(8192).fill(120); // 'x'
  const { request, pulls } = streamRequest(Array(10).fill(chunk));
  const { error } = await readJsonBody(request);
  assert.equal(error.status, 413);
  // Stopped at the chunk that crossed 16KiB, did not drain all 10.
  assert.ok(pulls() <= 3, `pulled ${pulls()} chunks`);
});

test("declared content-length over limit: immediate 413", async () => {
  const { request, pulls } = streamRequest(
    [new TextEncoder().encode("{}")],
    { "content-length": String(MAX_BODY_BYTES + 1) });
  const { error } = await readJsonBody(request);
  assert.equal(error.status, 413);
  assert.ok(pulls() <= 1); // runtime may prefetch one chunk; we never read
});

test("in-limit body parses as before; invalid JSON 400; empty {}", async () => {
  const ok = streamRequest([new TextEncoder().encode('{"a":1}')]);
  assert.deepEqual((await readJsonBody(ok.request)).body, { a: 1 });
  const bad = streamRequest([new TextEncoder().encode("nope")]);
  assert.equal((await readJsonBody(bad.request)).error.status, 400);
  const empty = new Request("https://proxy.test/v1/chat", { method: "POST" });
  assert.deepEqual((await readJsonBody(empty)).body, {});
  // Exactly at the limit is allowed (then JSON validity decides).
  const exact = streamRequest([
    new TextEncoder().encode(`"${"x".repeat(MAX_BODY_BYTES - 2)}"`),
  ]);
  assert.equal(typeof (await readJsonBody(exact.request)).body, "string");
});

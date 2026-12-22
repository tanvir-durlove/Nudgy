// Unit tests for Firebase ID token verification, using a locally generated
// RSA keypair served through a mocked JWKS fetch. This proves the verify
// logic; it is NOT a real Google-signed token (that proof needs a token
// from the app — spec §7/§11).

import { test, beforeEach } from "node:test";
import assert from "node:assert/strict";
import { verifyIdToken, _resetKeyCacheForTests } from "../src/auth.js";

const PROJECT = "nudgy-8bd76";
const NOW = 1_800_000_000; // fixed clock for deterministic claims

let keyPair;
let jwksFetch;

function base64Url(bytes) {
  return Buffer.from(bytes).toString("base64url");
}

async function makeToken(claims, header = {}) {
  const head = base64Url(
    new TextEncoder().encode(JSON.stringify({ alg: "RS256", kid: "test-kid", typ: "JWT", ...header })),
  );
  const body = base64Url(new TextEncoder().encode(JSON.stringify(claims)));
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    keyPair.privateKey,
    new TextEncoder().encode(`${head}.${body}`),
  );
  return `${head}.${body}.${base64Url(new Uint8Array(signature))}`;
}

function validClaims(overrides = {}) {
  return {
    aud: PROJECT,
    iss: `https://securetoken.google.com/${PROJECT}`,
    sub: "user-123",
    iat: NOW - 60,
    auth_time: NOW - 60,
    exp: NOW + 3600,
    ...overrides,
  };
}

const opts = () => ({ fetchFn: jwksFetch, nowSeconds: NOW });

beforeEach(async () => {
  _resetKeyCacheForTests();
  keyPair = await crypto.subtle.generateKey(
    {
      name: "RSASSA-PKCS1-v1_5",
      modulusLength: 2048,
      publicExponent: new Uint8Array([1, 0, 1]),
      hash: "SHA-256",
    },
    true,
    ["sign", "verify"],
  );
  const jwk = await crypto.subtle.exportKey("jwk", keyPair.publicKey);
  jwksFetch = async () =>
    new Response(
      JSON.stringify({ keys: [{ kid: "test-kid", kty: "RSA", n: jwk.n, e: jwk.e }] }),
      { status: 200, headers: { "cache-control": "public, max-age=3600" } },
    );
});

test("valid token verifies and returns uid", async () => {
  const token = await makeToken(validClaims());
  assert.deepEqual(await verifyIdToken(token, opts()), { uid: "user-123" });
});

test("expired token is rejected", async () => {
  const token = await makeToken(validClaims({ exp: NOW - 3600 }));
  assert.equal(await verifyIdToken(token, opts()), null);
});

test("wrong audience is rejected", async () => {
  const token = await makeToken(validClaims({ aud: "some-other-project" }));
  assert.equal(await verifyIdToken(token, opts()), null);
});

test("wrong issuer is rejected", async () => {
  const token = await makeToken(validClaims({ iss: "https://securetoken.google.com/other" }));
  assert.equal(await verifyIdToken(token, opts()), null);
});

test("tampered payload is rejected", async () => {
  const token = await makeToken(validClaims());
  const [head, , sig] = token.split(".");
  const forgedBody = base64Url(
    new TextEncoder().encode(JSON.stringify(validClaims({ sub: "attacker" }))),
  );
  assert.equal(await verifyIdToken(`${head}.${forgedBody}.${sig}`, opts()), null);
});

test("alg none is rejected", async () => {
  const head = base64Url(new TextEncoder().encode(JSON.stringify({ alg: "none", kid: "test-kid" })));
  const body = base64Url(new TextEncoder().encode(JSON.stringify(validClaims())));
  assert.equal(await verifyIdToken(`${head}.${body}.`, opts()), null);
});

test("unknown kid is rejected", async () => {
  const token = await makeToken(validClaims(), { kid: "no-such-kid" });
  assert.equal(await verifyIdToken(token, opts()), null);
});

test("empty sub is rejected", async () => {
  const token = await makeToken(validClaims({ sub: "" }));
  assert.equal(await verifyIdToken(token, opts()), null);
});

test("garbage input is rejected, never throws", async () => {
  assert.equal(await verifyIdToken("not-a-jwt", opts()), null);
  assert.equal(await verifyIdToken("", opts()), null);
  assert.equal(await verifyIdToken(null, opts()), null);
});

// --- CodeRabbit PR #259 findings, fixed in PR-2 ---

test("unknown kid does not refetch JWKS inside the cooldown (Major)", async () => {
  let fetches = 0;
  const countingFetch = async (...args) => {
    fetches++;
    return jwksFetch(...args);
  };
  const forged = await makeToken(validClaims(), { kid: "forged-kid" });
  const o = { fetchFn: countingFetch, nowSeconds: NOW };
  assert.equal(await verifyIdToken(forged, o), null);
  assert.equal(fetches, 1); // first lookup loads the cache
  assert.equal(await verifyIdToken(forged, o), null);
  assert.equal(await verifyIdToken(forged, o), null);
  assert.equal(fetches, 1); // forged kids cannot burn quota
  // A valid token still verifies from the fresh cache, no download.
  const valid = await makeToken(validClaims());
  assert.deepEqual(await verifyIdToken(valid, o), { uid: "user-123" });
  assert.equal(fetches, 1);
  // After the cooldown a refetch is allowed again (key rotation pickup).
  const later = { fetchFn: countingFetch, nowSeconds: NOW + 61 };
  assert.equal(await verifyIdToken(forged, later), null);
  assert.equal(fetches, 2);
});

test("cache refresh swaps atomically; valid token works mid-refresh (Minor)", async () => {
  const valid = await makeToken(validClaims());
  assert.deepEqual(await verifyIdToken(valid, opts()), { uid: "user-123" });
  // Refresh triggered by an unknown kid after cooldown, with a slow fetch.
  let releaseFetch;
  const slowFetch = () =>
    new Promise((resolve) => {
      releaseFetch = () => resolve(jwksFetch());
    });
  const forged = await makeToken(validClaims(), { kid: "rotated-kid" });
  const refreshing = verifyIdToken(forged, {
    fetchFn: slowFetch,
    nowSeconds: NOW + 61,
  });
  // While the refresh is in flight the old keys must still serve.
  assert.deepEqual(
    await verifyIdToken(valid, { fetchFn: slowFetch, nowSeconds: NOW + 61 }),
    { uid: "user-123" },
  );
  releaseFetch();
  assert.equal(await refreshing, null); // rotated-kid not in JWKS
});

test("expiry is judged after key fetch, not at entry (Minor)", async () => {
  // Token expires 30s after NOW; the JWKS fetch "takes" until NOW+120,
  // past exp + 60s skew. Judged at entry it would pass; judged after
  // verify it must be rejected.
  let clock = NOW;
  const slowFetch = async (...args) => {
    clock = NOW + 120;
    return jwksFetch(...args);
  };
  const token = await makeToken(validClaims({ exp: NOW + 30 }));
  const result = await verifyIdToken(token, {
    fetchFn: slowFetch,
    nowSeconds: () => clock,
    nowMs: NOW * 1000,
  });
  assert.equal(result, null);
});

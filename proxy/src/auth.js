// Firebase ID token verification without Admin SDK or any secret.
// Rules: https://firebase.google.com/docs/auth/admin/verify-id-tokens
// (third-party JWT verification). Only Google's public keys are used.

export const FIREBASE_PROJECT_ID = "nudgy-8bd76";
export const JWKS_URL =
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";

const CLOCK_SKEW_SECONDS = 60;

// Isolate-level JWKS cache: kid -> CryptoKey.
let keyCache = new Map();
let cacheExpiresAt = 0;
let lastFetchAt = 0;
// Unknown-kid refetch cooldown (CodeRabbit PR #259, Major): without it,
// every forged token with a made-up kid forces a JWKS download + key
// import — unauthenticated quota burn. A genuine Google key rotation is
// picked up within this window; until then unknown kids get a plain 401.
const REFRESH_COOLDOWN_MS = 60_000;

function base64UrlDecode(segment) {
  const base64 = segment.replace(/-/g, "+").replace(/_/g, "/");
  const padded = base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), "=");
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

function parseJsonSegment(segment) {
  return JSON.parse(new TextDecoder().decode(base64UrlDecode(segment)));
}

async function fetchKeys(fetchFn, jwksUrl, nowMs) {
  lastFetchAt = nowMs;
  const response = await fetchFn(jwksUrl);
  if (!response.ok) throw new Error("jwks_fetch_failed");
  const body = await response.json();
  const maxAge = /max-age=(\d+)/.exec(response.headers.get("cache-control") || "");
  const ttlMs = maxAge ? Number(maxAge[1]) * 1000 : 3600_000;
  // Build the new key set fully, then swap atomically (CodeRabbit
  // PR #259, Minor): clearing first would let a concurrent request with
  // a valid token miss its key mid-import and get a false 401.
  const fresh = new Map();
  for (const jwk of body.keys || []) {
    if (!jwk.kid || jwk.kty !== "RSA") continue;
    const key = await crypto.subtle.importKey(
      "jwk",
      { kty: jwk.kty, n: jwk.n, e: jwk.e, alg: "RS256", ext: true },
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
      false,
      ["verify"],
    );
    fresh.set(jwk.kid, key);
  }
  keyCache = fresh;
  cacheExpiresAt = nowMs + ttlMs;
}

async function getKey(kid, fetchFn, jwksUrl, nowMs) {
  if (nowMs < cacheExpiresAt && keyCache.has(kid)) return keyCache.get(kid);
  if (nowMs - lastFetchAt < REFRESH_COOLDOWN_MS) {
    // Fresh cache + unknown kid, or a refetch just happened: no download.
    // A known kid keeps working from the (possibly just-stale) cache.
    return keyCache.get(kid) || null;
  }
  await fetchKeys(fetchFn, jwksUrl, nowMs);
  return keyCache.get(kid) || null;
}

/**
 * Verify a Firebase ID token. Returns { uid } on success, null on any
 * failure. Never throws for a bad token; failure reasons are deliberately
 * not exposed to callers (spec §2.5).
 *
 * Options exist for unit tests (injected fetch / clock / project); the
 * Worker itself always uses the defaults.
 */
export async function verifyIdToken(token, options = {}) {
  const {
    fetchFn = fetch,
    jwksUrl = JWKS_URL,
    projectId = FIREBASE_PROJECT_ID,
    nowSeconds,
    nowMs,
  } = options;
  const startMs =
    nowMs ?? (typeof nowSeconds === "number" ? nowSeconds * 1000 : Date.now());
  try {
    if (typeof token !== "string") return null;
    const parts = token.split(".");
    if (parts.length !== 3) return null;
    const header = parseJsonSegment(parts[0]);
    if (header.alg !== "RS256" || typeof header.kid !== "string") return null;

    const key = await getKey(header.kid, fetchFn, jwksUrl, startMs);
    if (!key) return null;

    const signed = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);
    const signature = base64UrlDecode(parts[2]);
    const valid = await crypto.subtle.verify(
      "RSASSA-PKCS1-v1_5",
      key,
      signature,
      signed,
    );
    if (!valid) return null;

    // Claims clock read after key fetch + signature verify, not at entry
    // (CodeRabbit PR #259, Minor): a token expiring during a slow JWKS
    // fetch must not gain extra life from the earlier timestamp.
    const nowSec =
      typeof nowSeconds === "function"
        ? nowSeconds()
        : (nowSeconds ?? Math.floor(Date.now() / 1000));
    const payload = parseJsonSegment(parts[1]);
    if (payload.aud !== projectId) return null;
    if (payload.iss !== `https://securetoken.google.com/${projectId}`) return null;
    if (typeof payload.sub !== "string" || payload.sub.length === 0) return null;
    if (typeof payload.exp !== "number" || payload.exp <= nowSec - CLOCK_SKEW_SECONDS) return null;
    if (typeof payload.iat !== "number" || payload.iat > nowSec + CLOCK_SKEW_SECONDS) return null;
    if (typeof payload.auth_time !== "number" || payload.auth_time > nowSec + CLOCK_SKEW_SECONDS) return null;
    return { uid: payload.sub };
  } catch {
    return null;
  }
}

/** Test hook: drop the isolate key cache between unit tests. */
export function _resetKeyCacheForTests() {
  keyCache = new Map();
  cacheExpiresAt = 0;
  lastFetchAt = 0;
}

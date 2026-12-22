// Firebase ID token verification without Admin SDK or any secret.
// Rules: https://firebase.google.com/docs/auth/admin/verify-id-tokens
// (third-party JWT verification). Only Google's public keys are used.

export const FIREBASE_PROJECT_ID = "nudgy-8bd76";
export const JWKS_URL =
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";

const CLOCK_SKEW_SECONDS = 60;

// Isolate-level JWKS cache: kid -> { key: CryptoKey, expiresAt: epoch ms }.
const keyCache = new Map();
let cacheExpiresAt = 0;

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

async function fetchKeys(fetchFn, jwksUrl) {
  const response = await fetchFn(jwksUrl);
  if (!response.ok) throw new Error("jwks_fetch_failed");
  const body = await response.json();
  const maxAge = /max-age=(\d+)/.exec(response.headers.get("cache-control") || "");
  const ttlMs = maxAge ? Number(maxAge[1]) * 1000 : 3600_000;
  cacheExpiresAt = Date.now() + ttlMs;
  keyCache.clear();
  for (const jwk of body.keys || []) {
    if (!jwk.kid || jwk.kty !== "RSA") continue;
    const key = await crypto.subtle.importKey(
      "jwk",
      { kty: jwk.kty, n: jwk.n, e: jwk.e, alg: "RS256", ext: true },
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
      false,
      ["verify"],
    );
    keyCache.set(jwk.kid, key);
  }
}

async function getKey(kid, fetchFn, jwksUrl) {
  if (Date.now() < cacheExpiresAt && keyCache.has(kid)) return keyCache.get(kid);
  await fetchKeys(fetchFn, jwksUrl);
  // Unknown kid after a fresh fetch: key rotation already covered by the
  // refetch above; still missing means the token is not Google-signed.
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
    nowSeconds = Math.floor(Date.now() / 1000),
  } = options;
  try {
    if (typeof token !== "string") return null;
    const parts = token.split(".");
    if (parts.length !== 3) return null;
    const header = parseJsonSegment(parts[0]);
    if (header.alg !== "RS256" || typeof header.kid !== "string") return null;

    const key = await getKey(header.kid, fetchFn, jwksUrl);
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

    const payload = parseJsonSegment(parts[1]);
    if (payload.aud !== projectId) return null;
    if (payload.iss !== `https://securetoken.google.com/${projectId}`) return null;
    if (typeof payload.sub !== "string" || payload.sub.length === 0) return null;
    if (typeof payload.exp !== "number" || payload.exp <= nowSeconds - CLOCK_SKEW_SECONDS) return null;
    if (typeof payload.iat !== "number" || payload.iat > nowSeconds + CLOCK_SKEW_SECONDS) return null;
    if (typeof payload.auth_time !== "number" || payload.auth_time > nowSeconds + CLOCK_SKEW_SECONDS) return null;
    return { uid: payload.sub };
  } catch {
    return null;
  }
}

/** Test hook: drop the isolate key cache between unit tests. */
export function _resetKeyCacheForTests() {
  keyCache.clear();
  cacheExpiresAt = 0;
}

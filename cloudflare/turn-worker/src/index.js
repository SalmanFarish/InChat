/**
 * Standalone Cloudflare Worker for InChat TURN credentials.
 * Deploy on a separate Cloudflare account with secrets:
 *   npx wrangler secret put TURN_KEY_ID
 *   npx wrangler secret put TURN_KEY_API_TOKEN
 */

const FIREBASE_JWKS_URL =
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";

let cachedJwks = null;
let cachedJwksExpiryMs = 0;

function base64UrlToUint8Array(str) {
  const padded = str.replace(/-/g, "+").replace(/_/g, "/") + "=".repeat((4 - (str.length % 4)) % 4);
  const bin = atob(padded);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) {
    bytes[i] = bin.charCodeAt(i);
  }
  return bytes;
}

function decodeJwtPart(part) {
  const bytes = base64UrlToUint8Array(part);
  return JSON.parse(new TextDecoder().decode(bytes));
}

async function getFirebaseJwks() {
  const now = Date.now();
  if (cachedJwks && now < cachedJwksExpiryMs) {
    return cachedJwks;
  }
  const res = await fetch(FIREBASE_JWKS_URL);
  if (!res.ok) {
    throw new Error("Failed to fetch Firebase JWKS");
  }
  const data = await res.json();
  cachedJwks = data.keys || [];
  cachedJwksExpiryMs = now + 60 * 60 * 1000;
  return cachedJwks;
}

async function verifyFirebaseToken(token, projectId) {
  const parts = token.split(".");
  if (parts.length !== 3) throw new Error("Malformed token");

  const [headerB64, payloadB64, sigB64] = parts;
  const header = decodeJwtPart(headerB64);
  const payload = decodeJwtPart(payloadB64);

  if (header.alg !== "RS256" || !header.kid) {
    throw new Error("Unsupported JWT algorithm");
  }

  const nowSec = Math.floor(Date.now() / 1000);
  if (!payload.exp || payload.exp <= nowSec) throw new Error("Token expired");
  if (payload.aud !== projectId) throw new Error("Invalid audience");
  if (payload.iss !== `https://securetoken.google.com/${projectId}`) {
    throw new Error("Invalid issuer");
  }
  if (!payload.sub) throw new Error("Missing subject");

  const jwks = await getFirebaseJwks();
  const jwk = jwks.find((k) => k.kid === header.kid);
  if (!jwk) throw new Error("Matching JWK not found");

  const cryptoKey = await crypto.subtle.importKey(
    "jwk",
    jwk,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["verify"]
  );

  const data = new TextEncoder().encode(`${headerB64}.${payloadB64}`);
  const signature = base64UrlToUint8Array(sigB64);
  const valid = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", cryptoKey, signature, data);
  if (!valid) throw new Error("Invalid signature");

  return payload;
}

function jsonResponse(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname !== "/turn-creds") {
      return jsonResponse({ error: "Not found" }, 404);
    }

    if (request.method !== "GET" && request.method !== "POST") {
      return jsonResponse({ error: "Method not allowed" }, 405);
    }

    if (!env.TURN_KEY_ID || !env.TURN_KEY_API_TOKEN) {
      return jsonResponse({ error: "TURN secrets not configured" }, 500);
    }

    const sourceIp = request.headers.get("CF-Connecting-IP") || "unknown";
    if (env.TURN_IP_LIMITER) {
      const ipLimit = await env.TURN_IP_LIMITER.limit({ key: "turn:" + sourceIp });
      if (!ipLimit.success) {
        return jsonResponse({ error: "Too many TURN requests. Please wait and try again." }, 429);
      }
    }

    const authHeader = request.headers.get("Authorization") || "";
    const token = authHeader.startsWith("Bearer ") ? authHeader.slice(7).trim() : "";
    if (!token) {
      return jsonResponse({ error: "Missing Authorization token" }, 401);
    }

    let payload;
    try {
      payload = await verifyFirebaseToken(token, env.FIREBASE_PROJECT_ID);
    } catch (err) {
      return jsonResponse({ error: err.message || "Unauthorized" }, 401);
    }

    if (env.TURN_UID_LIMITER) {
      const uidLimit = await env.TURN_UID_LIMITER.limit({ key: "turn:" + payload.sub });
      if (!uidLimit.success) {
        return jsonResponse({ error: "Too many TURN requests. Please wait and try again." }, 429);
      }
    }

    const cfRes = await fetch(
      `https://rtc.live.cloudflare.com/v1/turn/keys/${env.TURN_KEY_ID}/credentials/generate-ice-servers`,
      {
        method: "POST",
        headers: {
          Authorization: `Bearer ${env.TURN_KEY_API_TOKEN}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ ttl: 3600 }),
      }
    );

    if (!cfRes.ok) {
      const text = await cfRes.text();
      return jsonResponse({ error: "Cloudflare TURN request failed", detail: text }, 502);
    }

    const data = await cfRes.json();
    return jsonResponse(data, 200);
  },
};

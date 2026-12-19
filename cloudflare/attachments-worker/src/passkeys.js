import { PayloadTooLargeError, readRequestTextLimited } from "./bounded-request-body.js";

const DEFAULT_ANDROID_PACKAGE = "com.example.inchat";
const DEFAULT_ANDROID_SHA256 =
  "56:87:A9:79:2D:8F:7C:57:FE:00:74:84:D3:DB:94:FD:A3:96:2D:DE:63:1B:07:E5:86:3B:AA:F3:27:4F:10:AD";
const CHALLENGE_TTL_MS = 5 * 60 * 1000;
const MAX_PASSKEYS_PER_USER = 10;

function jsonResponse(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
    },
  });
}

export function base64UrlEncode(input) {
  const bytes = typeof input === "string"
    ? new TextEncoder().encode(input)
    : input instanceof Uint8Array
      ? input
      : new Uint8Array(input);
  let binary = "";
  for (let i = 0; i < bytes.length; i += 1) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}

export function base64UrlDecode(str) {
  if (typeof str !== "string" || !str.length) {
    throw new Error("Invalid base64url string.");
  }
  const padded = str.replace(/-/g, "+").replace(/_/g, "/") +
    "=".repeat((4 - (str.length % 4)) % 4);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

function parseSha256Fingerprints(env) {
  const raw = typeof env?.PASSKEY_ANDROID_SHA256_LIST === "string" && env.PASSKEY_ANDROID_SHA256_LIST.trim()
    ? env.PASSKEY_ANDROID_SHA256_LIST
    : DEFAULT_ANDROID_SHA256;
  return raw
    .split(",")
    .map((item) => item.trim().toUpperCase())
    .filter((item) => /^([0-9A-F]{2}:){31}[0-9A-F]{2}$/.test(item));
}

function sha256FingerprintToApkOrigin(fingerprint) {
  const hex = fingerprint.replace(/:/g, "");
  const bytes = new Uint8Array(32);
  for (let i = 0; i < 32; i += 1) {
    bytes[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16);
  }
  return "android:apk-key-hash:" + base64UrlEncode(bytes);
}

export function handleAssetLinksRequest(env) {
  const fingerprints = parseSha256Fingerprints(env);
  const body = [
    {
      relation: [
        "delegate_permission/common.handle_all_urls",
        "delegate_permission/common.get_login_creds",
      ],
      target: {
        namespace: "android_app",
        package_name: DEFAULT_ANDROID_PACKAGE,
        sha256_cert_fingerprints: fingerprints,
      },
    },
  ];
  return new Response(JSON.stringify(body, null, 2), {
    status: 200,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "public, max-age=300",
    },
  });
}

function getServiceAccountConfig(env) {
  if (env?.FIREBASE_SERVICE_ACCOUNT_JSON) {
    const parsed = JSON.parse(env.FIREBASE_SERVICE_ACCOUNT_JSON);
    return {
      clientEmail: String(parsed.client_email || "").trim(),
      privateKeyPem: String(parsed.private_key || "").trim(),
      projectId: String(parsed.project_id || "").trim(),
    };
  }
  return {
    clientEmail: String(env?.FIREBASE_CLIENT_EMAIL || "").trim(),
    privateKeyPem: String(env?.FIREBASE_PRIVATE_KEY || "").trim(),
    projectId: String(env?.FIREBASE_PROJECT_ID || "").trim(),
  };
}

async function importFirebaseRsaPrivateKey(privateKeyPem) {
  const normalized = privateKeyPem
    .replace(/\\n/g, "\n")
    .replace(/\\r/g, "")
    .replace(/\r/g, "");
  const match = normalized.match(/-----BEGIN PRIVATE KEY-----([\s\S]*?)-----END PRIVATE KEY-----/);
  if (!match) {
    throw new Error("FIREBASE_PRIVATE_KEY must be a PKCS#8 PEM private key.");
  }
  const pem = match[1].replace(/\s/g, "");
  const keyBytes = Uint8Array.from(atob(pem), (c) => c.charCodeAt(0));
  return crypto.subtle.importKey(
    "pkcs8",
    keyBytes,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
}

export async function mintFirebaseCustomToken(env, uid) {
  const { clientEmail, privateKeyPem } = getServiceAccountConfig(env);
  if (!clientEmail || !privateKeyPem) {
    throw new Error("Firebase service account credentials are not configured.");
  }
  const privateKey = await importFirebaseRsaPrivateKey(privateKeyPem);
  const now = Math.floor(Date.now() / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const payload = base64UrlEncode(JSON.stringify({
    iss: clientEmail,
    sub: clientEmail,
    aud: "https://identitytoolkit.googleapis.com/google.identity.identitytoolkit.v1.IdentityToolkit",
    iat: now,
    exp: now + 3600,
    uid,
  }));
  const unsigned = `${header}.${payload}`;
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    privateKey,
    new TextEncoder().encode(unsigned),
  );
  return `${unsigned}.${base64UrlEncode(new Uint8Array(signature))}`;
}

async function getChallengeHmacKey(env) {
  const secretSource =
    env?.PASSKEY_CHALLENGE_SECRET ||
    env?.FIREBASE_PRIVATE_KEY ||
    env?.FIREBASE_SERVICE_ACCOUNT_JSON;
  if (!secretSource || typeof secretSource !== "string") {
    throw new Error("Passkey challenge secret is not configured.");
  }
  const digest = await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode("inchat-passkey-hmac-v1:" + secretSource),
  );
  return crypto.subtle.importKey(
    "raw",
    digest,
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign", "verify"],
  );
}

export async function createSignedChallengeToken(env, claims) {
  const key = await getChallengeHmacKey(env);
  const payload = base64UrlEncode(JSON.stringify(claims));
  const sig = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(payload));
  return `${payload}.${base64UrlEncode(new Uint8Array(sig))}`;
}

export async function verifySignedChallengeToken(env, token) {
  if (typeof token !== "string" || !token.includes(".")) {
    throw new Error("Missing or malformed challenge token.");
  }
  const [payload, sigB64] = token.split(".");
  if (!payload || !sigB64) {
    throw new Error("Malformed challenge token.");
  }
  const key = await getChallengeHmacKey(env);
  const sigBytes = base64UrlDecode(sigB64);
  const valid = await crypto.subtle.verify(
    "HMAC",
    key,
    sigBytes,
    new TextEncoder().encode(payload),
  );
  if (!valid) {
    throw new Error("Invalid challenge token signature.");
  }
  const claims = JSON.parse(new TextDecoder().decode(base64UrlDecode(payload)));
  if (!claims || typeof claims.exp !== "number" || Date.now() > claims.exp) {
    throw new Error("Passkey challenge expired. Please try again.");
  }
  return claims;
}

// Minimal RFC 8949 CBOR decoder for WebAuthn attestationObject & COSE keys
export function decodeCbor(bytes) {
  const data = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  let offset = 0;

  function readUint(additional) {
    if (additional < 24) return additional;
    if (additional === 24) {
      const v = data[offset];
      offset += 1;
      return v;
    }
    if (additional === 25) {
      const v = (data[offset] << 8) | data[offset + 1];
      offset += 2;
      return v;
    }
    if (additional === 26) {
      const v =
        ((data[offset] << 24) >>> 0) +
        (data[offset + 1] << 16) +
        (data[offset + 2] << 8) +
        data[offset + 3];
      offset += 4;
      return v;
    }
    if (additional === 27) {
      let v = 0;
      for (let i = 0; i < 8; i += 1) {
        v = v * 256 + data[offset + i];
      }
      offset += 8;
      return v;
    }
    throw new Error("Unsupported CBOR integer encoding.");
  }

  function readItem() {
    if (offset >= data.length) {
      throw new Error("Unexpected end of CBOR data.");
    }
    const initial = data[offset];
    offset += 1;
    const major = initial >> 5;
    const additional = initial & 0x1f;

    if (major === 0) {
      return readUint(additional);
    }
    if (major === 1) {
      return -1 - readUint(additional);
    }
    if (major === 2) {
      const len = readUint(additional);
      const slice = data.slice(offset, offset + len);
      offset += len;
      return slice;
    }
    if (major === 3) {
      const len = readUint(additional);
      const slice = data.slice(offset, offset + len);
      offset += len;
      return new TextDecoder().decode(slice);
    }
    if (major === 4) {
      const len = readUint(additional);
      const arr = new Array(len);
      for (let i = 0; i < len; i += 1) {
        arr[i] = readItem();
      }
      return arr;
    }
    if (major === 5) {
      const len = readUint(additional);
      const map = new Map();
      for (let i = 0; i < len; i += 1) {
        const k = readItem();
        const v = readItem();
        map.set(k, v);
      }
      return map;
    }
    if (major === 6) {
      readUint(additional); // skip tag
      return readItem();
    }
    if (major === 7) {
      if (additional === 20) return false;
      if (additional === 21) return true;
      if (additional === 22) return null;
      if (additional === 23) return undefined;
      throw new Error("Unsupported CBOR simple value.");
    }
    throw new Error("Unsupported CBOR major type.");
  }

  return readItem();
}

export function coseKeyToJwk(coseMap) {
  if (!(coseMap instanceof Map)) {
    throw new Error("Invalid COSE public key.");
  }
  const kty = coseMap.get(1);
  const alg = coseMap.get(3);

  if (kty === 2 && alg === -7) {
    const crv = coseMap.get(-1);
    const x = coseMap.get(-2);
    const y = coseMap.get(-3);
    if (crv !== 1 || !(x instanceof Uint8Array) || !(y instanceof Uint8Array)) {
      throw new Error("Unsupported EC2 passkey curve or coordinates.");
    }
    return {
      alg: -7,
      jwk: {
        kty: "EC",
        crv: "P-256",
        x: base64UrlEncode(padLeftBytes(x, 32)),
        y: base64UrlEncode(padLeftBytes(y, 32)),
        ext: true,
      },
    };
  }

  if (kty === 3 && alg === -257) {
    const n = coseMap.get(-1);
    const e = coseMap.get(-2);
    if (!(n instanceof Uint8Array) || !(e instanceof Uint8Array)) {
      throw new Error("Invalid RSA passkey parameters.");
    }
    return {
      alg: -257,
      jwk: {
        kty: "RSA",
        n: base64UrlEncode(n),
        e: base64UrlEncode(e),
        ext: true,
      },
    };
  }

  throw new Error("Unsupported passkey algorithm. Only ES256 and RS256 are supported.");
}

function padLeftBytes(bytes, targetLen) {
  if (bytes.length === targetLen) return bytes;
  if (bytes.length > targetLen) {
    return bytes.slice(bytes.length - targetLen);
  }
  const out = new Uint8Array(targetLen);
  out.set(bytes, targetLen - bytes.length);
  return out;
}

export function derToP1363(derBytes, componentSize = 32) {
  const bytes = derBytes instanceof Uint8Array ? derBytes : new Uint8Array(derBytes);
  if (bytes.length < 8 || bytes[0] !== 0x30) {
    if (bytes.length === componentSize * 2) return bytes;
    throw new Error("Invalid ECDSA signature encoding.");
  }
  let offset = 2;
  if (bytes[1] & 0x80) {
    const lenBytes = bytes[1] & 0x7f;
    offset = 2 + lenBytes;
  }
  if (bytes[offset] !== 0x02) throw new Error("Invalid ECDSA R integer.");
  const rLen = bytes[offset + 1];
  const rStart = offset + 2;
  const rBytes = bytes.slice(rStart, rStart + rLen);
  offset = rStart + rLen;

  if (bytes[offset] !== 0x02) throw new Error("Invalid ECDSA S integer.");
  const sLen = bytes[offset + 1];
  const sStart = offset + 2;
  const sBytes = bytes.slice(sStart, sStart + sLen);

  const out = new Uint8Array(componentSize * 2);
  out.set(normalizeIntegerBytes(rBytes, componentSize), 0);
  out.set(normalizeIntegerBytes(sBytes, componentSize), componentSize);
  return out;
}

function normalizeIntegerBytes(bytes, size) {
  let start = 0;
  while (start < bytes.length - 1 && bytes[start] === 0) {
    start += 1;
  }
  const trimmed = bytes.slice(start);
  if (trimmed.length > size) {
    return trimmed.slice(trimmed.length - size);
  }
  const out = new Uint8Array(size);
  out.set(trimmed, size - trimmed.length);
  return out;
}

function constantTimeEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i += 1) {
    diff |= a[i] ^ b[i];
  }
  return diff === 0;
}

async function verifyRpIdHash(authData, rpId) {
  const rpIdHash = authData.slice(0, 32);
  const expected = new Uint8Array(
    await crypto.subtle.digest("SHA-256", new TextEncoder().encode(rpId)),
  );
  if (!constantTimeEqual(rpIdHash, expected)) {
    throw new Error("RP ID hash mismatch.");
  }
}

function getAllowedOrigins(env, rpId) {
  const origins = new Set([`https://${rpId}`]);
  for (const fp of parseSha256Fingerprints(env)) {
    origins.add(sha256FingerprintToApkOrigin(fp));
  }
  return origins;
}

function validateClientData(clientDataB64, expectedType, expectedChallenge, env, rpId) {
  const rawBytes = base64UrlDecode(clientDataB64);
  const clientData = JSON.parse(new TextDecoder().decode(rawBytes));
  if (!clientData || clientData.type !== expectedType) {
    throw new Error("Unexpected WebAuthn clientData type.");
  }
  if (clientData.challenge !== expectedChallenge) {
    throw new Error("Passkey challenge mismatch.");
  }
  const allowedOrigins = getAllowedOrigins(env, rpId);
  if (!allowedOrigins.has(clientData.origin)) {
    throw new Error("Untrusted passkey origin: " + String(clientData.origin || ""));
  }
  return rawBytes;
}

export async function handlePasskeyRegisterOptions(request, env, user, adminAuth, adminDatabaseRequest) {
  const rpId = new URL(request.url).hostname;
  const challengeBytes = crypto.getRandomValues(new Uint8Array(32));
  const challenge = base64UrlEncode(challengeBytes);
  const nonce = base64UrlEncode(crypto.getRandomValues(new Uint8Array(16)));

  const [userProfile, existingMap] = await Promise.all([
    adminDatabaseRequest(env, adminAuth.token, `users/${encodeURIComponent(user.uid)}`).catch(() => null),
    adminDatabaseRequest(env, adminAuth.token, `passkeys/byUser/${encodeURIComponent(user.uid)}`).catch(() => null),
  ]);

  const existingEntries = existingMap && typeof existingMap === "object" ? Object.values(existingMap) : [];
  if (existingEntries.length >= MAX_PASSKEYS_PER_USER) {
    return jsonResponse({ error: "You have reached the maximum number of passkeys for this account." }, 400);
  }

  const username = typeof userProfile?.username === "string" && userProfile.username.trim()
    ? userProfile.username.trim()
    : user.uid;
  const displayName = typeof userProfile?.displayName === "string" && userProfile.displayName.trim()
    ? userProfile.displayName.trim()
    : username;

  const excludeCredentials = existingEntries
    .map((entry) => entry?.id)
    .filter((id) => typeof id === "string" && id.length > 0)
    .map((id) => ({ type: "public-key", id }));

  const challengeToken = await createSignedChallengeToken(env, {
    type: "register",
    uid: user.uid,
    challenge,
    nonce,
    rpId,
    exp: Date.now() + CHALLENGE_TTL_MS,
  });

  return jsonResponse({
    challengeToken,
    publicKey: {
      rp: { id: rpId, name: "InChat" },
      user: {
        id: base64UrlEncode(user.uid),
        name: username,
        displayName,
      },
      challenge,
      pubKeyCredParams: [
        { type: "public-key", alg: -7 },
        { type: "public-key", alg: -257 },
      ],
      timeout: 60000,
      attestation: "none",
      excludeCredentials,
      authenticatorSelection: {
        residentKey: "required",
        requireResidentKey: true,
        userVerification: "required",
      },
    },
  });
}

export async function handlePasskeyRegisterVerify(request, env, user, adminAuth, adminDatabaseRequest) {
  try {
  let raw;
  try {
    raw = await readRequestTextLimited(request, 32 * 1024);
  } catch (error) {
    if (error instanceof PayloadTooLargeError) {
      return jsonResponse({ error: "Passkey payload is too large." }, 413);
    }
    return jsonResponse({ error: "Invalid passkey registration request." }, 400);
  }

  let body;
  try {
    body = JSON.parse(raw);
  } catch (_) {
    return jsonResponse({ error: "Invalid passkey JSON." }, 400);
  }

  const rpId = new URL(request.url).hostname;
  const challengeClaims = await verifySignedChallengeToken(env, body?.challengeToken);
  if (challengeClaims.type !== "register" || challengeClaims.uid !== user.uid || challengeClaims.rpId !== rpId) {
    return jsonResponse({ error: "Invalid registration challenge." }, 400);
  }

  const credential = body?.credential;
  const response = credential?.response;
  if (!credential || !response?.clientDataJSON || !response?.attestationObject) {
    return jsonResponse({ error: "Incomplete passkey registration data." }, 400);
  }

  validateClientData(
    response.clientDataJSON,
    "webauthn.create",
    challengeClaims.challenge,
    env,
    rpId,
  );

  const attestationMap = decodeCbor(base64UrlDecode(response.attestationObject));
  const authData = attestationMap instanceof Map ? attestationMap.get("authData") : null;
  if (!(authData instanceof Uint8Array) || authData.length < 55) {
    return jsonResponse({ error: "Invalid passkey attestation data." }, 400);
  }

  await verifyRpIdHash(authData, rpId);
  const flags = authData[32];
  const userPresent = (flags & 0x01) !== 0;
  const attestedCredData = (flags & 0x40) !== 0;
  if (!userPresent || !attestedCredData) {
    return jsonResponse({ error: "Passkey attestation flags invalid." }, 400);
  }

  const signCount =
    ((authData[33] << 24) >>> 0) +
    (authData[34] << 16) +
    (authData[35] << 8) +
    authData[36];
  const credIdLen = (authData[53] << 8) | authData[54];
  if (55 + credIdLen >= authData.length) {
    return jsonResponse({ error: "Malformed attested credential ID." }, 400);
  }
  const credIdBytes = authData.slice(55, 55 + credIdLen);
  const credId = base64UrlEncode(credIdBytes);
  const coseKey = decodeCbor(authData.slice(55 + credIdLen));
  const { alg, jwk } = coseKeyToJwk(coseKey);

  const existingById = await adminDatabaseRequest(
    env,
    adminAuth.token,
    `passkeys/byCredentialId/${encodeURIComponent(credId)}`,
  ).catch(() => null);
  if (existingById && existingById.uid && existingById.uid !== user.uid) {
    return jsonResponse({ error: "This passkey is already registered to another account." }, 409);
  }

  const now = Date.now();
  const label = typeof body?.label === "string" && body.label.trim()
    ? body.label.trim().slice(0, 48)
    : "Android passkey";

  await Promise.all([
    adminDatabaseRequest(
      env,
      adminAuth.token,
      `passkeys/byUser/${encodeURIComponent(user.uid)}/${encodeURIComponent(credId)}`,
      "PUT",
      {
        id: credId,
        label,
        alg,
        signCount,
        createdAt: now,
        lastUsedAt: now,
      },
    ),
    adminDatabaseRequest(
      env,
      adminAuth.token,
      `passkeys/byCredentialId/${encodeURIComponent(credId)}`,
      "PUT",
      {
        uid: user.uid,
        alg,
        publicKeyJwk: jwk,
        signCount,
        lastNonce: challengeClaims.nonce,
        createdAt: now,
        lastUsedAt: now,
      },
    ),
  ]);

  return jsonResponse({
    success: true,
    passkey: {
      id: credId,
      label,
      createdAt: now,
      lastUsedAt: now,
    },
  });
  } catch (error) {
    return jsonResponse({
      error: error?.message || "Passkey registration verification failed.",
    }, 400);
  }
}

export async function handlePasskeyLoginOptions(request, env) {
  const sourceIp = request.headers.get("CF-Connecting-IP") || "unknown";
  if (env.RECOVERY_IP_LIMITER) {
    const ipLimit = await env.RECOVERY_IP_LIMITER.limit({ key: "passkey-opt:" + sourceIp });
    if (!ipLimit.success) {
      return jsonResponse({ error: "Too many sign-in attempts. Please wait and try again." }, 429);
    }
  }

  const rpId = new URL(request.url).hostname;
  const challenge = base64UrlEncode(crypto.getRandomValues(new Uint8Array(32)));
  const nonce = base64UrlEncode(crypto.getRandomValues(new Uint8Array(16)));
  const challengeToken = await createSignedChallengeToken(env, {
    type: "login",
    challenge,
    nonce,
    rpId,
    exp: Date.now() + CHALLENGE_TTL_MS,
  });

  return jsonResponse({
    challengeToken,
    publicKey: {
      challenge,
      rpId,
      timeout: 60000,
      userVerification: "required",
      allowCredentials: [],
    },
  });
}

export async function handlePasskeyLoginVerify(request, env, adminAuth, adminDatabaseRequest) {
  try {
  const sourceIp = request.headers.get("CF-Connecting-IP") || "unknown";
  if (env.RECOVERY_IP_LIMITER) {
    const ipLimit = await env.RECOVERY_IP_LIMITER.limit({ key: "passkey-ver:" + sourceIp });
    if (!ipLimit.success) {
      return jsonResponse({ error: "Too many sign-in attempts. Please wait and try again." }, 429);
    }
  }

  let raw;
  try {
    raw = await readRequestTextLimited(request, 32 * 1024);
  } catch (error) {
    if (error instanceof PayloadTooLargeError) {
      return jsonResponse({ error: "Passkey payload is too large." }, 413);
    }
    return jsonResponse({ error: "Invalid passkey sign-in request." }, 400);
  }

  let body;
  try {
    body = JSON.parse(raw);
  } catch (_) {
    return jsonResponse({ error: "Invalid passkey JSON." }, 400);
  }

  const rpId = new URL(request.url).hostname;
  const challengeClaims = await verifySignedChallengeToken(env, body?.challengeToken);
  if (challengeClaims.type !== "login" || challengeClaims.rpId !== rpId) {
    return jsonResponse({ error: "Invalid sign-in challenge." }, 400);
  }

  const credential = body?.credential;
  const response = credential?.response;
  const rawCredId = typeof credential?.id === "string" && credential.id
    ? credential.id
    : (typeof credential?.rawId === "string" ? credential.rawId : "");

  if (!rawCredId || !response?.clientDataJSON || !response?.authenticatorData || !response?.signature) {
    return jsonResponse({ error: "Incomplete passkey assertion." }, 400);
  }

  if (!/^[A-Za-z0-9_-]{8,512}$/.test(rawCredId)) {
    return jsonResponse({ error: "Invalid passkey credential ID." }, 400);
  }

  const record = await adminDatabaseRequest(
    env,
    adminAuth.token,
    `passkeys/byCredentialId/${encodeURIComponent(rawCredId)}`,
  ).catch(() => null);

  if (!record || typeof record !== "object" || typeof record.uid !== "string" || !record.publicKeyJwk) {
    return jsonResponse({ error: "This passkey is not recognized. Sign in with your password or Google account." }, 401);
  }

  const userProfile = await adminDatabaseRequest(
    env,
    adminAuth.token,
    `users/${encodeURIComponent(record.uid)}`,
  ).catch(() => null);
  if (!userProfile || typeof userProfile !== "object" || !userProfile.username) {
    return jsonResponse({ error: "The account linked to this passkey no longer exists." }, 401);
  }

  if (record.lastNonce && record.lastNonce === challengeClaims.nonce) {
    return jsonResponse({ error: "Passkey challenge was already used." }, 401);
  }

  const clientDataBytes = validateClientData(
    response.clientDataJSON,
    "webauthn.get",
    challengeClaims.challenge,
    env,
    rpId,
  );

  const authData = base64UrlDecode(response.authenticatorData);
  if (authData.length < 37) {
    return jsonResponse({ error: "Invalid authenticator data." }, 400);
  }
  await verifyRpIdHash(authData, rpId);

  const flags = authData[32];
  if ((flags & 0x01) === 0) {
    return jsonResponse({ error: "User presence not verified." }, 401);
  }

  const newSignCount =
    ((authData[33] << 24) >>> 0) +
    (authData[34] << 16) +
    (authData[35] << 8) +
    authData[36];
  const prevSignCount = Number(record.signCount || 0);
  if (prevSignCount > 0 && newSignCount > 0 && newSignCount <= prevSignCount) {
    return jsonResponse({ error: "Passkey signature counter mismatch." }, 401);
  }

  const clientDataHash = new Uint8Array(await crypto.subtle.digest("SHA-256", clientDataBytes));
  const signedPayload = new Uint8Array(authData.length + clientDataHash.length);
  signedPayload.set(authData, 0);
  signedPayload.set(clientDataHash, authData.length);

  const sigBytes = base64UrlDecode(response.signature);
  let verified = false;
  if (record.alg === -7) {
    const publicKey = await crypto.subtle.importKey(
      "jwk",
      record.publicKeyJwk,
      { name: "ECDSA", namedCurve: "P-256" },
      false,
      ["verify"],
    );
    const p1363Sig = derToP1363(sigBytes, 32);
    verified = await crypto.subtle.verify(
      { name: "ECDSA", hash: "SHA-256" },
      publicKey,
      p1363Sig,
      signedPayload,
    );
  } else if (record.alg === -257) {
    const publicKey = await crypto.subtle.importKey(
      "jwk",
      record.publicKeyJwk,
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
      false,
      ["verify"],
    );
    verified = await crypto.subtle.verify(
      { name: "RSASSA-PKCS1-v1_5" },
      publicKey,
      sigBytes,
      signedPayload,
    );
  }

  if (!verified) {
    return jsonResponse({ error: "Passkey signature verification failed." }, 401);
  }

  const now = Date.now();
  await Promise.all([
    adminDatabaseRequest(
      env,
      adminAuth.token,
      `passkeys/byCredentialId/${encodeURIComponent(rawCredId)}`,
      "PATCH",
      {
        signCount: newSignCount,
        lastNonce: challengeClaims.nonce,
        lastUsedAt: now,
      },
    ),
    adminDatabaseRequest(
      env,
      adminAuth.token,
      `passkeys/byUser/${encodeURIComponent(record.uid)}/${encodeURIComponent(rawCredId)}`,
      "PATCH",
      {
        signCount: newSignCount,
        lastUsedAt: now,
      },
    ).catch(() => null),
  ]);

  const customToken = await mintFirebaseCustomToken(env, record.uid);
  return jsonResponse({ customToken, uid: record.uid }, 200);
  } catch (error) {
    return jsonResponse({
      error: error?.message || "Passkey sign-in verification failed.",
    }, 400);
  }
}

export async function handlePasskeyList(env, user, adminAuth, adminDatabaseRequest) {
  const map = await adminDatabaseRequest(
    env,
    adminAuth.token,
    `passkeys/byUser/${encodeURIComponent(user.uid)}`,
  ).catch(() => null);

  const items = map && typeof map === "object"
    ? Object.values(map)
        .filter((item) => item && typeof item.id === "string")
        .map((item) => ({
          id: item.id,
          label: typeof item.label === "string" && item.label.trim() ? item.label : "Passkey",
          createdAt: Number(item.createdAt || 0),
          lastUsedAt: Number(item.lastUsedAt || 0),
        }))
        .sort((a, b) => b.createdAt - a.createdAt)
    : [];

  return jsonResponse({ passkeys: items }, 200);
}

export async function handlePasskeyDelete(env, user, credId, adminAuth, adminDatabaseRequest) {
  if (!credId || !/^[A-Za-z0-9_-]{8,512}$/.test(credId)) {
    return jsonResponse({ error: "Invalid passkey ID." }, 400);
  }
  const existing = await adminDatabaseRequest(
    env,
    adminAuth.token,
    `passkeys/byCredentialId/${encodeURIComponent(credId)}`,
  ).catch(() => null);
  if (existing && typeof existing === "object" && existing.uid && existing.uid !== user.uid) {
    return jsonResponse({ error: "Forbidden." }, 403);
  }
  await Promise.all([
    adminDatabaseRequest(
      env,
      adminAuth.token,
      `passkeys/byUser/${encodeURIComponent(user.uid)}/${encodeURIComponent(credId)}`,
      "DELETE",
    ).catch(() => null),
    adminDatabaseRequest(
      env,
      adminAuth.token,
      `passkeys/byCredentialId/${encodeURIComponent(credId)}`,
      "DELETE",
    ).catch(() => null),
  ]);
  return jsonResponse({ success: true }, 200);
}

import test from "node:test";
import assert from "node:assert/strict";
import {
  base64UrlEncode,
  coseKeyToJwk,
  createSignedChallengeToken,
  decodeCbor,
  derToP1363,
  handleAssetLinksRequest,
  verifySignedChallengeToken,
} from "../src/passkeys.js";

test("handleAssetLinksRequest returns com.example.inchat and SHA-256 fingerprint", async () => {
  const res = handleAssetLinksRequest({
    PASSKEY_ANDROID_SHA256_LIST:
      "56:87:A9:79:2D:8F:7C:57:FE:00:74:84:D3:DB:94:FD:A3:96:2D:DE:63:1B:07:E5:86:3B:AA:F3:27:4F:10:AD",
  });
  assert.equal(res.status, 200);
  const body = await res.json();
  assert.equal(body[0].target.package_name, "com.example.inchat");
  assert.equal(
    body[0].target.sha256_cert_fingerprints[0],
    "56:87:A9:79:2D:8F:7C:57:FE:00:74:84:D3:DB:94:FD:A3:96:2D:DE:63:1B:07:E5:86:3B:AA:F3:27:4F:10:AD",
  );
  assert.ok(body[0].relation.includes("delegate_permission/common.get_login_creds"));
});

test("createSignedChallengeToken and verifySignedChallengeToken round-trip", async () => {
  const env = { PASSKEY_CHALLENGE_SECRET: "unit-test-secret" };
  const token = await createSignedChallengeToken(env, {
    type: "login",
    challenge: "abc123",
    nonce: "nonce1",
    rpId: "icy-base-2bc4.s91670002.workers.dev",
    exp: Date.now() + 60_000,
  });
  const verified = await verifySignedChallengeToken(env, token);
  assert.equal(verified.challenge, "abc123");
  assert.equal(verified.type, "login");
});

test("decodeCbor and coseKeyToJwk parse ES256 COSE key", () => {
  const x = new Uint8Array(32).fill(0x11);
  const y = new Uint8Array(32).fill(0x22);
  // CBOR map(5): { 1: 2, 3: -7, -1: 1, -2: x(32), -3: y(32) }
  const cbor = new Uint8Array([
    0xa5,
    0x01, 0x02,
    0x03, 0x26,
    0x20, 0x01,
    0x21, 0x58, 0x20, ...x,
    0x22, 0x58, 0x20, ...y,
  ]);
  const decoded = decodeCbor(cbor);
  const { alg, jwk } = coseKeyToJwk(decoded);
  assert.equal(alg, -7);
  assert.equal(jwk.kty, "EC");
  assert.equal(jwk.crv, "P-256");
  assert.equal(jwk.x, base64UrlEncode(x));
  assert.equal(jwk.y, base64UrlEncode(y));
});

test("derToP1363 converts ASN.1 DER ECDSA signature to 64-byte raw format", () => {
  const r = new Uint8Array(32).fill(0x0a);
  const s = new Uint8Array(32).fill(0x0b);
  const der = new Uint8Array([
    0x30, 68,
    0x02, 32, ...r,
    0x02, 32, ...s,
  ]);
  const p1363 = derToP1363(der, 32);
  assert.equal(p1363.length, 64);
  assert.deepEqual(p1363.slice(0, 32), r);
  assert.deepEqual(p1363.slice(32), s);
});

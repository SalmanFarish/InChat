import test from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import worker from "../src/index.js";
import { MediaStorageDurableObject, MAX_MEDIA_BYTES } from "../src/media-storage.js";

class TestStorage {
  constructor() {
    this.database = new DatabaseSync(":memory:");
    this.alarm = null;
    this.sql = {
      exec: (query, ...bindings) => {
        const normalized = query.trim();
        if (/^(CREATE|DROP|ALTER)\b/i.test(normalized)) {
          this.database.exec(query);
          return { toArray: () => [] };
        }
        const statement = this.database.prepare(query);
        if (/^(SELECT|WITH)\b/i.test(normalized)) {
          return { toArray: () => statement.all(...bindings) };
        }
        statement.run(...bindings);
        return { toArray: () => [] };
      },
    };
  }

  transactionSync(callback) {
    this.database.exec("BEGIN IMMEDIATE");
    try {
      const result = callback();
      this.database.exec("COMMIT");
      return result;
    } catch (error) {
      this.database.exec("ROLLBACK");
      throw error;
    }
  }

  async getAlarm() { return this.alarm; }
  async setAlarm(value) { this.alarm = value instanceof Date ? value.getTime() : value; }
  async deleteAlarm() { this.alarm = null; }
  async deleteAll() {
    this.database.close();
    this.database = new DatabaseSync(":memory:");
    this.alarm = null;
  }
}

class TestMediaNamespace {
  constructor(env) {
    this.env = env;
    this.objects = new Map();
  }
  idFromName(name) { return { name }; }
  get(id) {
    let entry = this.objects.get(id.name);
    if (!entry) {
      const storage = new TestStorage();
      const object = new MediaStorageDurableObject({ id, storage }, this.env);
      entry = { object, storage };
      this.objects.set(id.name, entry);
    }
    return {
      fetch: (input, init) => entry.object.fetch(
        input instanceof Request ? input : new Request(input, init),
      ),
      object: entry.object,
      storage: entry.storage,
    };
  }
}

function makeEnv(overrides = {}) {
  const env = {
    FIREBASE_WEB_API_KEY: "test-web-api-key",
    FIREBASE_DATABASE_URL: "https://example-default-rtdb.firebaseio.com",
    OLM_MAILBOX_RETENTION_MS: String(7 * 24 * 60 * 60 * 1000),
    ...overrides,
  };
  env.MEDIA_STORE = new TestMediaNamespace(env);
  return env;
}

function withMockAuth(uid, fn) {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async (input) => {
    const url = String(input);
    if (url.startsWith("https://identitytoolkit.googleapis.com/")) {
      return new Response(JSON.stringify({ users: [{ localId: uid }] }), { status: 200 });
    }
    throw new Error("Unexpected network call: " + url);
  };
  return Promise.resolve()
    .then(fn)
    .finally(() => {
      globalThis.fetch = originalFetch;
    });
}

test("rejects unencrypted media Content-Types on PUT /v1/media", async () => {
  const env = makeEnv();
  await withMockAuth("alice", async () => {
    const res = await worker.fetch(
      new Request("https://worker.example/v1/media", {
        method: "PUT",
        headers: {
          Authorization: "Bearer token",
          "Content-Type": "image/jpeg",
        },
        body: new Uint8Array(32),
      }),
      env,
      {},
    );
    assert.equal(res.status, 415);
  });
});

test("rejects payloads smaller than 16 bytes or larger than 24 MiB", async () => {
  const env = makeEnv();
  await withMockAuth("alice", async () => {
    const tooSmall = await worker.fetch(
      new Request("https://worker.example/v1/media", {
        method: "PUT",
        headers: {
          Authorization: "Bearer token",
          "Content-Type": "application/octet-stream",
        },
        body: new Uint8Array(8),
      }),
      env,
      {},
    );
    assert.equal(tooSmall.status, 400);

    const tooLarge = await worker.fetch(
      new Request("https://worker.example/v1/media", {
        method: "PUT",
        headers: {
          Authorization: "Bearer token",
          "Content-Type": "application/octet-stream",
          "Content-Length": String(MAX_MEDIA_BYTES + 1),
        },
        body: new Uint8Array(32),
      }),
      env,
      {},
    );
    assert.equal(tooLarge.status, 413);
  });
});

test("stores multi-chunk encrypted media and serves exact bytes + sha256 on GET", async () => {
  const env = makeEnv();
  const payload = new Uint8Array(2 * 1024 * 1024 + 512); // ~2.0 MiB -> 3 SQLite chunks
  for (let i = 0; i < payload.length; i += 4096) {
    payload[i] = (i >> 12) & 0xff;
  }

  await withMockAuth("alice", async () => {
    const putRes = await worker.fetch(
      new Request("https://worker.example/v1/media", {
        method: "PUT",
        headers: {
          Authorization: "Bearer token",
          "Content-Type": "application/octet-stream",
        },
        body: payload,
      }),
      env,
      {},
    );
    assert.equal(putRes.status, 201);
    const meta = await putRes.json();
    assert.match(meta.mediaId, /^[a-f0-9]{32}$/);
    assert.equal(meta.sizeBytes, payload.length);
    assert.match(meta.sha256, /^[a-f0-9]{64}$/);
    assert.ok(meta.expiresAt > Date.now());

    const stub = env.MEDIA_STORE.get(env.MEDIA_STORE.idFromName(meta.mediaId));
    const chunkCount = stub.storage.sql.exec("SELECT COUNT(*) AS c FROM media_chunks").toArray()[0].c;
    assert.equal(chunkCount, 3);

    const getRes = await worker.fetch(
      new Request(`https://worker.example/v1/media/${meta.mediaId}`, {
        method: "GET",
        headers: { Authorization: "Bearer token" },
      }),
      env,
      {},
    );
    assert.equal(getRes.status, 200);
    assert.equal(getRes.headers.get("Content-Type"), "application/octet-stream");
    assert.equal(getRes.headers.get("X-InChat-Ciphertext-Sha256"), meta.sha256);
    const downloaded = new Uint8Array(await getRes.arrayBuffer());
    assert.deepEqual(downloaded, payload);
  });
});

test("only the owner can DELETE /v1/media/:mediaId and alarm purges storage", async () => {
  const env = makeEnv();
  const payload = new Uint8Array(64).fill(7);
  let mediaId;

  await withMockAuth("alice", async () => {
    const putRes = await worker.fetch(
      new Request("https://worker.example/v1/media", {
        method: "PUT",
        headers: {
          Authorization: "Bearer token",
          "Content-Type": "application/octet-stream",
        },
        body: payload,
      }),
      env,
      {},
    );
    mediaId = (await putRes.json()).mediaId;
  });

  await withMockAuth("bob", async () => {
    const delRes = await worker.fetch(
      new Request(`https://worker.example/v1/media/${mediaId}`, {
        method: "DELETE",
        headers: { Authorization: "Bearer token" },
      }),
      env,
      {},
    );
    assert.equal(delRes.status, 403);
  });

  const stub = env.MEDIA_STORE.get(env.MEDIA_STORE.idFromName(mediaId));
  await stub.object.alarm();

  await withMockAuth("alice", async () => {
    const getAfterExpiry = await worker.fetch(
      new Request(`https://worker.example/v1/media/${mediaId}`, {
        method: "GET",
        headers: { Authorization: "Bearer token" },
      }),
      env,
      {},
    );
    assert.equal(getAfterExpiry.status, 404);
  });
});

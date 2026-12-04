import test from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import worker from "../src/index.js";
import { OlmDeviceMailboxDurableObject, processOlmMailboxRequest } from "../src/olm-mailbox.js";

const RETENTION = 60 * 60 * 1000;
const envelope = JSON.stringify({
  encryptionVersion: 1,
  algorithm: "olm",
  senderDeviceId: "alice-device",
  recipientDeviceId: "bob-device",
  sessionId: "session-1",
  ciphertext: "AQID",
});
const deliveryId = "a".repeat(64);

class TestStorage {
  constructor() {
    this.database = new DatabaseSync(":memory:");
    this.alarm = null;
    this.sql = {
      exec: (query, ...bindings) => {
        const normalized = query.trim();
        if (/^PRAGMA\b/i.test(normalized)) {
          const statement = this.database.prepare(query);
          return { toArray: () => statement.all(...bindings) };
        }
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
}

class TestMailboxNamespace {
  constructor(env) {
    this.env = env;
    this.objects = new Map();
  }
  idFromName(name) { return { name }; }
  get(id) {
    let object = this.objects.get(id.name);
    if (!object) {
      object = new OlmDeviceMailboxDurableObject(
        { id, storage: new TestStorage() },
        this.env,
      );
      this.objects.set(id.name, object);
    }
    return { fetch: (request) => object.fetch(request), object };
  }
}

function directDelivery(overrides = {}) {
  return {
    acceptedAt: Date.now(),
    retentionMillis: RETENTION,
    deliveryId,
    messageId: "message-1",
    senderUid: "alice",
    senderDeviceId: "alice-device",
    recipientUid: "bob",
    recipientDeviceId: "bob-device",
    envelope,
    conversationType: "direct",
    conversationId: "alice_bob",
    conversationPeerUserId: "bob",
    senderSequence: 7,
    ...overrides,
  };
}

function req(path, method = "GET", body = undefined) {
  return new Request("https://mailbox.test" + path, {
    method,
    headers: body === undefined ? {} : { "Content-Type": "application/json" },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
  });
}

async function json(response) { return response.json(); }

function makeEnvironment() {
  const env = { OLM_MAILBOX_RETENTION_MS: String(RETENTION) };
  const namespace = new TestMailboxNamespace(env);
  env.OLM_MAILBOX = namespace;
  return { env, namespace };
}

function published(deviceId) {
  return { schemaVersion: 1, deviceId, ed25519IdentityKey: "public-identity-key" };
}

function metadataValue(database, path) {
  const parts = path.split("/");
  if (parts[0] === "chats" && parts.length === 3) {
    const root = database.get("chats/" + parts[1]);
    return root && typeof root === "object" ? root[parts[2]] ?? null : null;
  }
  if (parts[0] === "chats" && parts.length === 2) {
    throw new Error("Whole chat root reads are forbidden in this fixture.");
  }
  return database.get(path) ?? null;
}

function workerFixture(overrides = {}) {
  const { env, namespace } = makeEnvironment();
  const database = new Map([
    ["chats/alice_bob", { participantA: "alice", participantB: "bob" }],
    ["deviceKeys/alice/alice-device", published("alice-device")],
    ["deviceKeys/bob/bob-device", published("bob-device")],
  ]);
  for (const [key, value] of Object.entries(overrides)) database.set(key, value);
  const adminDatabaseRequest = async (_env, token, path) => {
    assert.equal(token, "admin-token");
    return structuredClone(metadataValue(database, path));
  };
  const dispatch = (path, method = "GET", body = undefined, uid = "alice", now = Date.now()) =>
    processOlmMailboxRequest({
      request: req(path, method, body),
      env,
      uid,
      adminToken: "admin-token",
      adminDatabaseRequest,
      now,
    });
  return { env, namespace, database, dispatch };
}

function apiEnqueueBody(overrides = {}) {
  return {
    deliveryId,
    messageId: "message-1",
    recipientUid: "bob",
    recipientDeviceId: "bob-device",
    senderDeviceId: "alice-device",
    envelope,
    conversationType: "direct",
    conversationId: "alice_bob",
    conversationPeerUserId: "bob",
    senderSequence: 7,
    ...overrides,
  };
}

test("authenticated direct enqueue stores ciphertext in the recipient-device mailbox", async () => {
  const state = workerFixture();
  const response = await state.dispatch("/v1/olm/mailbox/enqueue", "POST", apiEnqueueBody());
  assert.equal(response.status, 200);
  assert.equal((await json(response)).accepted, true);

  const inbox = await state.dispatch("/v1/olm/mailbox/inbox?deviceId=bob-device", "GET", undefined, "bob");
  assert.equal(inbox.status, 200);
  const page = await json(inbox);
  assert.equal(page.items.length, 1);
  assert.equal(page.items[0].envelope, envelope);
  assert.equal(page.items[0].senderUid, "alice");
  assert.equal(page.items[0].conversationId, "alice_bob");
  assert.equal(page.items[0].senderSequence, 7);
});

test("legacy enqueue payloads remain accepted without sender sequence", async () => {
  const state = workerFixture();
  const legacyBody = apiEnqueueBody();
  delete legacyBody.senderSequence;
  const response = await state.dispatch("/v1/olm/mailbox/enqueue", "POST", legacyBody);
  assert.equal(response.status, 200);
  const inbox = await state.dispatch("/v1/olm/mailbox/inbox?deviceId=bob-device", "GET", undefined, "bob");
  const item = (await json(inbox)).items[0];
  assert.equal(Object.prototype.hasOwnProperty.call(item, "senderSequence"), false);
});

test("exact enqueue retries preserve the original server expiry", async () => {
  const state = workerFixture();
  const acceptedAt = Date.now();
  const body = apiEnqueueBody();
  const first = await state.dispatch("/v1/olm/mailbox/enqueue", "POST", body, "alice", acceptedAt);
  const second = await state.dispatch("/v1/olm/mailbox/enqueue", "POST", body, "alice", acceptedAt + 5000);
  assert.equal(first.status, 200);
  assert.equal(second.status, 200);
  const firstPayload = await json(first);
  const secondPayload = await json(second);
  assert.equal(secondPayload.duplicate, true);
  assert.equal(secondPayload.expiresAt, firstPayload.expiresAt);
});

test("an exact retry re-stages an acknowledged delivery so a lost sender ACK can be recovered", async () => {
  const state = workerFixture();
  const body = apiEnqueueBody();
  assert.equal((await state.dispatch("/v1/olm/mailbox/enqueue", "POST", body)).status, 200);

  const acknowledged = await state.dispatch(
    "/v1/olm/mailbox/acknowledge?deviceId=bob-device",
    "POST",
    { deliveryId },
    "bob",
  );
  assert.equal(acknowledged.status, 200);

  const inboxDelete = await state.dispatch(
    "/v1/olm/mailbox/inbox/" + deliveryId + "?deviceId=bob-device",
    "DELETE",
    { acceptedAt: Date.now(), retentionMillis: RETENTION },
    "bob",
  );
  assert.equal(inboxDelete.status, 204);

  // Match OlmDeliveryAckProcessor's interruption point: relay ACK has been
  // consumed, but the sender has not yet committed its Room receipt.
  const lostAck = await state.dispatch(
    "/v1/olm/mailbox/acks/" + deliveryId + "?deviceId=alice-device",
    "DELETE",
    undefined,
    "alice",
  );
  assert.equal(lostAck.status, 204);

  const retry = await state.dispatch("/v1/olm/mailbox/enqueue", "POST", body);
  assert.equal(retry.status, 200);
  const retryPayload = await json(retry);
  assert.equal(retryPayload.accepted, true);
  assert.equal(retryPayload.replayedAfterAck, true);

  const inbox = await state.dispatch(
    "/v1/olm/mailbox/inbox?deviceId=bob-device",
    "GET",
    undefined,
    "bob",
  );
  assert.equal((await json(inbox)).items.length, 1);

  const repeatedAck = await state.dispatch(
    "/v1/olm/mailbox/acknowledge?deviceId=bob-device",
    "POST",
    { deliveryId },
    "bob",
  );
  assert.equal(repeatedAck.status, 200);
  const senderAcks = await state.dispatch(
    "/v1/olm/mailbox/acks?deviceId=alice-device",
    "GET",
    undefined,
    "alice",
  );
  assert.equal((await json(senderAcks)).items.length, 1);
});

test("delivery ID reuse with changed ciphertext is rejected", async () => {
  const state = workerFixture();
  const body = apiEnqueueBody();
  assert.equal((await state.dispatch("/v1/olm/mailbox/enqueue", "POST", body)).status, 200);
  const changedEnvelope = JSON.stringify({ ...JSON.parse(envelope), sessionId: "changed" });
  const conflict = await state.dispatch("/v1/olm/mailbox/enqueue", "POST", {
    ...body,
    envelope: changedEnvelope,
  });
  assert.equal(conflict.status, 409);

  const sequenceConflict = await state.dispatch("/v1/olm/mailbox/enqueue", "POST", {
    ...body,
    senderSequence: 8,
  });
  assert.equal(sequenceConflict.status, 409);
});

test("mailbox rejects blocked conversations and unpublished recipient devices", async () => {
  const blocked = workerFixture({ ["blockedUsers/alice/bob"]: { uid: "bob" } });
  assert.equal(
    (await blocked.dispatch("/v1/olm/mailbox/enqueue", "POST", apiEnqueueBody())).status,
    403,
  );

  const revoked = workerFixture();
  revoked.database.delete("deviceKeys/bob/bob-device");
  assert.equal(
    (await revoked.dispatch("/v1/olm/mailbox/enqueue", "POST", apiEnqueueBody())).status,
    404,
  );
});

test("group enqueue requires an exact current membership snapshot and epoch", async () => {
  const groupId = "group-123";
  const chat = {
    type: "group",
    members: { alice: "admin", bob: "member" },
    cryptoMembership: { epoch: 4, members: { alice: "admin", bob: "member" } },
  };
  const state = workerFixture({ ["chats/" + groupId]: chat });
  const groupEnvelope = JSON.stringify({ ...JSON.parse(envelope) });
  const body = {
    deliveryId,
    messageId: "group-message-1",
    recipientUid: "bob",
    recipientDeviceId: "bob-device",
    senderDeviceId: "alice-device",
    envelope: groupEnvelope,
    conversationType: "group",
    conversationId: groupId,
    groupId,
    membershipEpoch: 4,
  };
  assert.equal((await state.dispatch("/v1/olm/mailbox/enqueue", "POST", body)).status, 200);
  assert.equal((await state.dispatch("/v1/olm/mailbox/enqueue", "POST", {
    ...body,
    deliveryId: "b".repeat(64),
    membershipEpoch: 3,
  })).status, 409);
});

test("internal delivery lookup returns routing metadata without ciphertext", async () => {
  const state = workerFixture();
  assert.equal((await state.dispatch("/v1/olm/mailbox/enqueue", "POST", apiEnqueueBody())).status, 200);
  const mailbox = state.namespace.get(state.namespace.idFromName("bob:bob-device"));
  const response = await mailbox.fetch(req("/delivery/" + deliveryId));
  assert.equal(response.status, 200);
  const payload = await json(response);
  assert.equal(payload.delivery.deliveryId, deliveryId);
  assert.equal(payload.delivery.senderUid, "alice");
  assert.equal(payload.delivery.recipientUid, "bob");
  assert.equal(payload.delivery.conversationType, "direct");
  assert.equal(payload.delivery.status, "pending");
  assert.match(payload.delivery.envelopeSha256, /^[a-f0-9]{64}$/);
  assert.equal(Object.prototype.hasOwnProperty.call(payload.delivery, "envelope"), false);
});

test("ACK commits the sender receipt before atomically clearing recipient ciphertext", async () => {
  const state = workerFixture();
  assert.equal((await state.dispatch("/v1/olm/mailbox/enqueue", "POST", apiEnqueueBody())).status, 200);

  const recipientMailbox = state.namespace.get(state.namespace.idFromName("bob:bob-device"));
  const acknowledge = await state.dispatch(
    "/v1/olm/mailbox/acknowledge?deviceId=bob-device",
    "POST",
    { deliveryId },
    "bob",
  );
  assert.equal(acknowledge.status, 200);
  assert.equal((await json(acknowledge)).acknowledged, true);

  const senderAcks = await state.dispatch(
    "/v1/olm/mailbox/acks?deviceId=alice-device",
    "GET",
    undefined,
    "alice",
  );
  assert.equal(senderAcks.status, 200);
  assert.equal((await json(senderAcks)).items[0].deliveryId, deliveryId);

  const stored = recipientMailbox.object.sql.exec(
    "SELECT status,envelope,byte_size FROM deliveries WHERE delivery_id = ?",
    deliveryId,
  ).toArray()[0];
  assert.equal(stored.status, "acked");
  assert.equal(stored.envelope, null);
  assert.equal(stored.byte_size, 0);
  const inboxAfterAck = await json(await recipientMailbox.fetch(req("/inbox")));
  assert.equal(inboxAfterAck.items.length, 0);

  // Existing follow-up DELETE remains idempotent for app versions already
  // making the second request.
  const removed = await state.dispatch(
    "/v1/olm/mailbox/inbox/" + deliveryId + "?deviceId=bob-device",
    "DELETE",
    { acceptedAt: Date.now(), retentionMillis: RETENTION },
    "bob",
  );
  assert.equal(removed.status, 204);
  const removedAck = await state.dispatch(
    "/v1/olm/mailbox/acks/" + deliveryId + "?deviceId=alice-device",
    "DELETE",
    undefined,
    "alice",
  );
  assert.equal(removedAck.status, 204);
});

test("sender Durable Object supports exact ACK point lookup", async () => {
  const state = workerFixture();
  assert.equal((await state.dispatch("/v1/olm/mailbox/enqueue", "POST", apiEnqueueBody())).status, 200);
  assert.equal((await state.dispatch(
    "/v1/olm/mailbox/acknowledge?deviceId=bob-device",
    "POST",
    { deliveryId },
    "bob",
  )).status, 200);

  const senderMailbox = state.namespace.get(state.namespace.idFromName("alice:alice-device"));
  const lookup = await senderMailbox.fetch(req("/ack/" + deliveryId));
  assert.equal(lookup.status, 200);
  const payload = await json(lookup);
  assert.deepEqual(payload.acknowledgement, {
    deliveryId,
    messageId: "message-1",
    senderUid: "alice",
    senderDeviceId: "alice-device",
    recipientUid: "bob",
    recipientDeviceId: "bob-device",
    acknowledgedAt: payload.acknowledgement.acknowledgedAt,
  });

  const otherDevice = state.namespace.get(state.namespace.idFromName("alice:alice-companion"));
  assert.equal((await otherDevice.fetch(req("/ack/" + deliveryId))).status, 404);
});

test("mailbox pagination uses bounded stable cursors", async () => {
  const { namespace } = makeEnvironment();
  const mailbox = namespace.get(namespace.idFromName("bob:bob-device"));
  for (let i = 1; i <= 3; i += 1) {
    const body = directDelivery({
      deliveryId: i.toString(16).padStart(64, "0"),
      messageId: "message-" + i,
    });
    assert.equal((await mailbox.fetch(req("/enqueue", "POST", body))).status, 200);
  }
  const first = await json(await mailbox.fetch(req("/inbox?limit=2")));
  assert.equal(first.items.length, 2);
  assert.ok(first.nextCursor);
  const second = await json(await mailbox.fetch(req("/inbox?limit=2&cursor=" + first.nextCursor)));
  assert.equal(second.items.length, 1);
  assert.equal(second.nextCursor, null);
});

test("per-device queue cap rejects new ciphertext without evicting existing deliveries", async () => {
  const { namespace } = makeEnvironment();
  const mailbox = namespace.get(namespace.idFromName("bob:bob-device"));
  for (let i = 1; i <= 200; i += 1) {
    const body = directDelivery({
      deliveryId: i.toString(16).padStart(64, "0"),
      messageId: "message-" + i,
    });
    assert.equal((await mailbox.fetch(req("/enqueue", "POST", body))).status, 200);
  }
  const overflow = directDelivery({
    deliveryId: "f".repeat(64),
    messageId: "overflow-message",
  });
  const rejected = await mailbox.fetch(req("/enqueue", "POST", overflow));
  assert.equal(rejected.status, 503);
  assert.equal((await json(rejected)).retryable, true);

  // A durable sender ACK immediately releases pending queue capacity.
  const firstDeliveryId = "1".padStart(64, "0");
  const acknowledged = await mailbox.fetch(req("/acknowledge", "POST", {
    deliveryId: firstDeliveryId,
    acceptedAt: Date.now(),
    retentionMillis: RETENTION,
  }));
  assert.equal(acknowledged.status, 200);
  const acknowledgedRow = mailbox.object.sql.exec(
    "SELECT status,envelope,byte_size FROM deliveries WHERE delivery_id = ?",
    firstDeliveryId,
  ).toArray()[0];
  assert.equal(acknowledgedRow.status, "acked");
  assert.equal(acknowledgedRow.envelope, null);
  assert.equal(acknowledgedRow.byte_size, 0);

  const acceptedAfterAck = directDelivery({
    deliveryId: "e".repeat(64),
    messageId: "message-after-ack",
  });
  assert.equal((await mailbox.fetch(req("/enqueue", "POST", acceptedAfterAck))).status, 200);
  assert.equal((await json(await mailbox.fetch(req("/inbox?limit=50")))).items.length, 50);
});

test("acknowledged deliveries keep expiry scheduled and can restore a lost sender ACK", async () => {
  const originalNow = Date.now;
  let fakeNow = 2_000_000;
  Date.now = () => fakeNow;
  try {
    const { namespace } = makeEnvironment();
    const recipient = namespace.get(namespace.idFromName("bob:bob-device"));
    const sender = namespace.get(namespace.idFromName("alice:alice-device"));
    assert.equal((await recipient.fetch(req("/enqueue", "POST", directDelivery()))).status, 200);
    const originalExpiry = await recipient.object.ctx.storage.getAlarm();
    assert.equal(originalExpiry, fakeNow + RETENTION);

    const ackBody = { deliveryId, acceptedAt: fakeNow, retentionMillis: RETENTION };
    assert.equal((await recipient.fetch(req("/acknowledge", "POST", ackBody))).status, 200);
    assert.equal((await json(await sender.fetch(req("/acks")))).items.length, 1);

    const ackedRow = recipient.object.sql.exec(
      "SELECT status,envelope,byte_size,cleanup_at FROM deliveries WHERE delivery_id = ?",
      deliveryId,
    ).toArray()[0];
    assert.equal(ackedRow.status, "acked");
    assert.equal(ackedRow.envelope, null);
    assert.equal(ackedRow.byte_size, 0);
    assert.equal(ackedRow.cleanup_at, originalExpiry);

    // Simulate the sender removing its ACK but crashing before its Room
    // receipt is committed. Retrying the same immutable enqueue re-stages
    // ciphertext, allowing receiver-ledger deduplication and a fresh ACK.
    assert.equal((await sender.fetch(req("/acks/" + deliveryId, "DELETE"))).status, 204);
    assert.equal((await recipient.fetch(req("/enqueue", "POST", directDelivery()))).status, 200);
    const replayed = recipient.object.sql.exec(
      "SELECT status,envelope FROM deliveries WHERE delivery_id = ?",
      deliveryId,
    ).toArray()[0];
    assert.equal(replayed.status, "pending");
    assert.equal(replayed.envelope, envelope);

    const replayAck = await recipient.fetch(req("/acknowledge", "POST", ackBody));
    assert.equal(replayAck.status, 200);
    assert.equal((await json(await sender.fetch(req("/acks")))).items.length, 1);

    await recipient.object.ctx.storage.deleteAlarm();
    await recipient.object.scheduleNextAlarm();
    assert.equal(await recipient.object.ctx.storage.getAlarm(), originalExpiry);

    fakeNow += RETENTION + 1;
    await recipient.object.alarm();
    const expired = recipient.object.sql.exec(
      "SELECT status,envelope FROM deliveries WHERE delivery_id = ?",
      deliveryId,
    ).toArray()[0];
    assert.equal(expired.status, "expired");
    assert.equal(expired.envelope, null);
  } finally {
    Date.now = originalNow;
  }
});

test("expiry removes ciphertext, keeps a temporary idempotency tombstone, then cleans it", async () => {
  const originalNow = Date.now;
  let fakeNow = 1_000_000;
  Date.now = () => fakeNow;
  try {
    const { namespace } = makeEnvironment();
    const mailbox = namespace.get(namespace.idFromName("bob:bob-device"));
    assert.equal((await mailbox.fetch(req("/enqueue", "POST", directDelivery()))).status, 200);

    fakeNow += RETENTION + 1;
    await mailbox.object.alarm();
    const tombstone = mailbox.object.sql.exec(
      "SELECT status,envelope,byte_size FROM deliveries WHERE delivery_id = ?",
      deliveryId,
    ).toArray()[0];
    assert.equal(tombstone.status, "expired");
    assert.equal(tombstone.envelope, null);
    assert.equal(tombstone.byte_size, 0);

    fakeNow += RETENTION + 1;
    await mailbox.object.alarm();
    assert.equal(mailbox.object.sql.exec(
      "SELECT delivery_id FROM deliveries WHERE delivery_id = ?",
      deliveryId,
    ).toArray().length, 0);
  } finally {
    Date.now = originalNow;
  }
});

test("owner can purge ciphertext and ACKs for a revoked device mailbox", async () => {
  const state = workerFixture();
  assert.equal(
    (await state.dispatch("/v1/olm/mailbox/enqueue", "POST", apiEnqueueBody())).status,
    200,
  );
  assert.equal(
    (await state.dispatch(
      "/v1/olm/mailbox/acknowledge?deviceId=bob-device",
      "POST",
      { deliveryId },
      "bob",
    )).status,
    200,
  );

  // Put both a pending inbound envelope and an ACK into Bob's mailbox,
  // then revoke Bob's published key before the owner cleanup operation.
  const reverseDeliveryId = "b".repeat(64);
  const reverseEnvelope = JSON.stringify({
    ...JSON.parse(envelope),
    senderDeviceId: "bob-device",
    recipientDeviceId: "alice-device",
  });
  const reverseBody = apiEnqueueBody({
    deliveryId: reverseDeliveryId,
    messageId: "message-2",
    recipientUid: "alice",
    recipientDeviceId: "alice-device",
    senderDeviceId: "bob-device",
    envelope: reverseEnvelope,
    conversationPeerUserId: "alice",
  });
  assert.equal(
    (await state.dispatch("/v1/olm/mailbox/enqueue", "POST", reverseBody, "bob")).status,
    200,
  );
  assert.equal(
    (await state.dispatch(
      "/v1/olm/mailbox/acknowledge?deviceId=alice-device",
      "POST",
      { deliveryId: reverseDeliveryId },
      "alice",
    )).status,
    200,
  );

  // Purging remains available after another device has revoked this device's
  // public key. Authentication still binds the operation to bob.
  state.database.delete("deviceKeys/bob/bob-device");
  const purged = await state.dispatch(
    "/v1/olm/mailbox/device?deviceId=bob-device",
    "DELETE",
    undefined,
    "bob",
  );
  assert.equal(purged.status, 200);
  assert.deepEqual(await json(purged), { purged: true });

  const recipientMailbox = state.namespace.objects.get("bob:bob-device");
  assert.equal(recipientMailbox.sql.exec(
    "SELECT COUNT(*) AS total FROM deliveries",
  ).toArray()[0].total, 0);
  assert.equal(recipientMailbox.sql.exec(
    "SELECT COUNT(*) AS total FROM acknowledgements",
  ).toArray()[0].total, 0);
  assert.equal(recipientMailbox.ctx.storage.alarm, null);
});

test("revoked-device purge works without a retention value or Firebase admin token", async () => {
  const state = workerFixture();
  assert.equal(
    (await state.dispatch("/v1/olm/mailbox/enqueue", "POST", apiEnqueueBody())).status,
    200,
  );
  delete state.env.OLM_MAILBOX_RETENTION_MS;

  const purged = await processOlmMailboxRequest({
    request: req("/v1/olm/mailbox/device?deviceId=bob-device", "DELETE"),
    env: state.env,
    uid: "bob",
    adminToken: null,
    adminDatabaseRequest: async () => {
      throw new Error("Purge must not access Firebase metadata.");
    },
  });
  assert.equal(purged.status, 200);
  assert.deepEqual(await json(purged), { purged: true });

  const mailbox = state.namespace.objects.get("bob:bob-device");
  assert.equal(mailbox.sql.exec(
    "SELECT COUNT(*) AS total FROM deliveries",
  ).toArray()[0].total, 0);
});

test("mailbox routes return a stable code when a device is no longer published", async () => {
  const state = workerFixture();
  const validEnqueue = await state.dispatch(
    "/v1/olm/mailbox/enqueue",
    "POST",
    apiEnqueueBody(),
  );
  assert.equal(validEnqueue.status, 200);

  state.database.delete("deviceKeys/bob/bob-device");
  const cases = [
    [
      "/v1/olm/mailbox/inbox?deviceId=bob-device",
      "GET",
      undefined,
      "bob",
      "Recipient device is no longer published.",
    ],
    [
      "/v1/olm/mailbox/acknowledge?deviceId=bob-device",
      "POST",
      { deliveryId },
      "bob",
      "Recipient device is no longer published.",
    ],
    [
      "/v1/olm/mailbox/inbox/" + deliveryId + "?deviceId=bob-device",
      "DELETE",
      undefined,
      "bob",
      "Recipient device is no longer published.",
    ],
    [
      "/v1/olm/mailbox/acks?deviceId=bob-device",
      "GET",
      undefined,
      "bob",
      "Sender device is no longer published.",
    ],
    [
      "/v1/olm/mailbox/acks/" + deliveryId + "?deviceId=bob-device",
      "DELETE",
      undefined,
      "bob",
      "Sender device is no longer published.",
    ],
  ];

  for (const [path, method, body, uid, expectedMessage] of cases) {
    const response = await state.dispatch(path, method, body, uid);
    assert.equal(response.status, 404, path);
    const payload = await json(response);
    assert.equal(payload.code, "device_not_published", path);
    assert.equal(payload.error, expectedMessage, path);
  }
});

test("mailbox purge derives the account namespace from authentication", async () => {
  const state = workerFixture();
  assert.equal(
    (await state.dispatch("/v1/olm/mailbox/enqueue", "POST", apiEnqueueBody())).status,
    200,
  );

  // Alice can only purge alice:bob-device, never Bob's bob:bob-device.
  const purged = await state.dispatch(
    "/v1/olm/mailbox/device?deviceId=bob-device",
    "DELETE",
    undefined,
    "alice",
  );
  assert.equal(purged.status, 200);

  const inbox = await state.dispatch(
    "/v1/olm/mailbox/inbox?deviceId=bob-device",
    "GET",
    undefined,
    "bob",
  );
  assert.equal(inbox.status, 200);
  assert.equal((await json(inbox)).items.length, 1);
});

test("mailbox purge refuses to erase a currently published device", async () => {
  const state = workerFixture();
  const response = await state.dispatch(
    "/v1/olm/mailbox/device?deviceId=alice-device",
    "DELETE",
    undefined,
    "alice",
  );
  assert.equal(response.status, 409);
  assert.equal((await json(response)).code, "device_still_published");
});

test("retired mailbox rejects a late authorized enqueue after purge", async () => {
  const state = workerFixture();
  const mailbox = state.namespace.get(state.namespace.idFromName("bob:bob-device"));

  const purged = await mailbox.fetch(req("/purge", "DELETE"));
  assert.equal(purged.status, 200);
  assert.equal((await json(purged)).purged, true);

  // Simulate an enqueue that passed outer metadata authorization before
  // revocation, but only reaches the Durable Object after its purge completed.
  const lateDelivery = {
    ...apiEnqueueBody(),
    senderUid: "alice",
    retentionMillis: RETENTION,
    acceptedAt: Date.now(),
  };
  const lateEnqueue = await mailbox.fetch(req("/enqueue", "POST", lateDelivery));
  assert.equal(lateEnqueue.status, 410);
  assert.equal((await json(lateEnqueue)).code, "device_mailbox_retired");

  const inbox = await mailbox.fetch(req("/inbox"));
  assert.equal((await json(inbox)).items.length, 0);
});

test("retired sender mailbox rejects late acknowledgement records", async () => {
  const state = workerFixture();
  const mailbox = state.namespace.get(state.namespace.idFromName("alice:alice-device"));

  const purged = await mailbox.fetch(req("/purge", "DELETE"));
  assert.equal(purged.status, 200);

  const lateAcknowledgement = await mailbox.fetch(req("/ack-record", "POST", {
    acknowledgedAt: Date.now(),
    deliveryId,
    messageId: "message-1",
    recipientDeviceId: "bob-device",
    recipientUid: "bob",
    retentionMillis: RETENTION,
    senderDeviceId: "alice-device",
    senderUid: "alice",
  }));
  assert.equal(lateAcknowledgement.status, 410);
  assert.equal((await json(lateAcknowledgement)).code, "device_mailbox_retired");

  const acknowledgements = await mailbox.fetch(req("/acks"));
  assert.equal((await json(acknowledgements)).items.length, 0);
});

test("public ACK route returns the terminal code when the sender mailbox is retired", async () => {
  const state = workerFixture();
  assert.equal(
    (await state.dispatch("/v1/olm/mailbox/enqueue", "POST", apiEnqueueBody())).status,
    200,
  );

  const senderMailbox = state.namespace.get(state.namespace.idFromName("alice:alice-device"));
  assert.equal((await senderMailbox.fetch(req("/purge", "DELETE"))).status, 200);

  const acknowledgement = await state.dispatch(
    "/v1/olm/mailbox/acknowledge?deviceId=bob-device",
    "POST",
    { deliveryId },
    "bob",
  );
  assert.equal(acknowledgement.status, 410);
  assert.equal((await json(acknowledgement)).code, "device_mailbox_retired");
});

test("mailbox purge rejects missing, duplicate, and malformed device IDs", async () => {
  const state = workerFixture();
  for (const path of [
    "/v1/olm/mailbox/device",
    "/v1/olm/mailbox/device?deviceId=bob-device&deviceId=other",
    "/v1/olm/mailbox/device?deviceId=bad%2Fdevice",
    "/v1/olm/mailbox/device?deviceId=bob-device&accountUid=alice",
  ]) {
    const response = await state.dispatch(path, "DELETE", undefined, "bob");
    assert.equal(response.status, 400, path);
  }
});

test("Worker mailbox routes apply IP throttling before requiring Firebase authentication", async () => {
  let ipCalls = 0;
  const throttled = await worker.fetch(
    req("/v1/olm/mailbox/inbox?deviceId=bob-device"),
    {
      OLM_PUSH_IP_LIMITER: {
        limit: async () => {
          ipCalls += 1;
          return { success: false };
        },
      },
      FIREBASE_WEB_API_KEY: "test-api-key",
    },
  );
  assert.equal(throttled.status, 429);
  assert.equal(ipCalls, 1);

  const unauthenticated = await worker.fetch(
    req("/v1/olm/mailbox/inbox?deviceId=bob-device"),
    {
      OLM_PUSH_IP_LIMITER: { limit: async () => ({ success: true }) },
      FIREBASE_WEB_API_KEY: "test-api-key",
    },
  );
  assert.equal(unauthenticated.status, 401);
});

test("mailbox routes fail closed until an explicit retention policy is configured", async () => {
  const state = workerFixture();
  delete state.env.OLM_MAILBOX_RETENTION_MS;
  const response = await state.dispatch(
    "/v1/olm/mailbox/inbox?deviceId=bob-device",
    "GET",
    undefined,
    "bob",
  );
  assert.equal(response.status, 503);
});

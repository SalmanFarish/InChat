import test from "node:test";
import assert from "node:assert/strict";
import {
  DEFAULT_OLM_INBOX_RETENTION_MS,
  isFirebaseOlmInboxItemExpired,
  purgeExpiredFirebaseOlmInbox,
} from "../src/olm-inbox-expiry.js";

test("isFirebaseOlmInboxItemExpired enforces 7-day retention only on valid createdAt", () => {
  const now = 1_700_000_000_000;
  assert.equal(
    isFirebaseOlmInboxItemExpired(
      { createdAt: now - DEFAULT_OLM_INBOX_RETENTION_MS },
      now,
      DEFAULT_OLM_INBOX_RETENTION_MS,
    ),
    true,
  );
  assert.equal(
    isFirebaseOlmInboxItemExpired(
      { createdAt: now - DEFAULT_OLM_INBOX_RETENTION_MS + 1 },
      now,
      DEFAULT_OLM_INBOX_RETENTION_MS,
    ),
    false,
  );
  assert.equal(
    isFirebaseOlmInboxItemExpired({}, now, DEFAULT_OLM_INBOX_RETENTION_MS),
    false,
  );
});

test("purgeExpiredFirebaseOlmInbox deletes only expired deliveries from Firebase RTDB", async () => {
  const now = 1_700_000_000_000;
  const expiredTs = now - DEFAULT_OLM_INBOX_RETENTION_MS - 1000;
  const freshTs = now - 60_000;
  const deletedPaths = [];

  const db = {
    olmInbox: {
      u1: {
        d1: {
          del_expired: { createdAt: expiredTs, messageId: "m1" },
          del_fresh: { createdAt: freshTs, messageId: "m2" },
          del_legacy: { messageId: "m3" },
        },
      },
    },
  };

  async function mockAdminRequest(_env, _token, path, method = "GET", _body = undefined, query = "") {
    if (method === "DELETE") {
      deletedPaths.push(path);
      return null;
    }
    if (path === "olmInbox" && query === "shallow=true") {
      return { u1: true };
    }
    if (path === "olmInbox/u1" && query === "shallow=true") {
      return { d1: true };
    }
    if (path === "olmInbox/u1/d1") {
      return db.olmInbox.u1.d1;
    }
    return null;
  }

  const result = await purgeExpiredFirebaseOlmInbox({
    env: { OLM_MAILBOX_RETENTION_MS: String(DEFAULT_OLM_INBOX_RETENTION_MS) },
    adminToken: "token",
    adminDatabaseRequest: mockAdminRequest,
    nowMs: now,
  });

  assert.deepEqual(result, { checkedDevices: 1, deletedCount: 1 });
  assert.deepEqual(deletedPaths, ["olmInbox/u1/d1/del_expired"]);
});

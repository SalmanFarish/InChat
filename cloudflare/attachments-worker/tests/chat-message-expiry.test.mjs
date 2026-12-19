import test from "node:test";
import assert from "node:assert/strict";
import {
  DEFAULT_CHAT_MESSAGE_RETENTION_MS,
  isChatMessageExpired,
  purgeExpiredChatMessages,
} from "../src/chat-message-expiry.js";

test("isChatMessageExpired enforces 7-day retention only on valid positive timestamps", () => {
  const now = 1_700_000_000_000;
  assert.equal(
    isChatMessageExpired(
      { timestamp: now - DEFAULT_CHAT_MESSAGE_RETENTION_MS },
      now,
      DEFAULT_CHAT_MESSAGE_RETENTION_MS,
    ),
    true,
  );
  assert.equal(
    isChatMessageExpired(
      { timestamp: now - DEFAULT_CHAT_MESSAGE_RETENTION_MS + 1 },
      now,
      DEFAULT_CHAT_MESSAGE_RETENTION_MS,
    ),
    false,
  );
  assert.equal(
    isChatMessageExpired({ timestamp: 0 }, now, DEFAULT_CHAT_MESSAGE_RETENTION_MS),
    false,
  );
  assert.equal(
    isChatMessageExpired({}, now, DEFAULT_CHAT_MESSAGE_RETENTION_MS),
    false,
  );
});

test("purgeExpiredChatMessages deletes only expired messages across chats", async () => {
  const now = 1_700_000_000_000;
  const expiredTs = now - DEFAULT_CHAT_MESSAGE_RETENTION_MS - 5000;
  const freshTs = now - 60_000;
  const deletedPaths = [];
  const queriesSeen = [];

  async function mockAdminRequest(_env, _token, path, method = "GET", _body = undefined, query = "") {
    if (method === "DELETE") {
      deletedPaths.push(path);
      return null;
    }
    if (path === "chats" && query === "shallow=true") {
      return { chat_1: true, chat_2: true, chat_err: true };
    }
    if (path === "chats/chat_1/messages") {
      queriesSeen.push(query);
      return {
        m_old: { timestamp: expiredTs, senderId: "u1" },
        m_fresh: { timestamp: freshTs, senderId: "u2" },
        m_zero: { timestamp: 0, senderId: "u1" },
      };
    }
    if (path === "chats/chat_2/messages") {
      queriesSeen.push(query);
      return {};
    }
    if (path === "chats/chat_err/messages") {
      throw new Error("Simulated transient error");
    }
    return null;
  }

  const result = await purgeExpiredChatMessages({
    env: {},
    adminToken: "token",
    adminDatabaseRequest: mockAdminRequest,
    nowMs: now,
  });

  assert.deepEqual(result, { checkedChats: 3, deletedCount: 1, failedChats: 1 });
  assert.deepEqual(deletedPaths, ["chats/chat_1/messages/m_old"]);
  assert.ok(queriesSeen.every((q) => q.includes("orderBy=%22timestamp%22") && q.includes("endAt=")));
});

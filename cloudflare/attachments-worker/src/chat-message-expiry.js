export const DEFAULT_CHAT_MESSAGE_RETENTION_MS = 7 * 24 * 60 * 60 * 1000;

async function mapLimited(items, concurrency, mapper) {
  const results = new Array(items.length);
  let nextIndex = 0;
  const workerCount = Math.min(items.length, Math.max(1, Math.floor(concurrency)));

  await Promise.all(
    Array.from({ length: workerCount }, async () => {
      while (nextIndex < items.length) {
        const index = nextIndex;
        nextIndex += 1;
        results[index] = await mapper(items[index], index);
      }
    }),
  );

  return results;
}

export function resolveChatMessageRetentionMs(env) {
  const raw = env?.CHAT_MESSAGE_RETENTION_MS;
  if (typeof raw === "string" && /^\d+$/.test(raw)) {
    const parsed = Number(raw);
    if (Number.isSafeInteger(parsed) && parsed > 0) {
      return parsed;
    }
  }
  return DEFAULT_CHAT_MESSAGE_RETENTION_MS;
}

export function isChatMessageExpired(message, nowMs, retentionMs) {
  if (!message || typeof message !== "object") return false;
  const ts = message.timestamp;
  if (typeof ts !== "number" || !Number.isFinite(ts) || ts <= 0) {
    return false;
  }
  return nowMs - ts >= retentionMs;
}

/**
 * Deletes encrypted/legacy messages under chats/{chatId}/messages/{messageId}
 * whose server timestamp is at least retentionMs old (7 days by default).
 *
 * Uses the indexed timestamp query so fresh messages are never downloaded,
 * and leaves chat metadata, memberships, and delivery cursors untouched.
 */
export async function purgeExpiredChatMessages({
  env,
  adminToken,
  adminDatabaseRequest,
  nowMs = Date.now(),
  retentionMs = resolveChatMessageRetentionMs(env),
}) {
  const chatsMap = await adminDatabaseRequest(
    env,
    adminToken,
    "chats",
    "GET",
    undefined,
    "shallow=true",
  );
  if (!chatsMap || typeof chatsMap !== "object") {
    return { checkedChats: 0, deletedCount: 0, failedChats: 0 };
  }

  const chatIds = Object.keys(chatsMap);
  const cutoffTimestamp = nowMs - retentionMs;
  let deletedCount = 0;
  let failedChats = 0;

  await mapLimited(chatIds, 4, async (chatId) => {
    try {
      const query = `orderBy=${encodeURIComponent('"timestamp"')}&endAt=${cutoffTimestamp}`;
      const expiredCandidates = await adminDatabaseRequest(
        env,
        adminToken,
        `chats/${chatId}/messages`,
        "GET",
        undefined,
        query,
      );
      if (!expiredCandidates || typeof expiredCandidates !== "object") return;

      const expiredIds = Object.entries(expiredCandidates)
        .filter(([, msg]) => isChatMessageExpired(msg, nowMs, retentionMs))
        .map(([messageId]) => messageId);

      // Batch delete via a single PATCH per chat to stay well under Worker subrequest limits.
      if (expiredIds.length > 0) {
        const batchDeletes = {};
        for (const messageId of expiredIds) {
          batchDeletes[messageId] = null;
        }
        await adminDatabaseRequest(
          env,
          adminToken,
          `chats/${chatId}/messages`,
          "PATCH",
          batchDeletes,
        );
        deletedCount += expiredIds.length;
      }
    } catch (error) {
      failedChats += 1;
      console.warn(`Chat message expiry skipped for ${chatId}`, error);
    }
  });

  return {
    checkedChats: chatIds.length,
    deletedCount,
    failedChats,
  };
}

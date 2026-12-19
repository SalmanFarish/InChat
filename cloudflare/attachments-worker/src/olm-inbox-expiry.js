export const DEFAULT_OLM_INBOX_RETENTION_MS = 7 * 24 * 60 * 60 * 1000;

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

export function resolveOlmInboxRetentionMs(env) {
  const raw = env?.OLM_MAILBOX_RETENTION_MS;
  if (typeof raw === "string" && /^\d+$/.test(raw)) {
    const parsed = Number(raw);
    if (Number.isSafeInteger(parsed) && parsed > 0) {
      return parsed;
    }
  }
  return DEFAULT_OLM_INBOX_RETENTION_MS;
}

export function isFirebaseOlmInboxItemExpired(item, nowMs, retentionMs) {
  if (!item || typeof item !== "object") return false;
  const createdAt = item.createdAt;
  if (typeof createdAt !== "number" || !Number.isFinite(createdAt) || createdAt < 0) {
    return false;
  }
  return nowMs - createdAt >= retentionMs;
}

/**
 * Deletes undelivered encrypted messages under olmInbox/{uid}/{deviceId}/{deliveryId}
 * whose server-written createdAt timestamp is at least retentionMs old (7 days by default).
 */
export async function purgeExpiredFirebaseOlmInbox({
  env,
  adminToken,
  adminDatabaseRequest,
  nowMs = Date.now(),
  retentionMs = resolveOlmInboxRetentionMs(env),
}) {
  const recipientUidsMap = await adminDatabaseRequest(
    env,
    adminToken,
    "olmInbox",
    "GET",
    undefined,
    "shallow=true",
  );
  if (!recipientUidsMap || typeof recipientUidsMap !== "object") {
    return { checkedDevices: 0, deletedCount: 0 };
  }

  const recipientUids = Object.keys(recipientUidsMap);
  const deviceTargets = [];

  await mapLimited(recipientUids, 4, async (recipientUid) => {
    const deviceIdsMap = await adminDatabaseRequest(
      env,
      adminToken,
      `olmInbox/${recipientUid}`,
      "GET",
      undefined,
      "shallow=true",
    );
    if (!deviceIdsMap || typeof deviceIdsMap !== "object") return;
    for (const deviceId of Object.keys(deviceIdsMap)) {
      deviceTargets.push({ recipientUid, deviceId });
    }
  });

  let deletedCount = 0;
  await mapLimited(deviceTargets, 4, async ({ recipientUid, deviceId }) => {
    const inboxMap = await adminDatabaseRequest(
      env,
      adminToken,
      `olmInbox/${recipientUid}/${deviceId}`,
      "GET",
    );
    if (!inboxMap || typeof inboxMap !== "object") return;

    const expiredIds = Object.entries(inboxMap)
      .filter(([, item]) => isFirebaseOlmInboxItemExpired(item, nowMs, retentionMs))
      .map(([deliveryId]) => deliveryId);

    if (expiredIds.length > 0) {
      const batchDeletes = {};
      for (const deliveryId of expiredIds) {
        batchDeletes[deliveryId] = null;
      }
      await adminDatabaseRequest(
        env,
        adminToken,
        `olmInbox/${recipientUid}/${deviceId}`,
        "PATCH",
        batchDeletes,
      );
      deletedCount += expiredIds.length;
    }
  });

  return {
    checkedDevices: deviceTargets.length,
    deletedCount,
  };
}

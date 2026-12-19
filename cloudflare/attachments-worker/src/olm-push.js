import { loadChatMetadata } from "./chat-metadata.js";
import {
  isValidOlmMailboxDeliveryMetadata,
  readOlmMailboxAcknowledgement,
  readOlmMailboxDeliveryMetadata,
} from "./olm-mailbox-access.js";

const UID_PATTERN = /^[A-Za-z0-9_-]{1,128}$/;
const DEVICE_PATTERN = /^[A-Za-z0-9_-]{1,64}$/;
const MESSAGE_PATTERN = /^[A-Za-z0-9_-]{1,128}$/;
const DELIVERY_PATTERN = /^[A-Fa-f0-9]{64}$/;
const CHAT_PATTERN = /^[A-Za-z0-9_-]{3,257}$/;
const MAX_CIPHERTEXT_BYTES = 1024 * 1024;
const MAX_ENVELOPE_BYTES = 2 * 1024 * 1024;
const PUSH_LEASE_MILLIS = 30_000;
// Re-dispatch still-unacknowledged deliveries on later sender recovery passes.
// The sender retries uploaded rows every 10 minutes to match this cooldown. This
// avoids push storms while preventing one FCM acceptance from suppressing all later wake-ups.
const PUSH_REDISPATCH_INTERVAL_MILLIS = 10 * 60 * 1000;

function isRecord(value) {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

function result(status, payload) {
  return { status, payload };
}

function validateRequest(body, authenticatedUid) {
  if (!isRecord(body)) {
    return { error: result(400, { error: "Invalid encrypted push request." }) };
  }

  const isGroup = Object.prototype.hasOwnProperty.call(body, "groupId");
  const requiredFields = isGroup ? [
    "deliveryId", "groupId", "membershipEpoch", "messageId",
    "recipientDeviceId", "recipientUid", "senderDeviceId",
  ] : [
    "chatId", "deliveryId", "messageId", "recipientDeviceId",
    "recipientUid", "senderDeviceId",
  ];
  const actualFields = Object.keys(body).sort();
  const expectedFields = [...requiredFields].sort();
  if (
    actualFields.length !== expectedFields.length ||
    actualFields.some((field, index) => field !== expectedFields[index])
  ) {
    return { error: result(400, { error: "Encrypted push request has missing or unknown fields." }) };
  }

  if (!UID_PATTERN.test(authenticatedUid)) {
    return { error: result(401, { error: "Unauthorized." }) };
  }

  if (
    (isGroup
      ? (typeof body.groupId !== "string" || !CHAT_PATTERN.test(body.groupId) ||
        !Number.isSafeInteger(body.membershipEpoch) || body.membershipEpoch < 1)
      : (typeof body.chatId !== "string" || !CHAT_PATTERN.test(body.chatId))) ||
    typeof body.deliveryId !== "string" ||
    !DELIVERY_PATTERN.test(body.deliveryId) ||
    typeof body.messageId !== "string" ||
    !MESSAGE_PATTERN.test(body.messageId) ||
    typeof body.senderDeviceId !== "string" ||
    !DEVICE_PATTERN.test(body.senderDeviceId) ||
    typeof body.recipientDeviceId !== "string" ||
    !DEVICE_PATTERN.test(body.recipientDeviceId) ||
    typeof body.recipientUid !== "string" ||
    !UID_PATTERN.test(body.recipientUid)
  ) {
    return { error: result(400, { error: "Encrypted push request contains an invalid identifier." }) };
  }

  return {
    value: {
      chatId: isGroup ? body.groupId : body.chatId,
      groupId: isGroup ? body.groupId : null,
      membershipEpoch: isGroup ? body.membershipEpoch : null,
      conversationType: isGroup ? "group" : "direct",
      deliveryId: body.deliveryId.toLowerCase(),
      messageId: body.messageId,
      senderDeviceId: body.senderDeviceId,
      recipientDeviceId: body.recipientDeviceId,
      recipientUid: body.recipientUid,
      senderUid: authenticatedUid,
    },
  };
}

export function isPublishedDevice(value, expectedDeviceId) {
  return (
    isRecord(value) &&
    value.schemaVersion === 1 &&
    value.deviceId === expectedDeviceId &&
    typeof value.ed25519IdentityKey === "string" &&
    value.ed25519IdentityKey.length > 0
  );
}

export function isValidEnvelopeRecord(record, expected) {
  if (!isRecord(record)) return false;
  const baseFields = expected.groupId ? [
    "conversationId", "conversationType", "envelope", "groupId",
    "membershipEpoch", "messageId", "senderDeviceId", "senderUid",
  ] : [
    "conversationId", "conversationPeerUserId", "conversationType",
    "envelope", "messageId", "senderDeviceId", "senderUid",
  ];
  const fields = Object.keys(record).filter((key) => key !== "senderSequence" && key !== "createdAt").sort();
  if (
    fields.length !== baseFields.length ||
    fields.some((field, index) => field !== baseFields[index])
  ) return false;

  if (
    Object.prototype.hasOwnProperty.call(record, "senderSequence") &&
    (!Number.isSafeInteger(record.senderSequence) || record.senderSequence < 1)
  ) return false;
  if (
    Object.prototype.hasOwnProperty.call(record, "createdAt") &&
    (typeof record.createdAt !== "number" || !Number.isFinite(record.createdAt) || record.createdAt < 0)
  ) return false;

  const scopeMatches = expected.groupId
    ? record.conversationType === "group" &&
      record.conversationId === expected.groupId &&
      record.groupId === expected.groupId &&
      record.membershipEpoch === expected.membershipEpoch
    : record.conversationType === "direct" &&
      record.conversationId === expected.chatId &&
      record.conversationPeerUserId === expected.conversationPeerUserId;
  if (
    record.senderUid !== expected.senderUid ||
    record.senderDeviceId !== expected.senderDeviceId ||
    record.messageId !== expected.messageId ||
    !scopeMatches ||
    typeof record.envelope !== "string" ||
    new TextEncoder().encode(record.envelope).length > MAX_ENVELOPE_BYTES
  ) return false;

  let envelope;
  try {
    envelope = JSON.parse(record.envelope);
  } catch (_) {
    return false;
  }

  if (!isRecord(envelope)) return false;
  const expectedEnvelopeFields = [
    "algorithm",
    "ciphertext",
    "encryptionVersion",
    "recipientDeviceId",
    "senderDeviceId",
    "sessionId",
  ];
  const envelopeFields = Object.keys(envelope).sort();
  if (
    envelopeFields.length !== expectedEnvelopeFields.length ||
    envelopeFields.some((field, index) => field !== expectedEnvelopeFields[index])
  ) {
    return false;
  }

  if (
    envelope.encryptionVersion !== 1 ||
    envelope.algorithm !== "olm" ||
    envelope.senderDeviceId !== expected.senderDeviceId ||
    envelope.recipientDeviceId !== expected.recipientDeviceId ||
    typeof envelope.sessionId !== "string" ||
    envelope.sessionId.trim() === "" ||
    envelope.sessionId.length > 128 ||
    typeof envelope.ciphertext !== "string" ||
    !/^[A-Za-z0-9_-]+={0,2}$/.test(envelope.ciphertext)
  ) {
    return false;
  }

  try {
    const normalized = envelope.ciphertext.replace(/-/g, "+").replace(/_/g, "/");
    const padded = normalized + "=".repeat((4 - (normalized.length % 4)) % 4);
    const decoded = atob(padded);
    if (decoded.length < 2 || decoded.length > MAX_CIPHERTEXT_BYTES) return false;
    const canonical = btoa(decoded)
      .replace(/=/g, "")
      .replace(/\+/g, "-")
      .replace(/\//g, "_");
    const canonicalPadded =
      canonical + "=".repeat((4 - (canonical.length % 4)) % 4);
    return (
      envelope.ciphertext === canonical ||
      envelope.ciphertext === canonicalPadded
    );
  } catch (_) {
    return false;
  }
}

function databaseUrl(env, path) {
  const base = env.FIREBASE_DATABASE_URL.replace(/\/$/, "");
  const encodedPath = path.split("/").map(encodeURIComponent).join("/");
  return base + "/" + encodedPath + ".json";
}

async function readWithEtag(env, adminToken, path, fetchImpl) {
  const response = await fetchImpl(databaseUrl(env, path), {
    headers: {
      Authorization: "Bearer " + adminToken,
      "X-Firebase-ETag": "true",
    },
  });
  if (!response.ok) {
    throw new Error("Could not read encrypted push receipt (" + response.status + ").");
  }
  return {
    value: await response.json(),
    etag: response.headers.get("ETag") || "null_etag",
  };
}

async function putWithEtag(env, adminToken, path, etag, value, fetchImpl) {
  const response = await fetchImpl(databaseUrl(env, path), {
    method: "PUT",
    headers: {
      Authorization: "Bearer " + adminToken,
      "Content-Type": "application/json",
      "If-Match": etag,
    },
    body: JSON.stringify(value),
  });
  if (response.status === 412) return false;
  if (!response.ok) {
    throw new Error("Could not update encrypted push receipt (" + response.status + ").");
  }
  return true;
}

async function claimPushDispatch(
  env,
  adminToken,
  path,
  senderUid,
  messageId,
  recipientUid,
  recipientDeviceId,
  deliveryId,
  fetchImpl,
  now,
) {
  const snapshot = await readWithEtag(env, adminToken, path, fetchImpl);
  const existing = isRecord(snapshot.value) ? snapshot.value : null;

  if (existing?.status === "sent") {
    const sentAt = Number(existing.sentAt);
    // Legacy receipts without a trustworthy timestamp remain suppressed.
    if (!Number.isSafeInteger(sentAt) || sentAt <= 0 || now - sentAt < PUSH_REDISPATCH_INTERVAL_MILLIS) {
      return {
        alreadyProcessed: true,
        notificationSent: true,
        status: existing.status,
      };
    }
    // The durable mailbox ACK check above still blocks pushes after staging.
  }

  if (
    existing?.status === "processing" &&
    Number(existing.leaseUntil || 0) > now
  ) {
    return { busy: true };
  }

  const claimId = crypto.randomUUID();
  const attempt = Math.max(0, Number(existing?.attempt || 0)) + 1;
  const next = {
    ...(existing || {}),
    senderUid,
    messageId,
    recipientUid,
    recipientDeviceId,
    deliveryId,
    status: "processing",
    claimId,
    attempt,
    leaseUntil: now + PUSH_LEASE_MILLIS,
    updatedAt: { ".sv": "timestamp" },
  };
  const committed = await putWithEtag(
    env,
    adminToken,
    path,
    snapshot.etag,
    next,
    fetchImpl,
  );
  return committed ? { claimId } : { busy: true };
}

async function finishPushDispatch(
  env,
  adminToken,
  path,
  claimId,
  status,
  fetchImpl,
  now,
) {
  const snapshot = await readWithEtag(env, adminToken, path, fetchImpl);
  const current = snapshot.value;
  if (!isRecord(current) || current.claimId !== claimId) return false;

  return putWithEtag(
    env,
    adminToken,
    path,
    snapshot.etag,
    {
      ...current,
      status,
      notificationSent: status === "sent",
      leaseUntil: 0,
      updatedAt: { ".sv": "timestamp" },
      ...(status === "sent" ? { sentAt: now } : {}),
    },
    fetchImpl,
  );
}

async function removeDeviceTokenIfUnchanged(
  env,
  adminToken,
  uid,
  deviceId,
  token,
  fetchImpl,
) {
  const path = "privateUsers/" + uid + "/olmDeviceFcmTokens/" + deviceId;
  const url = databaseUrl(env, path);
  const read = await fetchImpl(url, {
    headers: {
      Authorization: "Bearer " + adminToken,
      "X-Firebase-ETag": "true",
    },
  });
  if (!read.ok) throw new Error("Could not read stale encrypted push token.");
  const current = await read.json();
  if (current !== token) return false;

  const etag = read.headers.get("ETag");
  if (!etag) throw new Error("Firebase did not return an FCM token ETag.");
  const remove = await fetchImpl(url, {
    method: "DELETE",
    headers: {
      Authorization: "Bearer " + adminToken,
      "If-Match": etag,
    },
  });
  if (remove.status === 412) return false;
  if (!remove.ok) throw new Error("Could not remove an unregistered encrypted push token.");
  return true;
}

/**
 * Dispatches one privacy-preserving data-only wake-up for an already-uploaded
 * Olm relay record. All account/device/chat authorization is rechecked here;
 * the Android caller is not trusted to choose a recipient account or FCM token.
 */
export async function processEncryptedOlmPush({
  env,
  uid,
  body,
  adminToken: adminTokenInput,
  adminDatabaseRequest,
  fcmRequest,
  fetchImpl = fetch,
  now = Date.now(),
}) {
  const validation = validateRequest(body, uid);
  if (validation.error) return validation.error;
  const input = validation.value;
  const adminAccessToken = typeof adminTokenInput === "string" ?
    adminTokenInput :
    (isRecord(adminTokenInput) && typeof adminTokenInput.token === "string" ?
      adminTokenInput.token :
      "");
  const adminProjectId = isRecord(adminTokenInput) ?
    adminTokenInput.projectId :
    env.FIREBASE_PROJECT_ID;
  if (
    !adminAccessToken ||
    typeof adminProjectId !== "string" ||
    !adminProjectId.trim()
  ) {
    return result(503, { error: "Firebase Admin credentials are unavailable." });
  }

  const chat = await loadChatMetadata(
    adminDatabaseRequest,
    env,
    adminAccessToken,
    input.chatId,
  );
  let conversationPeerUserId = null;
  if (input.groupId) {
    const members = chat?.cryptoMembership?.members;
    const memberIds = isRecord(members) ? Object.keys(members) : [];
    if (!isRecord(chat) || chat.type !== "group" || !isRecord(chat.cryptoMembership) ||
        !isRecord(members) || memberIds.length < 2 || memberIds.length > 50 ||
        !Number.isSafeInteger(chat.cryptoMembership.epoch) ||
        chat.cryptoMembership.epoch !== input.membershipEpoch ||
        memberIds.some((memberId) =>
          members[memberId] !== "admin" && members[memberId] !== "member")) {
      return result(409, { error: "Group membership epoch is stale." });
    }
    if (!Object.prototype.hasOwnProperty.call(members, uid) ||
        !Object.prototype.hasOwnProperty.call(members, input.recipientUid)) {
      return result(403, { error: "Sender or recipient is not a current group member." });
    }
  } else {
    if (!isRecord(chat) || chat.type !== "direct") {
      return result(404, { error: "Direct conversation not found." });
    }
    const participantA = chat.participantA;
    const participantB = chat.participantB;
    if (
      !UID_PATTERN.test(participantA || "") ||
      !UID_PATTERN.test(participantB || "") ||
      participantA === participantB ||
      (participantA !== uid && participantB !== uid)
    ) {
      return result(403, { error: "Sender is not a participant in this direct conversation." });
    }
    conversationPeerUserId = participantA === uid ? participantB : participantA;
    if (input.recipientUid !== uid && input.recipientUid !== conversationPeerUserId) {
      return result(403, { error: "Recipient is not a participant in this direct conversation." });
    }
    const canonicalChatId = [uid, conversationPeerUserId].sort().join("_");
    if (input.chatId !== canonicalChatId) {
      return result(409, { error: "Conversation ID does not match its participants." });
    }
    const [senderBlockedRecipient, recipientBlockedSender] = await Promise.all([
      adminDatabaseRequest(env, adminAccessToken, "blockedUsers/" + uid + "/" + conversationPeerUserId),
      adminDatabaseRequest(env, adminAccessToken, "blockedUsers/" + conversationPeerUserId + "/" + uid),
    ]);
    if (senderBlockedRecipient || recipientBlockedSender) {
      return result(200, { success: true, notificationSent: false, reason: "blocked" });
    }
  }
  const recipientUid = input.recipientUid;

  const [senderDevice, recipientDevice] = await Promise.all([
    adminDatabaseRequest(
      env,
      adminAccessToken,
      "deviceKeys/" + uid + "/" + input.senderDeviceId,
    ),
    adminDatabaseRequest(
      env,
      adminAccessToken,
      "deviceKeys/" + recipientUid + "/" + input.recipientDeviceId,
    ),
  ]);
  if (
    !isPublishedDevice(senderDevice, input.senderDeviceId) ||
    !isPublishedDevice(recipientDevice, input.recipientDeviceId)
  ) {
    return result(404, { error: "Sender or recipient device is no longer published." });
  }

  const expectedDelivery = {
    senderUid: uid,
    senderDeviceId: input.senderDeviceId,
    recipientUid,
    recipientDeviceId: input.recipientDeviceId,
    deliveryId: input.deliveryId,
    messageId: input.messageId,
    chatId: input.chatId,
    conversationPeerUserId,
    groupId: input.groupId,
    membershipEpoch: input.membershipEpoch,
  };
  const mailboxDelivery = await readOlmMailboxDeliveryMetadata(
    env,
    recipientUid,
    input.recipientDeviceId,
    input.deliveryId,
  );
  if (mailboxDelivery) {
    if (!isValidOlmMailboxDeliveryMetadata(mailboxDelivery, expectedDelivery, now)) {
      return result(409, { error: "Encrypted mailbox delivery does not match the authenticated request." });
    }
    // A durable recipient ACK means the inbox already staged this ciphertext;
    // FCM is only a wake-up and must not be sent after that point.
    if (mailboxDelivery.status !== "pending") {
      return result(200, {
        success: true,
        notificationSent: false,
        reason: "delivery_already_acknowledged",
      });
    }
  } else {
    // Migration fallback: wake-ups for already queued Firebase deliveries
    // continue until the legacy inbox has been drained.
    const relayPath =
      "olmInbox/" + recipientUid + "/" + input.recipientDeviceId + "/" + input.deliveryId;
    const relayRecord = await adminDatabaseRequest(env, adminAccessToken, relayPath);
    if (!relayRecord) {
      return result(503, {
        error: "Encrypted delivery has not reached either relay yet.",
        retryable: true,
      });
    }
    if (!isValidEnvelopeRecord(relayRecord, {
      senderUid: uid,
      senderDeviceId: input.senderDeviceId,
      recipientDeviceId: input.recipientDeviceId,
      messageId: input.messageId,
      chatId: input.chatId,
      conversationPeerUserId,
      groupId: input.groupId,
      membershipEpoch: input.membershipEpoch,
    })) {
      return result(409, { error: "Encrypted relay record does not match the authenticated request." });
    }
  }

  const tokenValue = await adminDatabaseRequest(
    env,
    adminAccessToken,
    "privateUsers/" + recipientUid + "/olmDeviceFcmTokens/" + input.recipientDeviceId,
  );
  const registrationToken =
    typeof tokenValue === "string" && tokenValue.trim().length <= 4096 ?
      tokenValue.trim() :
      "";
  if (!registrationToken) {
    return result(503, {
      success: false,
      retryable: true,
      notificationSent: false,
      reason: "recipient_device_has_no_fcm_token",
    });
  }

  const receiptPath =
    "olmPushDispatch/" + recipientUid + "/" + input.recipientDeviceId + "/" + input.deliveryId;
  const claim = await claimPushDispatch(
    env,
    adminAccessToken,
    receiptPath,
    uid,
    input.messageId,
    recipientUid,
    input.recipientDeviceId,
    input.deliveryId,
    fetchImpl,
    now,
  );

  if (claim.alreadyProcessed) {
    return result(200, {
      success: true,
      notificationSent: claim.notificationSent,
      alreadyProcessed: true,
    });
  }
  if (claim.busy || typeof claim.claimId !== "string") {
    return result(503, {
      success: false,
      retryable: true,
      error: "This encrypted push is already being processed.",
    });
  }

  const fcmUrl =
    "https://fcm.googleapis.com/v1/projects/" +
    encodeURIComponent(adminProjectId) +
    "/messages:send";

  let delivery;
  try {
    delivery = await fcmRequest(
      adminAccessToken,
      fcmUrl,
      "POST",
      {
        message: {
          token: registrationToken,
          data: {
            type: "encrypted_olm",
            deliveryId: input.deliveryId,
          },
          android: {
            // This data-only wake-up starts the encrypted inbox worker, which
            // posts a generic user-visible notification after local decryption.
            priority: "high",
            ttl: "86400s",
          },
        },
      },
      [404],
    );
  } catch (error) {
    const completed = await finishPushDispatch(
      env,
      adminAccessToken,
      receiptPath,
      claim.claimId,
      "failed",
      fetchImpl,
      now,
    );
    if (!completed) {
      return result(503, {
        success: false,
        retryable: true,
        error: "Encrypted push failed and its retry state could not be saved.",
      });
    }
    return result(503, {
      success: false,
      retryable: true,
      error: "Firebase Cloud Messaging could not accept the encrypted push.",
    });
  }

  const unregistered =
    delivery.status === 404 ||
    JSON.stringify(delivery.body || {}).includes("UNREGISTERED");

  if (unregistered) {
    try {
      await removeDeviceTokenIfUnchanged(
        env,
        adminAccessToken,
        recipientUid,
        input.recipientDeviceId,
        registrationToken,
        fetchImpl,
      );
    } catch (error) {
      console.warn("Could not clean up an unregistered encrypted FCM token.", error);
    }
  }

  const finalStatus = unregistered ? "unregistered" : "sent";
  const completed = await finishPushDispatch(
    env,
    adminAccessToken,
    receiptPath,
    claim.claimId,
    finalStatus,
    fetchImpl,
    now,
  );
  if (!completed) {
    return result(503, {
      success: false,
      retryable: true,
      error: "Encrypted push was accepted but its delivery receipt could not be saved.",
    });
  }

  if (unregistered) {
    return result(503, {
      success: false,
      retryable: true,
      notificationSent: false,
      reason: "recipient_device_token_unregistered",
    });
  }
  return result(200, {
    success: true,
    notificationSent: true,
  });
}


function validateAcknowledgementRequest(body, authenticatedUid) {
  if (!isRecord(body)) {
    return { error: result(400, { error: "Invalid encrypted acknowledgement request." }) };
  }
  const expectedFields = [
    "deliveryId",
    "messageId",
    "recipientDeviceId",
    "senderDeviceId",
    "senderUid",
  ];
  const fields = Object.keys(body).sort();
  if (
    fields.length !== expectedFields.length ||
    fields.some((field, index) => field !== expectedFields[index])
  ) {
    return { error: result(400, { error: "Encrypted acknowledgement request has missing or unknown fields." }) };
  }
  if (!UID_PATTERN.test(authenticatedUid)) {
    return { error: result(401, { error: "Unauthorized." }) };
  }
  if (
    typeof body.senderUid !== "string" ||
    !UID_PATTERN.test(body.senderUid) ||
    (body.senderUid === authenticatedUid && body.senderDeviceId === body.recipientDeviceId) ||
    typeof body.senderDeviceId !== "string" ||
    !DEVICE_PATTERN.test(body.senderDeviceId) ||
    typeof body.recipientDeviceId !== "string" ||
    !DEVICE_PATTERN.test(body.recipientDeviceId) ||
    typeof body.deliveryId !== "string" ||
    !DELIVERY_PATTERN.test(body.deliveryId) ||
    typeof body.messageId !== "string" ||
    !MESSAGE_PATTERN.test(body.messageId)
  ) {
    return { error: result(400, { error: "Encrypted acknowledgement request contains an invalid identifier." }) };
  }
  return {
    value: {
      senderUid: body.senderUid,
      senderDeviceId: body.senderDeviceId,
      recipientUid: authenticatedUid,
      recipientDeviceId: body.recipientDeviceId,
      deliveryId: body.deliveryId.toLowerCase(),
      messageId: body.messageId,
    },
  };
}

/**
 * Sends a metadata-only wake-up to the sender after the recipient has durably
 * written an exact relay acknowledgement. The sender-device Durable Object
 * is the primary ACK source; Firebase is consulted only for legacy deliveries.
 * FCM only asks the sender device to process its existing Room outbox.
 */
export async function processEncryptedOlmAcknowledgementPush({
  env,
  uid,
  body,
  adminToken: adminTokenInput,
  adminDatabaseRequest,
  fcmRequest,
  fetchImpl = fetch,
  now = Date.now(),
}) {
  const validation = validateAcknowledgementRequest(body, uid);
  if (validation.error) return validation.error;
  const input = validation.value;
  const adminAccessToken = typeof adminTokenInput === "string" ?
    adminTokenInput :
    (isRecord(adminTokenInput) && typeof adminTokenInput.token === "string" ?
      adminTokenInput.token :
      "");
  const adminProjectId = isRecord(adminTokenInput) ?
    adminTokenInput.projectId :
    env.FIREBASE_PROJECT_ID;
  if (
    !adminAccessToken ||
    typeof adminProjectId !== "string" ||
    !adminProjectId.trim()
  ) {
    return result(503, { error: "Firebase Admin credentials are unavailable." });
  }

  let acknowledgement = await readOlmMailboxAcknowledgement(
    env,
    input.senderUid,
    input.senderDeviceId,
    input.deliveryId,
  );
  if (!acknowledgement) {
    const acknowledgementPath =
      "olmDeliveryAcks/" + input.senderUid + "/" +
      input.senderDeviceId + "/" + input.deliveryId;
    acknowledgement = await adminDatabaseRequest(
      env,
      adminAccessToken,
      acknowledgementPath,
    );
  }
  const acknowledgementFields = [
    "acknowledgedAt",
    "messageId",
    "recipientDeviceId",
    "recipientUid",
  ];
  if (!isRecord(acknowledgement)) {
    return result(404, { error: "The encrypted delivery acknowledgement was not found." });
  }
  const actualFields = Object.keys(acknowledgement).sort();
  const expectedFields = [...acknowledgementFields].sort();
  if (
    actualFields.length !== expectedFields.length ||
    actualFields.some((field, index) => field !== expectedFields[index]) ||
    acknowledgement.recipientUid !== input.recipientUid ||
    acknowledgement.recipientDeviceId !== input.recipientDeviceId ||
    acknowledgement.messageId !== input.messageId ||
    typeof acknowledgement.acknowledgedAt !== "number" ||
    !Number.isFinite(acknowledgement.acknowledgedAt)
  ) {
    return result(409, { error: "The stored acknowledgement does not match the authenticated device and delivery." });
  }

  const [senderDevice, recipientDevice] = await Promise.all([
    adminDatabaseRequest(
      env,
      adminAccessToken,
      "deviceKeys/" + input.senderUid + "/" + input.senderDeviceId,
    ),
    adminDatabaseRequest(
      env,
      adminAccessToken,
      "deviceKeys/" + input.recipientUid + "/" + input.recipientDeviceId,
    ),
  ]);
  if (
    !isPublishedDevice(senderDevice, input.senderDeviceId) ||
    !isPublishedDevice(recipientDevice, input.recipientDeviceId)
  ) {
    return result(404, { error: "The acknowledging or sender device is no longer published." });
  }

  const tokenValue = await adminDatabaseRequest(
    env,
    adminAccessToken,
    "privateUsers/" + input.senderUid + "/olmDeviceFcmTokens/" + input.senderDeviceId,
  );
  const registrationToken =
    typeof tokenValue === "string" && tokenValue.trim().length <= 4096 ?
      tokenValue.trim() :
      "";
  if (!registrationToken) {
    return result(503, {
      success: false,
      retryable: true,
      notificationSent: false,
      reason: "sender_device_has_no_fcm_token",
    });
  }

  const receiptPath =
    "olmAckPushDispatch/" + input.senderUid + "/" +
    input.senderDeviceId + "/" + input.deliveryId;
  const claim = await claimPushDispatch(
    env,
    adminAccessToken,
    receiptPath,
    input.recipientUid,
    input.messageId,
    input.senderUid,
    input.senderDeviceId,
    input.deliveryId,
    fetchImpl,
    now,
  );
  if (claim.alreadyProcessed) {
    return result(200, {
      success: true,
      notificationSent: claim.notificationSent,
      alreadyProcessed: true,
    });
  }
  if (claim.busy || typeof claim.claimId !== "string") {
    return result(503, {
      success: false,
      retryable: true,
      error: "This encrypted acknowledgement wake-up is already being processed.",
    });
  }

  const fcmUrl =
    "https://fcm.googleapis.com/v1/projects/" +
    encodeURIComponent(adminProjectId) +
    "/messages:send";
  let delivery;
  try {
    delivery = await fcmRequest(
      adminAccessToken,
      fcmUrl,
      "POST",
      {
        message: {
          token: registrationToken,
          data: {
            type: "encrypted_olm_ack",
            deliveryId: input.deliveryId,
            senderDeviceId: input.senderDeviceId,
          },
          android: {
            // ACK is a background sync hint, not a user-visible alert. Keep
            // it normal priority so it cannot undermine FCM's high-priority
            // budget reserved for incoming messages that show a notification.
            priority: "normal",
            ttl: "86400s",
          },
        },
      },
      [404],
    );
  } catch (_) {
    const completed = await finishPushDispatch(
      env,
      adminAccessToken,
      receiptPath,
      claim.claimId,
      "failed",
      fetchImpl,
      now,
    );
    if (!completed) {
      return result(503, {
        success: false,
        retryable: true,
        error: "Acknowledgement push failed and its retry state could not be saved.",
      });
    }
    return result(503, {
      success: false,
      retryable: true,
      error: "Firebase Cloud Messaging could not accept the acknowledgement wake-up.",
    });
  }

  const unregistered =
    delivery.status === 404 ||
    JSON.stringify(delivery.body || {}).includes("UNREGISTERED");
  if (unregistered) {
    try {
      await removeDeviceTokenIfUnchanged(
        env,
        adminAccessToken,
        input.senderUid,
        input.senderDeviceId,
        registrationToken,
        fetchImpl,
      );
    } catch (error) {
      console.warn("Could not clean up an unregistered sender FCM token.", error);
    }
  }

  const finalStatus = unregistered ? "unregistered" : "sent";
  const completed = await finishPushDispatch(
    env,
    adminAccessToken,
    receiptPath,
    claim.claimId,
    finalStatus,
    fetchImpl,
    now,
  );
  if (!completed) {
    return result(503, {
      success: false,
      retryable: true,
      error: "Acknowledgement push was accepted but its dispatch receipt could not be saved.",
    });
  }
  if (unregistered) {
    return result(503, {
      success: false,
      retryable: true,
      notificationSent: false,
      reason: "sender_device_token_unregistered",
    });
  }
  return result(200, {
    success: true,
    notificationSent: true,
  });
}

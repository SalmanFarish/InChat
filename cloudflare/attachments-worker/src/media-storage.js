import {
  PayloadTooLargeError,
  readRequestBytesLimited,
} from "./bounded-request-body.js";
import { loadChatMetadata } from "./chat-metadata.js";

const CHAT_ID_PATTERN = /^[A-Za-z0-9_-]{3,257}$/;

export const MAX_MEDIA_BYTES = 24 * 1024 * 1024; // 24 MiB (high-quality photos, voice notes, 60s HD clips)
export const MIN_MEDIA_BYTES = 16; // Minimum AEAD tag length
export const MEDIA_CHUNK_BYTES = 1024 * 1024; // 1 MiB per SQLite BLOB row
const MEDIA_ID_PATTERN = /^[A-Za-z0-9_-]{16,128}$/;
const UID_PATTERN = /^[A-Za-z0-9_-]{1,128}$/;
const SHA256_HEX_PATTERN = /^[a-f0-9]{64}$/;
const MIN_RETENTION_MILLIS = 60 * 60 * 1000;
const MAX_RETENTION_MILLIS = 30 * 24 * 60 * 60 * 1000;
const DEFAULT_RETENTION_MILLIS = 7 * 24 * 60 * 60 * 1000;

function jsonResponse(payload, status = 200) {
  return new Response(JSON.stringify(payload), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
    },
  });
}

function parseRetentionMillis(value) {
  const parsed = typeof value === "number" ? value :
    (typeof value === "string" && /^\d+$/.test(value) ? Number(value) : NaN);
  return Number.isSafeInteger(parsed) &&
    parsed >= MIN_RETENTION_MILLIS &&
    parsed <= MAX_RETENTION_MILLIS ?
    parsed :
    DEFAULT_RETENTION_MILLIS;
}

function generateMediaId() {
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

async function sha256Hex(bytes) {
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, "0")).join("");
}

function isOpaqueOctetStream(contentType) {
  if (typeof contentType !== "string") return false;
  const mediaType = contentType.split(";")[0].trim().toLowerCase();
  return mediaType === "application/octet-stream";
}

function toUint8Array(value) {
  if (value instanceof Uint8Array) return value;
  if (value instanceof ArrayBuffer) return new Uint8Array(value);
  if (ArrayBuffer.isView(value)) {
    return new Uint8Array(value.buffer, value.byteOffset, value.byteLength);
  }
  throw new TypeError("Unexpected ciphertext chunk type in SQLite storage.");
}

export class MediaStorageDurableObject {
  constructor(ctx, env) {
    this.ctx = ctx;
    this.env = env;
    this.sql = ctx.storage.sql;
    this.schemaReady = false;
  }

  ensureSchema() {
    if (this.schemaReady) return;
    this.sql.exec(`
      CREATE TABLE IF NOT EXISTS media_meta (
        id INTEGER PRIMARY KEY CHECK (id = 1),
        media_id TEXT NOT NULL,
        owner_uid TEXT NOT NULL,
        chat_id TEXT,
        size_bytes INTEGER NOT NULL,
        sha256_hex TEXT NOT NULL,
        created_at INTEGER NOT NULL,
        expires_at INTEGER NOT NULL
      );
      CREATE TABLE IF NOT EXISTS media_chunks (
        chunk_index INTEGER PRIMARY KEY,
        ciphertext BLOB NOT NULL
      );
    `);
    try {
      this.sql.exec("ALTER TABLE media_meta ADD COLUMN chat_id TEXT");
    } catch (_) {
      // Column already exists on new Durable Objects.
    }
    this.schemaReady = true;
  }

  async fetch(request) {
    this.ensureSchema();
    const url = new URL(request.url);

    if (request.method === "PUT" && url.pathname === "/store") {
      return this.handleStore(request);
    }
    if (request.method === "GET" && url.pathname === "/meta") {
      return this.handleMeta();
    }
    if (request.method === "GET" && url.pathname === "/blob") {
      return this.handleGet(request);
    }
    if (request.method === "DELETE" && url.pathname === "/blob") {
      return this.handleDelete(request);
    }
    return jsonResponse({ error: "Not found" }, 404);
  }

  handleMeta() {
    const meta = this.sql.exec(
      "SELECT owner_uid, chat_id, expires_at FROM media_meta WHERE id = 1",
    ).toArray()[0];
    if (!meta) {
      return jsonResponse({ error: "Encrypted media not found." }, 404);
    }
    return jsonResponse({
      ownerUid: meta.owner_uid,
      chatId: meta.chat_id || null,
      expiresAt: Number(meta.expires_at),
    }, 200);
  }

  async handleStore(request) {
    const mediaId = request.headers.get("X-InChat-Media-Id") || "";
    const ownerUid = request.headers.get("X-InChat-Owner-Uid") || "";
    const rawChatId = (request.headers.get("X-InChat-Chat-Id") || "").trim();
    const chatId = rawChatId && CHAT_ID_PATTERN.test(rawChatId) ? rawChatId : null;
    const sha256 = (request.headers.get("X-InChat-Sha256") || "").toLowerCase();
    const retentionMillis = parseRetentionMillis(
      request.headers.get("X-InChat-Retention-Ms") || this.env?.OLM_MAILBOX_RETENTION_MS,
    );

    if (
      !MEDIA_ID_PATTERN.test(mediaId) ||
      !UID_PATTERN.test(ownerUid) ||
      !SHA256_HEX_PATTERN.test(sha256)
    ) {
      return jsonResponse({ error: "Invalid media storage metadata." }, 400);
    }

    let bytes;
    try {
      bytes = await readRequestBytesLimited(request, MAX_MEDIA_BYTES);
    } catch (error) {
      if (error instanceof PayloadTooLargeError) {
        return jsonResponse({ error: "Encrypted media exceeds maximum allowed size." }, 413);
      }
      return jsonResponse({ error: "Invalid encrypted media body." }, 400);
    }

    if (bytes.byteLength < MIN_MEDIA_BYTES) {
      return jsonResponse({ error: "Encrypted media payload is too small." }, 400);
    }

    const existing = this.sql.exec("SELECT media_id FROM media_meta WHERE id = 1").toArray()[0];
    if (existing) {
      return jsonResponse({ error: "Media ID already exists." }, 409);
    }

    const now = Date.now();
    const expiresAt = now + retentionMillis;

    this.ctx.storage.transactionSync(() => {
      this.sql.exec(
        "INSERT INTO media_meta (id, media_id, owner_uid, chat_id, size_bytes, sha256_hex, created_at, expires_at) " +
        "VALUES (1, ?, ?, ?, ?, ?, ?, ?)",
        mediaId,
        ownerUid,
        chatId,
        bytes.byteLength,
        sha256,
        now,
        expiresAt,
      );

      let chunkIndex = 0;
      for (let offset = 0; offset < bytes.byteLength; offset += MEDIA_CHUNK_BYTES) {
        const slice = bytes.subarray(offset, Math.min(offset + MEDIA_CHUNK_BYTES, bytes.byteLength));
        this.sql.exec(
          "INSERT INTO media_chunks (chunk_index, ciphertext) VALUES (?, ?)",
          chunkIndex,
          slice,
        );
        chunkIndex += 1;
      }
    });

    await this.ctx.storage.setAlarm(expiresAt);

    return jsonResponse({
      mediaId,
      sizeBytes: bytes.byteLength,
      sha256,
      expiresAt,
    }, 201);
  }

  async handleGet(request) {
    const meta = this.sql.exec(
      "SELECT media_id, size_bytes, sha256_hex, expires_at FROM media_meta WHERE id = 1",
    ).toArray()[0];
    if (!meta) {
      return jsonResponse({ error: "Encrypted media not found." }, 404);
    }
    if (Number(meta.expires_at) <= Date.now()) {
      await this.ctx.storage.deleteAll();
      this.schemaReady = false;
      return jsonResponse({ error: "Encrypted media has expired." }, 404);
    }

    const rows = this.sql.exec(
      "SELECT ciphertext FROM media_chunks ORDER BY chunk_index ASC",
    ).toArray();
    const totalBytes = Number(meta.size_bytes);
    const assembled = new Uint8Array(totalBytes);
    let offset = 0;
    for (const row of rows) {
      const chunk = toUint8Array(row.ciphertext);
      if (offset + chunk.byteLength > totalBytes) {
        return jsonResponse({ error: "Corrupted media chunk length." }, 500);
      }
      assembled.set(chunk, offset);
      offset += chunk.byteLength;
    }
    if (offset !== totalBytes) {
      return jsonResponse({ error: "Incomplete media chunks." }, 500);
    }

    const rangeHeader = request?.headers?.get("Range") || "";
    const rangeMatch = rangeHeader.match(/^bytes=(\d+)-(\d*)$/);
    if (rangeMatch && totalBytes > 0) {
      const start = Number(rangeMatch[1]);
      const requestedEnd = rangeMatch[2] ? Number(rangeMatch[2]) : totalBytes - 1;
      const end = Math.min(requestedEnd, totalBytes - 1);
      if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start >= totalBytes || start > end) {
        return new Response(null, {
          status: 416,
          headers: {
            "Content-Range": `bytes */${totalBytes}`,
            "Cache-Control": "private, no-store",
          },
        });
      }
      const slice = assembled.subarray(start, end + 1);
      return new Response(slice, {
        status: 206,
        headers: {
          "Content-Type": "application/octet-stream",
          "Content-Length": String(slice.byteLength),
          "Content-Range": `bytes ${start}-${end}/${totalBytes}`,
          "Accept-Ranges": "bytes",
          "X-InChat-Ciphertext-Sha256": String(meta.sha256_hex),
          "X-InChat-Expires-At": String(meta.expires_at),
          "Cache-Control": "private, no-store",
        },
      });
    }

    return new Response(assembled, {
      status: 200,
      headers: {
        "Content-Type": "application/octet-stream",
        "Content-Length": String(totalBytes),
        "Accept-Ranges": "bytes",
        "X-InChat-Ciphertext-Sha256": String(meta.sha256_hex),
        "X-InChat-Expires-At": String(meta.expires_at),
        "Cache-Control": "private, no-store",
      },
    });
  }

  async handleDelete(request) {
    const requesterUid = request.headers.get("X-InChat-Owner-Uid") || "";
    const meta = this.sql.exec(
      "SELECT owner_uid FROM media_meta WHERE id = 1",
    ).toArray()[0];
    if (!meta) {
      return jsonResponse({ error: "Encrypted media not found." }, 404);
    }
    if (!requesterUid || requesterUid !== meta.owner_uid) {
      return jsonResponse({ error: "Forbidden." }, 403);
    }
    await this.ctx.storage.deleteAll();
    this.schemaReady = false;
    return jsonResponse({ deleted: true }, 200);
  }

  async alarm() {
    await this.ctx.storage.deleteAll();
    this.schemaReady = false;
  }
}

export async function processMediaRequest(request, env, user, url, deps = {}) {
  if (!env.MEDIA_STORE) {
    return jsonResponse({ error: "Media storage binding is not configured." }, 503);
  }

  const sourceIp = request.headers.get("CF-Connecting-IP") || "unknown";

  if (request.method === "PUT" && url.pathname === "/v1/media") {
    const uploadUidLimiter = env.MEDIA_UPLOAD_UID_LIMITER || env.OLM_PUSH_UID_LIMITER;
    const [uidLimit, ipLimit] = await Promise.all([
      uploadUidLimiter
        ? uploadUidLimiter.limit({ key: "media-put:" + user.uid })
        : Promise.resolve({ success: true }),
      env.OLM_PUSH_IP_LIMITER
        ? env.OLM_PUSH_IP_LIMITER.limit({ key: "media-put:" + sourceIp })
        : Promise.resolve({ success: true }),
    ]);
    if (!uidLimit.success || !ipLimit.success) {
      return jsonResponse({ error: "Too many media uploads. Please wait and try again." }, 429);
    }

    if (!isOpaqueOctetStream(request.headers.get("Content-Type") || "")) {
      return jsonResponse({
        error: "Only opaque encrypted application/octet-stream payloads are accepted.",
      }, 415);
    }

    let bytes;
    try {
      bytes = await readRequestBytesLimited(request, MAX_MEDIA_BYTES);
    } catch (error) {
      if (error instanceof PayloadTooLargeError) {
        return jsonResponse({
          error: "Encrypted media exceeds the 24 MiB limit.",
        }, 413);
      }
      return jsonResponse({ error: "Invalid encrypted media request body." }, 400);
    }

    if (bytes.byteLength < MIN_MEDIA_BYTES) {
      return jsonResponse({ error: "Encrypted media payload is too small." }, 400);
    }

    const mediaId = generateMediaId();
    const digestHex = await sha256Hex(bytes);
    const rawChatId = (request.headers.get("X-InChat-Chat-Id") || "").trim();
    const validChatId = rawChatId && CHAT_ID_PATTERN.test(rawChatId) ? rawChatId : "";
    const stub = env.MEDIA_STORE.get(env.MEDIA_STORE.idFromName(mediaId));
    return stub.fetch("https://media-store.internal/store", {
      method: "PUT",
      headers: {
        "Content-Type": "application/octet-stream",
        "X-InChat-Media-Id": mediaId,
        "X-InChat-Owner-Uid": user.uid,
        ...(validChatId ? { "X-InChat-Chat-Id": validChatId } : {}),
        "X-InChat-Sha256": digestHex,
        ...(env.OLM_MAILBOX_RETENTION_MS
          ? { "X-InChat-Retention-Ms": String(env.OLM_MAILBOX_RETENTION_MS) }
          : {}),
      },
      body: bytes,
    });
  }

  const mediaMatch = url.pathname.match(/^\/v1\/media\/([^/]+)$/);
  if (!mediaMatch) {
    return jsonResponse({ error: "Not found" }, 404);
  }

  const mediaId = mediaMatch[1];
  if (!MEDIA_ID_PATTERN.test(mediaId)) {
    return jsonResponse({ error: "Invalid mediaId." }, 400);
  }

  if (request.method === "GET") {
    const ipLimit = env.OLM_PUSH_IP_LIMITER
      ? await env.OLM_PUSH_IP_LIMITER.limit({ key: "media-get:" + sourceIp })
      : { success: true };
    if (!ipLimit.success) {
      return jsonResponse({ error: "Too many media downloads. Please wait and try again." }, 429);
    }
    const stub = env.MEDIA_STORE.get(env.MEDIA_STORE.idFromName(mediaId));
    const metaRes = await stub.fetch("https://media-store.internal/meta", { method: "GET" });
    if (metaRes.status === 404) {
      return jsonResponse({ error: "Encrypted media not found." }, 404);
    }
    if (metaRes.ok) {
      const meta = await metaRes.json().catch(() => null);
      if (meta && meta.chatId && meta.ownerUid !== user.uid) {
        if (typeof deps.getFirebaseAdminToken !== "function" || typeof deps.adminDatabaseRequest !== "function") {
          return jsonResponse({ error: "Media authorization unavailable." }, 503);
        }
        const adminAuth = await deps.getFirebaseAdminToken(env);
        const chat = await loadChatMetadata(deps.adminDatabaseRequest, env, adminAuth.token, meta.chatId);
        if (!chat) {
          return jsonResponse({ error: "Forbidden." }, 403);
        }
        const isMember = chat.type === "group"
          ? Boolean(chat.members && Object.prototype.hasOwnProperty.call(chat.members, user.uid))
          : (chat.participantA === user.uid || chat.participantB === user.uid);
        if (!isMember) {
          return jsonResponse({ error: "Forbidden." }, 403);
        }
      }
    }
    return stub.fetch("https://media-store.internal/blob", { method: "GET" });
  }

  if (request.method === "DELETE") {
    const deleteUidLimiter = env.MEDIA_UPLOAD_UID_LIMITER || env.OLM_PUSH_UID_LIMITER;
    if (deleteUidLimiter) {
      const uidLimit = await deleteUidLimiter.limit({ key: "media-del:" + user.uid });
      if (!uidLimit.success) {
        return jsonResponse({ error: "Too many media deletions. Please wait and try again." }, 429);
      }
    }
    const stub = env.MEDIA_STORE.get(env.MEDIA_STORE.idFromName(mediaId));
    return stub.fetch("https://media-store.internal/blob", {
      method: "DELETE",
      headers: { "X-InChat-Owner-Uid": user.uid },
    });
  }

  return jsonResponse({ error: "Method not allowed" }, 405);
}

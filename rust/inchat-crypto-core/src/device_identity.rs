use chacha20poly1305::aead::{Aead, KeyInit, Payload};
use chacha20poly1305::{ChaCha20Poly1305, Nonce};
use jni::objects::{JByteArray, JObject, JString, JValue};
use jni::sys::{jboolean, jbyteArray, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use serde_json::{json, Value};
use std::panic::{catch_unwind, AssertUnwindSafe};
use vodozemac::olm::{Account, AccountPickle, OlmMessage};
use vodozemac::{Curve25519PublicKey, Ed25519PublicKey, Ed25519Signature, KeyId};
use crate::megolm::{InboundGroupSession, OutboundGroupSession};
use sha2::{Digest, Sha256};
use zeroize::Zeroize;

const DEVICE_STATE_HEADER_V1: &[u8; 6] = b"ICDEV\x01";
const DEVICE_STATE_HEADER_V2: &[u8; 6] = b"ICDEV\x02";
const MAX_DEVICE_STATE_BYTES: usize = 8 * 1024 * 1024;
const INITIAL_ONE_TIME_KEY_COUNT: usize = 20;
const SIGNATURE_CONTEXT: &str = "INCHAT_OLM_PUBLIC_KEY_V1";

fn valid_device_id(device_id: &str) -> bool {
    !device_id.is_empty()
        && device_id.len() <= 64
        && device_id
            .bytes()
            .all(|byte| byte.is_ascii_alphanumeric() || byte == b'-' || byte == b'_')
}

fn valid_receipt_id(receipt_id: &str) -> bool {
    receipt_id.len() == 64 && receipt_id.bytes().all(|byte| byte.is_ascii_hexdigit())
}

struct PendingDecryption {
    session_id: String,
    ciphertext: Vec<u8>,
    plaintext: String,
}

impl Drop for PendingDecryption {
    fn drop(&mut self) {
        // Pending plaintext is sensitive even though the persisted device-state
        // file is encrypted. Clear the in-memory copies when a receipt is finalized
        // or a partially restored state is discarded.
        self.session_id.zeroize();
        self.ciphertext.zeroize();
        self.plaintext.zeroize();
    }
}

struct StoredOutboundGroupSession {
    membership_epoch: u64,
    sender_user_id: String,
    sender_device_id: String,
    /// SHA-256 over the canonical membership/role snapshot and sorted
    /// SAS-trusted account/device roster. Empty only for legacy state.
    target_roster_fingerprint: String,
    session: OutboundGroupSession,
}

/// A Megolm receive-ratchet advance that is durable until the Room message
/// and replay ledger have committed. It is bound to the original Olm receipt.
struct PendingGroupDecryption {
    owner_user_id: String,
    group_id: String,
    membership_epoch: u64,
    message_id: String,
    sender_user_id: String,
    sender_device_id: String,
    session_id: String,
    message_index: u32,
    sent_at_millis: u64,
    received_at_millis: u64,
    ciphertext: Vec<u8>,
    plaintext: Vec<u8>,
}

impl Drop for PendingGroupDecryption {
    fn drop(&mut self) {
        self.owner_user_id.zeroize();
        self.group_id.zeroize();
        self.message_id.zeroize();
        self.sender_user_id.zeroize();
        self.sender_device_id.zeroize();
        self.session_id.zeroize();
        self.ciphertext.zeroize();
        self.plaintext.zeroize();
    }
}

struct StoredInboundGroupSession {
    group_id: String,
    membership_epoch: u64,
    sender_user_id: String,
    sender_device_id: String,
    session: InboundGroupSession,
}

/// An encrypted Megolm sender message staged until its per-device Olm fan-out
/// has been durably committed to the Room outbox.
struct PendingOutboundMegolmMessage {
    owner_user_id: String,
    group_id: String,
    membership_epoch: u64,
    message_id: String,
    sender_user_id: String,
    sender_device_id: String,
    session_id: String,
    message_index: u32,
    sent_at_millis: u64,
    plaintext_sha256: Vec<u8>,
    ciphertext: Vec<u8>,
}

impl Drop for PendingOutboundMegolmMessage {
    fn drop(&mut self) {
        self.owner_user_id.zeroize();
        self.group_id.zeroize();
        self.message_id.zeroize();
        self.sender_user_id.zeroize();
        self.sender_device_id.zeroize();
        self.session_id.zeroize();
        self.plaintext_sha256.zeroize();
        self.ciphertext.zeroize();
    }
}

struct DeviceCryptoState {
    account: Account,
    sessions: std::collections::BTreeMap<String, vodozemac::olm::Session>,
    /// Verified remote Curve25519 identity for each established Olm session.
    /// This is public metadata, persisted inside the Keystore-encrypted device state.
    session_remote_identity_keys: std::collections::BTreeMap<String, String>,
    /// Direct outbound sessions become reusable only after the initial prekey
    /// delivery is durably acknowledged, and only on the relay that accepted it.
    session_relay_routes: std::collections::BTreeMap<String, String>,
    pending_decryptions: std::collections::BTreeMap<String, PendingDecryption>,
    /// Advanced inbound Megolm ratchets with durable plaintext awaiting Room commit.
    pending_group_decryptions: std::collections::BTreeMap<String, PendingGroupDecryption>,
    /// Sender ratchets advanced with ciphertext waiting for durable per-device outbox commit.
    pending_outbound_group_messages: std::collections::BTreeMap<String, PendingOutboundMegolmMessage>,
    /// One active sender ratchet per local device and group.
    outbound_group_sessions: std::collections::BTreeMap<String, StoredOutboundGroupSession>,
    /// Retired sender ratchets remain available for incomplete key distributions and staged messages.
    retired_outbound_group_sessions: std::collections::BTreeMap<String, StoredOutboundGroupSession>,
    /// Inbound group ratchets keyed by their complete sender/epoch/session identity.
    inbound_group_sessions: std::collections::BTreeMap<String, StoredInboundGroupSession>,
}

fn valid_group_id(group_id: &str) -> bool {
    !group_id.is_empty()
        && group_id.len() <= 128
        && group_id.bytes().all(|byte| {
            byte.is_ascii_alphanumeric() || byte == b'-' || byte == b'_'
        })
}

fn valid_user_id(user_id: &str) -> bool {
    !user_id.is_empty()
        && user_id.len() <= 128
        && user_id.bytes().all(|byte| {
            byte.is_ascii_alphanumeric() || byte == b'-' || byte == b'_'
        })
}

fn valid_olm_relay_route(route: &str) -> bool {
    matches!(route, "firebase" | "cloudflare")
}

fn inbound_group_session_key(
    group_id: &str,
    membership_epoch: u64,
    sender_user_id: &str,
    sender_device_id: &str,
    session_id: &str,
) -> String {
    format!(
        "{group_id}|{membership_epoch}|{sender_user_id}|{sender_device_id}|{session_id}"
    )
}

fn existing_outbound_group_session_metadata(
    state: &DeviceCryptoState,
    group_id: &str,
    membership_epoch: u64,
    sender_user_id: &str,
    sender_device_id: &str,
) -> Result<(String, String), &'static str> {
    if !valid_group_id(group_id) ||
        membership_epoch == 0 ||
        !valid_user_id(sender_user_id) ||
        !valid_device_id(sender_device_id) {
        return Err("Existing outbound Megolm session metadata is invalid");
    }
    let stored = state.outbound_group_sessions.get(group_id)
        .ok_or("Outbound Megolm session does not exist")?;
    if stored.membership_epoch != membership_epoch ||
        stored.sender_user_id != sender_user_id ||
        stored.sender_device_id != sender_device_id {
        return Err("Outbound Megolm session does not match its owner or epoch");
    }
    Ok((
        stored.session.session_id(),
        stored.target_roster_fingerprint.clone(),
    ))
}

#[allow(dead_code)]
fn existing_outbound_group_session_id(
    state: &DeviceCryptoState,
    group_id: &str,
    membership_epoch: u64,
    sender_user_id: &str,
    sender_device_id: &str,
) -> Result<String, &'static str> {
    existing_outbound_group_session_metadata(
        state, group_id, membership_epoch, sender_user_id, sender_device_id,
    ).map(|(session_id, _)| session_id)
}

fn outbound_group_session_archive_key(
    group_id: &str,
    membership_epoch: u64,
    sender_user_id: &str,
    sender_device_id: &str,
    session_id: &str,
) -> String {
    format!("{group_id}|{membership_epoch}|{sender_user_id}|{sender_device_id}|{session_id}")
}

fn valid_roster_fingerprint(value: &str) -> bool {
    value.len() == 64 && value.bytes().all(|byte| byte.is_ascii_hexdigit())
}

fn ensure_outbound_group_session(
    state: &mut DeviceCryptoState,
    group_id: &str,
    membership_epoch: u64,
    sender_user_id: &str,
    sender_device_id: &str,
    target_roster_fingerprint: &str,
) -> Result<(String, bool), &'static str> {
    if !valid_group_id(group_id) ||
        membership_epoch == 0 ||
        !valid_user_id(sender_user_id) ||
        !valid_device_id(sender_device_id) ||
        !valid_roster_fingerprint(target_roster_fingerprint) {
        return Err("Outbound Megolm session metadata or target roster fingerprint is invalid");
    }

    if let Some(existing) = state.outbound_group_sessions.get(group_id) {
        if membership_epoch < existing.membership_epoch {
            return Err("Cannot restore an outbound Megolm session for a stale membership epoch");
        }
        if membership_epoch == existing.membership_epoch {
            if existing.sender_user_id != sender_user_id ||
                existing.sender_device_id != sender_device_id {
                return Err("Outbound Megolm session sender identity does not match");
            }
            if existing.target_roster_fingerprint == target_roster_fingerprint {
                return Ok((existing.session.session_id(), false));
            }
        }
    }

    // Keep the previous exact ratchet so unfinished distribution recovery can
    // export that session's key. Never silently replace the only copy.
    if let Some(previous) = state.outbound_group_sessions.remove(group_id) {
        let previous_session_id = previous.session.session_id();
        let archive_key = outbound_group_session_archive_key(
            group_id,
            previous.membership_epoch,
            &previous.sender_user_id,
            &previous.sender_device_id,
            &previous_session_id,
        );
        if state.retired_outbound_group_sessions.contains_key(&archive_key) {
            state.outbound_group_sessions.insert(group_id.to_owned(), previous);
            return Err("Retired outbound Megolm session identity already exists");
        }
        if state.outbound_group_sessions.len() + state.retired_outbound_group_sessions.len() >= 1_000 {
            // Restore the active value before returning; failed rotation is atomic.
            state.outbound_group_sessions.insert(group_id.to_owned(), previous);
            return Err("Too many retained outbound Megolm sessions; retire completed distributions first");
        }
        state.retired_outbound_group_sessions.insert(archive_key, previous);
    } else if state.outbound_group_sessions.len() + state.retired_outbound_group_sessions.len() >= 1_000 {
        return Err("Too many retained outbound Megolm sessions");
    }

    let session = OutboundGroupSession::new();
    let session_id = session.session_id();
    state.outbound_group_sessions.insert(
        group_id.to_owned(),
        StoredOutboundGroupSession {
            membership_epoch,
            sender_user_id: sender_user_id.to_owned(),
            sender_device_id: sender_device_id.to_owned(),
            target_roster_fingerprint: target_roster_fingerprint.to_ascii_lowercase(),
            session,
        },
    );
    Ok((session_id, true))
}

fn find_outbound_group_session_by_id<'a>(
    state: &'a DeviceCryptoState,
    group_id: &str,
    membership_epoch: u64,
    sender_user_id: &str,
    sender_device_id: &str,
    expected_session_id: &str,
) -> Option<&'a StoredOutboundGroupSession> {
    let active = state.outbound_group_sessions.get(group_id).filter(|stored| {
        stored.membership_epoch == membership_epoch &&
            stored.sender_user_id == sender_user_id &&
            stored.sender_device_id == sender_device_id &&
            stored.session.session_id() == expected_session_id
    });
    if active.is_some() {
        return active;
    }
    let archive_key = outbound_group_session_archive_key(
        group_id,
        membership_epoch,
        sender_user_id,
        sender_device_id,
        expected_session_id,
    );
    state.retired_outbound_group_sessions.get(&archive_key).filter(|stored| {
        stored.membership_epoch == membership_epoch &&
            stored.sender_user_id == sender_user_id &&
            stored.sender_device_id == sender_device_id &&
            stored.session.session_id() == expected_session_id
    })
}

fn existing_outbound_group_session_id_exact(
    state: &DeviceCryptoState,
    group_id: &str,
    membership_epoch: u64,
    sender_user_id: &str,
    sender_device_id: &str,
    expected_session_id: &str,
) -> Result<String, &'static str> {
    if !valid_group_id(group_id) ||
        membership_epoch == 0 ||
        !valid_user_id(sender_user_id) ||
        !valid_device_id(sender_device_id) ||
        expected_session_id.len() < 16 ||
        expected_session_id.len() > 128 {
        return Err("Existing outbound Megolm session identity is invalid");
    }
    let stored = find_outbound_group_session_by_id(
        state, group_id, membership_epoch, sender_user_id, sender_device_id, expected_session_id,
    ).ok_or("Exact outbound Megolm session does not exist")?;
    Ok(stored.session.session_id())
}

fn export_outbound_group_session_key_for_id(
    state: &DeviceCryptoState,
    group_id: &str,
    membership_epoch: u64,
    sender_user_id: &str,
    sender_device_id: &str,
    expected_session_id: &str,
) -> Result<Vec<u8>, &'static str> {
    let stored = find_outbound_group_session_by_id(
        state, group_id, membership_epoch, sender_user_id, sender_device_id, expected_session_id,
    ).ok_or("Exact outbound Megolm session does not exist")?;
    Ok(stored.session.export_session_key())
}

fn export_outbound_group_session_key(
    state: &DeviceCryptoState,
    group_id: &str,
    membership_epoch: u64,
    sender_user_id: &str,
    sender_device_id: &str,
) -> Result<Vec<u8>, &'static str> {
    let stored = state
        .outbound_group_sessions
        .get(group_id)
        .ok_or("Outbound Megolm session does not exist")?;
    if stored.membership_epoch != membership_epoch ||
        stored.sender_user_id != sender_user_id ||
        stored.sender_device_id != sender_device_id {
        return Err("Outbound Megolm session does not match the current group epoch or sender");
    }
    Ok(stored.session.export_session_key())
}

fn import_inbound_group_session(
    state: &mut DeviceCryptoState,
    group_id: &str,
    membership_epoch: u64,
    sender_user_id: &str,
    sender_device_id: &str,
    expected_session_id: &str,
    session_key: &[u8],
) -> Result<bool, &'static str> {
    if !valid_group_id(group_id) ||
        membership_epoch == 0 ||
        !valid_user_id(sender_user_id) ||
        !valid_device_id(sender_device_id) ||
        expected_session_id.is_empty() ||
        expected_session_id.len() > 128 {
        return Err("Inbound Megolm session metadata is invalid");
    }
    let session = InboundGroupSession::from_session_key(session_key)?;
    if session.session_id() != expected_session_id {
        return Err("Imported Megolm key does not match the expected session ID");
    }

    // A Megolm signing/session identity must never be reused for a
    // different group, epoch, or sender binding.
    if state.inbound_group_sessions.values().any(|existing| {
        existing.session.session_id() == expected_session_id &&
            (existing.group_id != group_id ||
                existing.membership_epoch != membership_epoch ||
                existing.sender_user_id != sender_user_id ||
                existing.sender_device_id != sender_device_id)
    }) {
        return Err("Megolm session ID is already bound to another group epoch or sender");
    }

    let key = inbound_group_session_key(
        group_id,
        membership_epoch,
        sender_user_id,
        sender_device_id,
        expected_session_id,
    );
    if let Some(existing) = state.inbound_group_sessions.get(&key) {
        if existing.group_id != group_id ||
            existing.membership_epoch != membership_epoch ||
            existing.sender_user_id != sender_user_id ||
            existing.sender_device_id != sender_device_id ||
            existing.session.session_id() != expected_session_id {
            return Err("Existing inbound Megolm session metadata conflicts");
        }
        // Preserve the existing receive ratchet when an exact distribution is
        // delivered again. Re-importing the key would reset replay progress.
        return Ok(false);
    }
    if state.inbound_group_sessions.len() >= 10_000 {
        return Err("Too many inbound Megolm sessions are stored on this device");
    }

    state.inbound_group_sessions.insert(
        key,
        StoredInboundGroupSession {
            group_id: group_id.to_owned(),
            membership_epoch,
            sender_user_id: sender_user_id.to_owned(),
            sender_device_id: sender_device_id.to_owned(),
            session,
        },
    );
    Ok(true)
}

fn prepare_inbound_megolm_decryption(
    state: &mut DeviceCryptoState,
    receipt_id: &str,
    owner_user_id: &str,
    group_id: &str,
    membership_epoch: u64,
    message_id: &str,
    sender_user_id: &str,
    sender_device_id: &str,
    session_id: &str,
    expected_message_index: u32,
    sent_at_millis: u64,
    received_at_millis: u64,
    ciphertext: &[u8],
) -> Result<(), &'static str> {
    if !valid_receipt_id(receipt_id)
        || !valid_user_id(owner_user_id)
        || !valid_group_id(group_id)
        || membership_epoch == 0
        || !valid_user_id(message_id)
        || !valid_user_id(sender_user_id)
        || !valid_device_id(sender_device_id)
        || session_id.len() < 16
        || session_id.len() > 128
        || !session_id.bytes().all(|b| {
            b.is_ascii_alphanumeric() || b == b'_' || b == b'-' || b == b'+' || b == b'/' || b == b'='
        })
        || sent_at_millis > i64::MAX as u64
        || received_at_millis > i64::MAX as u64
    {
        return Err("Inbound Megolm message metadata is invalid");
    }
    if ciphertext.is_empty() || ciphertext.len() > crate::megolm::MAX_GROUP_CIPHERTEXT_BYTES {
        return Err("Inbound Megolm ciphertext has an invalid size");
    }

    if let Some(pending) = state.pending_group_decryptions.get(receipt_id) {
        if pending.owner_user_id == owner_user_id
            && pending.group_id == group_id
            && pending.membership_epoch == membership_epoch
            && pending.message_id == message_id
            && pending.sender_user_id == sender_user_id
            && pending.sender_device_id == sender_device_id
            && pending.session_id == session_id
            && pending.message_index == expected_message_index
            && pending.sent_at_millis == sent_at_millis
            && pending.received_at_millis == received_at_millis
            && pending.ciphertext == ciphertext
        {
            // The receipt was already staged. Return the exact stored plaintext;
            // never advance the receive ratchet twice for a retry.
            return Ok(());
        }
        return Err("Inbound receipt ID is already bound to different Megolm content");
    }

    if state.pending_group_decryptions.values().any(|pending| {
        pending.group_id == group_id
            && pending.membership_epoch == membership_epoch
            && pending.sender_user_id == sender_user_id
            && pending.sender_device_id == sender_device_id
            && pending.session_id == session_id
            && pending.message_index == expected_message_index
    }) {
        return Err("Megolm message index already has another pending receipt");
    }
    if state.pending_group_decryptions.len() >= 64 {
        return Err("Too many pending Megolm decryptions; finalize committed group receipts first");
    }

    let inbound_key = inbound_group_session_key(
        group_id,
        membership_epoch,
        sender_user_id,
        sender_device_id,
        session_id,
    );
    let stored = state
        .inbound_group_sessions
        .get_mut(&inbound_key)
        .ok_or("No imported inbound Megolm session matches this group, epoch, and sender")?;
    if stored.group_id != group_id
        || stored.membership_epoch != membership_epoch
        || stored.sender_user_id != sender_user_id
        || stored.sender_device_id != sender_device_id
        || stored.session.session_id() != session_id
    {
        return Err("Imported Megolm session metadata does not match the authenticated message");
    }

    let (mut plaintext, actual_index) = stored.session.decrypt(ciphertext)?;
    if actual_index != expected_message_index {
        plaintext.zeroize();
        return Err("Megolm ciphertext message index does not match its authenticated Olm payload");
    }
    if plaintext.is_empty()
        || plaintext.len() > crate::megolm::MAX_GROUP_PLAINTEXT_BYTES
        || std::str::from_utf8(&plaintext).is_err()
    {
        plaintext.zeroize();
        return Err("Decrypted Megolm plaintext is empty, oversized, or not valid UTF-8");
    }

    // The advanced inbound ratchet and recoverable plaintext enter the same
    // encrypted device-state snapshot. If persistence fails, this state is
    // dropped and the previously saved ratchet remains unchanged.
    state.pending_group_decryptions.insert(
        receipt_id.to_owned(),
        PendingGroupDecryption {
            owner_user_id: owner_user_id.to_owned(),
            group_id: group_id.to_owned(),
            membership_epoch,
            message_id: message_id.to_owned(),
            sender_user_id: sender_user_id.to_owned(),
            sender_device_id: sender_device_id.to_owned(),
            session_id: session_id.to_owned(),
            message_index: actual_index,
            sent_at_millis,
            received_at_millis,
            ciphertext: ciphertext.to_vec(),
            plaintext,
        },
    );
    Ok(())
}

fn pending_megolm_decryption_json(
    receipt_id: &str,
    pending: &PendingGroupDecryption,
) -> Result<String, &'static str> {
    let plaintext = std::str::from_utf8(&pending.plaintext)
        .map_err(|_| "Staged Megolm plaintext is not valid UTF-8")?;
    serde_json::to_string(&json!({
        "receiptId": receipt_id,
        "ownerUserId": pending.owner_user_id,
        "groupId": pending.group_id,
        "membershipEpoch": pending.membership_epoch,
        "messageId": pending.message_id,
        "senderUserId": pending.sender_user_id,
        "senderDeviceId": pending.sender_device_id,
        "sessionId": pending.session_id,
        "messageIndex": pending.message_index,
        "sentAtMillis": pending.sent_at_millis,
        "receivedAtMillis": pending.received_at_millis,
        "ciphertext": pending.ciphertext,
        "plaintext": plaintext
    }))
    .map_err(|_| "Could not encode staged Megolm plaintext")
}

fn finalize_pending_megolm_decryption(
    state: &mut DeviceCryptoState,
    receipt_id: &str,
) -> Result<bool, &'static str> {
    if !valid_receipt_id(receipt_id) {
        return Err("Inbound Megolm receipt ID must be a SHA-256 hex digest");
    }
    // Idempotent: a retry after a successful native clear is safe.
    Ok(state.pending_group_decryptions.remove(receipt_id).is_some())
}

fn prepare_outbound_megolm_message(
    state: &mut DeviceCryptoState,
    owner_user_id: &str,
    group_id: &str,
    membership_epoch: u64,
    message_id: &str,
    sender_user_id: &str,
    sender_device_id: &str,
    sent_at_millis: u64,
    plaintext: &[u8],
) -> Result<crate::megolm::EncryptedGroupMessage, &'static str> {
    if !valid_user_id(owner_user_id)
        || owner_user_id != sender_user_id
        || !valid_group_id(group_id)
        || membership_epoch == 0
        || !valid_user_id(message_id)
        || !valid_user_id(sender_user_id)
        || !valid_device_id(sender_device_id)
        || sent_at_millis > i64::MAX as u64
    {
        return Err("Outbound Megolm message metadata is invalid");
    }
    if plaintext.is_empty()
        || plaintext.len() > crate::megolm::MAX_GROUP_PLAINTEXT_BYTES
        || std::str::from_utf8(plaintext).is_err()
    {
        return Err("Outbound Megolm plaintext is empty, oversized, or not valid UTF-8");
    }

    let plaintext_sha256 = Sha256::digest(plaintext).to_vec();
    if let Some(pending) = state.pending_outbound_group_messages.get(message_id) {
        if pending.owner_user_id == owner_user_id
            && pending.group_id == group_id
            && pending.membership_epoch == membership_epoch
            && pending.message_id == message_id
            && pending.sender_user_id == sender_user_id
            && pending.sender_device_id == sender_device_id
            && pending.sent_at_millis == sent_at_millis
            && pending.plaintext_sha256 == plaintext_sha256
        {
            // A retry before Room outbox commit must reuse the exact ciphertext
            // and message index; never advance the sender ratchet twice.
            return Ok(crate::megolm::EncryptedGroupMessage {
                session_id: pending.session_id.clone(),
                message_index: pending.message_index,
                ciphertext: pending.ciphertext.clone(),
            });
        }
        return Err("Outbound message ID is already staged with different content or routing");
    }
    if state.pending_outbound_group_messages.values().any(|pending| {
        pending.group_id == group_id
            && pending.membership_epoch == membership_epoch
            && pending.sender_device_id == sender_device_id
            && pending.message_index == u32::MAX
    }) {
        return Err("Outbound Megolm session has an invalid pending message index");
    }
    if state.pending_outbound_group_messages.len() >= 128 {
        return Err("Too many pending outbound Megolm messages; commit the Room outbox first");
    }

    let (session_id, encrypted) = {
        let stored = state
            .outbound_group_sessions
            .get_mut(group_id)
            .ok_or("Outbound Megolm session does not exist")?;
        if stored.membership_epoch != membership_epoch
            || stored.sender_user_id != sender_user_id
            || stored.sender_device_id != sender_device_id
        {
            return Err("Outbound Megolm session is not bound to the requested group epoch and sender");
        }
        let session_id = stored.session.session_id();
        let encrypted = stored.session.encrypt(plaintext)?;
        (session_id, encrypted)
    };
    if encrypted.message_index == u32::MAX
        || encrypted.session_id != session_id
        || encrypted.ciphertext.is_empty()
        || encrypted.ciphertext.len() > crate::megolm::MAX_GROUP_CIPHERTEXT_BYTES
    {
        return Err("Outbound Megolm ciphertext metadata is invalid");
    }
    let message_index = encrypted.message_index;
    let ciphertext = encrypted.ciphertext;
    state.pending_outbound_group_messages.insert(
        message_id.to_owned(),
        PendingOutboundMegolmMessage {
            owner_user_id: owner_user_id.to_owned(),
            group_id: group_id.to_owned(),
            membership_epoch,
            message_id: message_id.to_owned(),
            sender_user_id: sender_user_id.to_owned(),
            sender_device_id: sender_device_id.to_owned(),
            session_id: session_id.clone(),
            message_index,
            sent_at_millis,
            plaintext_sha256,
            ciphertext: ciphertext.clone(),
        },
    );
    Ok(crate::megolm::EncryptedGroupMessage {
        session_id,
        message_index,
        ciphertext,
    })
}

fn pending_outbound_megolm_message_json(
    pending: &PendingOutboundMegolmMessage,
) -> Result<String, &'static str> {
    serde_json::to_string(&json!({
        "ownerUserId": pending.owner_user_id,
        "groupId": pending.group_id,
        "membershipEpoch": pending.membership_epoch,
        "messageId": pending.message_id,
        "senderUserId": pending.sender_user_id,
        "senderDeviceId": pending.sender_device_id,
        "sessionId": pending.session_id,
        "messageIndex": pending.message_index,
        "sentAtMillis": pending.sent_at_millis,
        "ciphertext": pending.ciphertext
    }))
    .map_err(|_| "Could not encode pending outbound Megolm message")
}

fn finalize_pending_outbound_megolm_message(
    state: &mut DeviceCryptoState,
    message_id: &str,
) -> Result<bool, &'static str> {
    if !valid_user_id(message_id) {
        return Err("Outbound Megolm message ID is invalid");
    }
    Ok(state.pending_outbound_group_messages.remove(message_id).is_some())
}

fn encode_device_crypto_state(
    device_id: &str,
    state: &DeviceCryptoState,
) -> Result<Vec<u8>, &'static str> {
    if !valid_device_id(device_id) {
        return Err("Device ID has an invalid format");
    }
    let account = serde_json::to_value(state.account.pickle())
        .map_err(|_| "Olm device account serialization failed")?;
    let mut sessions = serde_json::Map::new();
    for (id, session) in &state.sessions {
        sessions.insert(
            id.clone(),
            serde_json::to_value(session.pickle())
                .map_err(|_| "Olm session serialization failed")?,
        );
    }
    if state.session_remote_identity_keys.len() > state.sessions.len() {
        return Err("Saved Olm peer-identity map contains too many entries");
    }
    let mut session_remote_identity_keys = serde_json::Map::new();
    for (session_id, remote_identity_key) in &state.session_remote_identity_keys {
        if !state.sessions.contains_key(session_id) {
            return Err("Saved Olm peer identity references a missing session");
        }
        let parsed = Curve25519PublicKey::from_base64(remote_identity_key)
            .map_err(|_| "Saved Olm peer identity key is invalid")?;
        session_remote_identity_keys.insert(session_id.clone(), json!(parsed.to_base64()));
    }
    if state.session_relay_routes.len() > state.sessions.len() {
        return Err("Saved Olm relay-route map contains too many entries");
    }
    let mut session_relay_routes = serde_json::Map::new();
    for (session_id, relay_route) in &state.session_relay_routes {
        if !state.sessions.contains_key(session_id)
            || !state.session_remote_identity_keys.contains_key(session_id)
            || !valid_olm_relay_route(relay_route)
        {
            return Err("Saved Olm relay route references an invalid session or relay");
        }
        session_relay_routes.insert(session_id.clone(), json!(relay_route));
    }
    let mut pending_decryptions = serde_json::Map::new();
    for (receipt_id, pending) in &state.pending_decryptions {
        pending_decryptions.insert(
            receipt_id.clone(),
            json!({
                "sessionId": pending.session_id,
                "ciphertext": pending.ciphertext,
                "plaintext": pending.plaintext
            }),
        );
    }

    if state.pending_group_decryptions.len() > 64 {
        return Err("Too many pending Megolm decryptions; finalize committed group receipts first");
    }
    if state.pending_outbound_group_messages.len() > 128 {
        return Err("Too many pending outbound Megolm messages; commit the outbox first");
    }
    let mut pending_group_decryptions = serde_json::Map::new();
    for (receipt_id, pending) in &state.pending_group_decryptions {
        if !valid_receipt_id(receipt_id)
            || !valid_user_id(&pending.owner_user_id)
            || !valid_group_id(&pending.group_id)
            || pending.membership_epoch == 0
            || !valid_user_id(&pending.message_id)
            || !valid_user_id(&pending.sender_user_id)
            || !valid_device_id(&pending.sender_device_id)
            || pending.session_id.len() < 16
            || pending.session_id.len() > 128
            || pending.sent_at_millis > i64::MAX as u64
            || pending.received_at_millis > i64::MAX as u64
            || pending.ciphertext.is_empty()
            || pending.ciphertext.len() > crate::megolm::MAX_GROUP_CIPHERTEXT_BYTES
            || pending.plaintext.is_empty()
            || pending.plaintext.len() > crate::megolm::MAX_GROUP_PLAINTEXT_BYTES
            || std::str::from_utf8(&pending.plaintext).is_err()
        {
            return Err("Saved pending Megolm decryption metadata is invalid");
        }
        pending_group_decryptions.insert(
            receipt_id.clone(),
            json!({
                "ownerUserId": pending.owner_user_id,
                "groupId": pending.group_id,
                "membershipEpoch": pending.membership_epoch,
                "messageId": pending.message_id,
                "senderUserId": pending.sender_user_id,
                "senderDeviceId": pending.sender_device_id,
                "sessionId": pending.session_id,
                "messageIndex": pending.message_index,
                "sentAtMillis": pending.sent_at_millis,
                "receivedAtMillis": pending.received_at_millis,
                "ciphertext": pending.ciphertext,
                "plaintext": pending.plaintext
            }),
        );
    }

    let mut pending_outbound_group_messages = serde_json::Map::new();
    for (message_id, pending) in &state.pending_outbound_group_messages {
        if !valid_user_id(message_id)
            || !valid_user_id(&pending.owner_user_id)
            || !valid_group_id(&pending.group_id)
            || pending.membership_epoch == 0
            || pending.message_id != *message_id
            || !valid_user_id(&pending.sender_user_id)
            || pending.sender_device_id != device_id
            || pending.session_id.len() < 16
            || pending.session_id.len() > 128
            || pending.message_index == u32::MAX
            || pending.sent_at_millis > i64::MAX as u64
            || pending.plaintext_sha256.len() != 32
            || pending.ciphertext.is_empty()
            || pending.ciphertext.len() > crate::megolm::MAX_GROUP_CIPHERTEXT_BYTES
        {
            return Err("Saved pending outbound Megolm message metadata is invalid");
        }
        pending_outbound_group_messages.insert(
            message_id.clone(),
            json!({
                "ownerUserId": pending.owner_user_id,
                "groupId": pending.group_id,
                "membershipEpoch": pending.membership_epoch,
                "messageId": pending.message_id,
                "senderUserId": pending.sender_user_id,
                "senderDeviceId": pending.sender_device_id,
                "sessionId": pending.session_id,
                "messageIndex": pending.message_index,
                "sentAtMillis": pending.sent_at_millis,
                "plaintextSha256": pending.plaintext_sha256,
                "ciphertext": pending.ciphertext
            }),
        );
    }

    if state.outbound_group_sessions.len() + state.retired_outbound_group_sessions.len() > 1_000 ||
        state.inbound_group_sessions.len() > 10_000 {
        return Err("Olm device state contains too many Megolm sessions");
    }

    let mut outbound_group_sessions = serde_json::Map::new();
    for (group_id, stored) in &state.outbound_group_sessions {
        if !valid_group_id(group_id) ||
            stored.membership_epoch == 0 ||
            !valid_user_id(&stored.sender_user_id) ||
            stored.sender_device_id != device_id ||
            !(stored.target_roster_fingerprint.is_empty() ||
                valid_roster_fingerprint(&stored.target_roster_fingerprint)) {
            return Err("Saved outbound Megolm session metadata is invalid");
        }
        let session_id = stored.session.session_id();
        let mut pickle = stored.session.serialize_for_encrypted_storage()?;
        let pickle_result = serde_json::from_slice::<Value>(&pickle);
        pickle.zeroize();
        let pickle_value =
            pickle_result.map_err(|_| "Outbound Megolm pickle could not be encoded")?;
        outbound_group_sessions.insert(
            group_id.clone(),
            json!({
                "membershipEpoch": stored.membership_epoch,
                "senderUserId": stored.sender_user_id,
                "senderDeviceId": stored.sender_device_id,
                "targetRosterFingerprint": stored.target_roster_fingerprint,
                "sessionId": session_id,
                "pickle": pickle_value,
            }),
        );
    }

    let mut retired_outbound_group_sessions = serde_json::Map::new();
    if state.retired_outbound_group_sessions.len() + state.outbound_group_sessions.len() > 1_000 {
        return Err("Olm device state contains too many outbound Megolm sessions");
    }
    for (archive_key, stored) in &state.retired_outbound_group_sessions {
        let group_id = archive_key.split('|').next()
            .filter(|id| valid_group_id(id))
            .ok_or("Retired outbound Megolm archive key has an invalid group ID")?;
        if stored.membership_epoch == 0 ||
            !valid_user_id(&stored.sender_user_id) ||
            stored.sender_device_id != device_id ||
            !(stored.target_roster_fingerprint.is_empty() ||
                valid_roster_fingerprint(&stored.target_roster_fingerprint)) {
            return Err("Saved retired outbound Megolm session metadata is invalid");
        }
        let session_id = stored.session.session_id();
        if archive_key != &outbound_group_session_archive_key(
            group_id,
            stored.membership_epoch,
            &stored.sender_user_id,
            &stored.sender_device_id,
            &session_id,
        ) {
            return Err("Retired outbound Megolm archive key does not match its metadata");
        }
        let mut pickle = stored.session.serialize_for_encrypted_storage()?;
        let pickle_result = serde_json::from_slice::<Value>(&pickle);
        pickle.zeroize();
        let pickle_value =
            pickle_result.map_err(|_| "Retired outbound Megolm pickle could not be encoded")?;
        retired_outbound_group_sessions.insert(
            archive_key.clone(),
            json!({
                "groupId": group_id,
                "membershipEpoch": stored.membership_epoch,
                "senderUserId": stored.sender_user_id,
                "senderDeviceId": stored.sender_device_id,
                "targetRosterFingerprint": stored.target_roster_fingerprint,
                "sessionId": session_id,
                "pickle": pickle_value,
            }),
        );
    }

    let mut inbound_group_sessions = serde_json::Map::new();
    for (key, stored) in &state.inbound_group_sessions {
        if !valid_group_id(&stored.group_id) ||
            stored.membership_epoch == 0 ||
            !valid_user_id(&stored.sender_user_id) ||
            !valid_device_id(&stored.sender_device_id) {
            return Err("Saved inbound Megolm session metadata is invalid");
        }
        let session_id = stored.session.session_id();
        if key != &inbound_group_session_key(
            &stored.group_id,
            stored.membership_epoch,
            &stored.sender_user_id,
            &stored.sender_device_id,
            &session_id,
        ) {
            return Err("Saved inbound Megolm session key does not match its metadata");
        }
        let mut pickle = stored.session.serialize_for_encrypted_storage()?;
        let pickle_result = serde_json::from_slice::<Value>(&pickle);
        pickle.zeroize();
        let pickle_value =
            pickle_result.map_err(|_| "Inbound Megolm pickle could not be encoded")?;
        inbound_group_sessions.insert(
            key.clone(),
            json!({
                "groupId": stored.group_id,
                "membershipEpoch": stored.membership_epoch,
                "senderUserId": stored.sender_user_id,
                "senderDeviceId": stored.sender_device_id,
                "sessionId": session_id,
                "pickle": pickle_value,
            }),
        );
    }

    let mut serialized = serde_json::to_vec(&json!({
        "account": account,
        "sessions": sessions,
        "sessionRemoteIdentityKeys": session_remote_identity_keys,
        "sessionRelayRoutes": session_relay_routes,
        "pendingDecryptions": pending_decryptions,
        "pendingGroupDecryptions": pending_group_decryptions,
        "pendingOutboundGroupMessages": pending_outbound_group_messages,
        "outboundGroupSessions": outbound_group_sessions,
        "retiredOutboundGroupSessions": retired_outbound_group_sessions,
        "inboundGroupSessions": inbound_group_sessions
    }))
    .map_err(|_| "Olm device crypto state serialization failed")?;
    let mut blob =
        Vec::with_capacity(DEVICE_STATE_HEADER_V2.len() + 1 + device_id.len() + serialized.len());
    blob.extend_from_slice(DEVICE_STATE_HEADER_V2);
    blob.push(device_id.len() as u8);
    blob.extend_from_slice(device_id.as_bytes());
    blob.extend_from_slice(&serialized);
    serialized.zeroize();
    if blob.len() > MAX_DEVICE_STATE_BYTES {
        blob.zeroize();
        return Err("Olm device crypto state exceeds the storage limit");
    }
    Ok(blob)
}

fn decode_device_crypto_state(
    mut blob: Vec<u8>,
    expected_device_id: &str,
) -> Result<DeviceCryptoState, &'static str> {
    let result = (|| {
        if !valid_device_id(expected_device_id) || blob.len() > MAX_DEVICE_STATE_BYTES {
            return Err("Saved Olm device state has an invalid size or device ID");
        }
        let header = if blob.starts_with(DEVICE_STATE_HEADER_V2) {
            DEVICE_STATE_HEADER_V2
        } else if blob.starts_with(DEVICE_STATE_HEADER_V1) {
            DEVICE_STATE_HEADER_V1
        } else {
            return Err("Saved Olm device state has an unsupported format");
        };
        if blob.len() <= header.len() {
            return Err("Saved Olm device state is truncated");
        }
        let id_len = blob[header.len()] as usize;
        if id_len == 0 || id_len > 64 {
            return Err("Saved Olm device ID has an invalid length");
        }
        let id_start = header.len() + 1;
        let pickle_start = id_start + id_len;
        if pickle_start >= blob.len() {
            return Err("Saved Olm device state is truncated");
        }
        let stored_id = std::str::from_utf8(&blob[id_start..pickle_start])
            .map_err(|_| "Saved Olm device ID is not valid UTF-8")?;
        if stored_id != expected_device_id {
            return Err("Saved Olm state belongs to a different device ID");
        }
        if header == DEVICE_STATE_HEADER_V1 {
            let pickle = serde_json::from_slice::<AccountPickle>(&blob[pickle_start..])
                .map_err(|_| "Saved legacy Olm account could not be decoded")?;
            return Ok(DeviceCryptoState {
                account: Account::from(pickle),
                sessions: std::collections::BTreeMap::new(),
                session_remote_identity_keys: std::collections::BTreeMap::new(),
                session_relay_routes: std::collections::BTreeMap::new(),
                pending_decryptions: std::collections::BTreeMap::new(),
                pending_group_decryptions: std::collections::BTreeMap::new(),
                pending_outbound_group_messages: std::collections::BTreeMap::new(),
                outbound_group_sessions: std::collections::BTreeMap::new(),
                retired_outbound_group_sessions: std::collections::BTreeMap::new(),
                inbound_group_sessions: std::collections::BTreeMap::new(),
            });
        }
        let envelope: Value = serde_json::from_slice(&blob[pickle_start..])
            .map_err(|_| "Saved Olm device crypto state could not be decoded")?;
        let account_pickle = serde_json::from_value::<AccountPickle>(
            envelope
                .get("account")
                .cloned()
                .ok_or("Saved Olm state has no account")?,
        )
        .map_err(|_| "Saved Olm device account could not be decoded")?;
        let values = envelope
            .get("sessions")
            .and_then(Value::as_object)
            .ok_or("Saved Olm device state has invalid sessions")?;
        if values.len() > 10_000 {
            return Err("Saved Olm device state contains too many sessions");
        }
        let mut sessions = std::collections::BTreeMap::new();
        for (id, value) in values {
            if id.is_empty() || id.len() > 128 {
                return Err("Saved Olm session ID has an invalid format");
            }
            let pickle = serde_json::from_value::<vodozemac::olm::SessionPickle>(value.clone())
                .map_err(|_| "Saved Olm session could not be decoded")?;
            let session = vodozemac::olm::Session::from_pickle(pickle);
            if session.session_id() != *id {
                return Err("Saved Olm session ID does not match its pickle");
            }
            sessions.insert(id.clone(), session);
        }
        let mut session_remote_identity_keys = std::collections::BTreeMap::new();
        if let Some(peer_values) = envelope
            .get("sessionRemoteIdentityKeys")
            .and_then(Value::as_object)
        {
            if peer_values.len() > sessions.len() {
                return Err("Saved Olm peer-identity map contains too many entries");
            }
            for (session_id, value) in peer_values {
                if !sessions.contains_key(session_id) {
                    return Err("Saved Olm peer identity references a missing session");
                }
                let remote_identity_key = value
                    .as_str()
                    .ok_or("Saved Olm peer identity is not a string")?;
                let parsed = Curve25519PublicKey::from_base64(remote_identity_key)
                    .map_err(|_| "Saved Olm peer identity key is invalid")?;
                session_remote_identity_keys.insert(session_id.clone(), parsed.to_base64());
            }
        } else if envelope.get("sessionRemoteIdentityKeys").is_some() {
            return Err("Saved Olm peer-identity map has an invalid format");
        }
        let mut session_relay_routes = std::collections::BTreeMap::new();
        if let Some(route_values) = envelope
            .get("sessionRelayRoutes")
            .and_then(Value::as_object)
        {
            if route_values.len() > sessions.len() {
                return Err("Saved Olm relay-route map contains too many entries");
            }
            for (session_id, value) in route_values {
                if !sessions.contains_key(session_id)
                    || !session_remote_identity_keys.contains_key(session_id)
                {
                    return Err("Saved Olm relay route references a missing session identity");
                }
                let route = value
                    .as_str()
                    .ok_or("Saved Olm relay route is not a string")?;
                if !valid_olm_relay_route(route) {
                    return Err("Saved Olm relay route is invalid");
                }
                session_relay_routes.insert(session_id.clone(), route.to_owned());
            }
        } else if envelope.get("sessionRelayRoutes").is_some() {
            return Err("Saved Olm relay-route map has an invalid format");
        }
        let mut pending_decryptions = std::collections::BTreeMap::new();
        if let Some(pending_values) = envelope
            .get("pendingDecryptions")
            .and_then(Value::as_object)
        {
            if pending_values.len() > 256 {
                return Err("Saved Olm state contains too many pending decryptions");
            }
            for (receipt_id, value) in pending_values {
                if !valid_receipt_id(receipt_id) {
                    return Err("Saved pending decryption has an invalid receipt ID");
                }
                let session_id = value
                    .get("sessionId")
                    .and_then(Value::as_str)
                    .ok_or("Saved pending decryption has no session ID")?;
                if session_id.is_empty() || session_id.len() > 128 {
                    return Err("Saved pending decryption has an invalid session ID");
                }
                let ciphertext = value
                    .get("ciphertext")
                    .and_then(Value::as_array)
                    .ok_or("Saved pending decryption has no ciphertext")?
                    .iter()
                    .map(|byte| {
                        byte.as_u64()
                            .and_then(|v| u8::try_from(v).ok())
                            .ok_or("Saved pending ciphertext is invalid")
                    })
                    .collect::<Result<Vec<u8>, _>>()?;
                if ciphertext.len() < 2 || ciphertext.len() > MAX_OLM_WIRE_BYTES {
                    return Err("Saved pending ciphertext has an invalid size");
                }
                let plaintext = value
                    .get("plaintext")
                    .and_then(Value::as_str)
                    .ok_or("Saved pending decryption has no plaintext")?
                    .to_owned();
                if plaintext.len() > MAX_OLM_PLAINTEXT_BYTES {
                    return Err("Saved pending plaintext exceeds the message size limit");
                }
                pending_decryptions.insert(
                    receipt_id.clone(),
                    PendingDecryption {
                        session_id: session_id.to_owned(),
                        ciphertext,
                        plaintext,
                    },
                );
            }
        }
        let mut pending_group_decryptions = std::collections::BTreeMap::new();
        if let Some(values) = envelope
            .get("pendingGroupDecryptions")
            .and_then(Value::as_object)
        {
            if values.len() > 64 {
                return Err("Saved Olm state contains too many pending Megolm decryptions");
            }
            for (receipt_id, value) in values {
                if !valid_receipt_id(receipt_id) {
                    return Err("Saved pending Megolm receipt ID is invalid");
                }
                let owner_user_id = value.get("ownerUserId").and_then(Value::as_str)
                    .filter(|uid| valid_user_id(uid))
                    .ok_or("Saved pending Megolm owner account is invalid")?;
                let group_id = value.get("groupId").and_then(Value::as_str)
                    .filter(|id| valid_group_id(id))
                    .ok_or("Saved pending Megolm group ID is invalid")?;
                let membership_epoch = value.get("membershipEpoch").and_then(Value::as_u64)
                    .filter(|epoch| *epoch > 0)
                    .ok_or("Saved pending Megolm epoch is invalid")?;
                let message_id = value.get("messageId").and_then(Value::as_str)
                    .filter(|id| valid_user_id(id))
                    .ok_or("Saved pending Megolm message ID is invalid")?;
                let sender_user_id = value.get("senderUserId").and_then(Value::as_str)
                    .filter(|uid| valid_user_id(uid))
                    .ok_or("Saved pending Megolm sender account is invalid")?;
                let sender_device_id = value.get("senderDeviceId").and_then(Value::as_str)
                    .filter(|id| valid_device_id(id))
                    .ok_or("Saved pending Megolm sender device is invalid")?;
                let session_id = value.get("sessionId").and_then(Value::as_str)
                    .filter(|id| id.len() >= 16 && id.len() <= 128 && id.bytes().all(|b| {
                        b.is_ascii_alphanumeric() || b == b'_' || b == b'-' || b == b'+' || b == b'/' || b == b'='
                    }))
                    .ok_or("Saved pending Megolm session ID is invalid")?;
                let message_index = value.get("messageIndex").and_then(Value::as_u64)
                    .and_then(|index| u32::try_from(index).ok())
                    .ok_or("Saved pending Megolm message index is invalid")?;
                let sent_at_millis = value.get("sentAtMillis").and_then(Value::as_u64)
                    .filter(|timestamp| *timestamp <= i64::MAX as u64)
                    .ok_or("Saved pending Megolm sent timestamp is invalid")?;
                let received_at_millis = value.get("receivedAtMillis").and_then(Value::as_u64)
                    .filter(|timestamp| *timestamp <= i64::MAX as u64)
                    .ok_or("Saved pending Megolm received timestamp is invalid")?;
                let parse_bytes = |name: &str, minimum: usize, maximum: usize| {
                    let bytes = value.get(name).and_then(Value::as_array)
                        .ok_or("Saved pending Megolm byte field is missing")?
                        .iter()
                        .map(|byte| byte.as_u64().and_then(|number| u8::try_from(number).ok())
                            .ok_or("Saved pending Megolm byte field is invalid"))
                        .collect::<Result<Vec<u8>, _>>()?;
                    if bytes.len() < minimum || bytes.len() > maximum {
                        return Err("Saved pending Megolm byte field has an invalid size");
                    }
                    Ok(bytes)
                };
                let ciphertext = parse_bytes("ciphertext", 1, crate::megolm::MAX_GROUP_CIPHERTEXT_BYTES)?;
                let plaintext = parse_bytes("plaintext", 1, crate::megolm::MAX_GROUP_PLAINTEXT_BYTES)?;
                if std::str::from_utf8(&plaintext).is_err() {
                    return Err("Saved pending Megolm plaintext is not valid UTF-8");
                }
                pending_group_decryptions.insert(
                    receipt_id.clone(),
                    PendingGroupDecryption {
                        owner_user_id: owner_user_id.to_owned(),
                        group_id: group_id.to_owned(),
                        membership_epoch,
                        message_id: message_id.to_owned(),
                        sender_user_id: sender_user_id.to_owned(),
                        sender_device_id: sender_device_id.to_owned(),
                        session_id: session_id.to_owned(),
                        message_index,
                        sent_at_millis,
                        received_at_millis,
                        ciphertext,
                        plaintext,
                    },
                );
            }
        } else if envelope.get("pendingGroupDecryptions").is_some() {
            return Err("Saved pending Megolm decryptions have an invalid format");
        }

        let mut pending_outbound_group_messages = std::collections::BTreeMap::new();
        if let Some(values) = envelope
            .get("pendingOutboundGroupMessages")
            .and_then(Value::as_object)
        {
            if values.len() > 128 {
                return Err("Saved Olm state contains too many pending outbound Megolm messages");
            }
            for (message_id, value) in values {
                if !valid_user_id(message_id) {
                    return Err("Saved pending outbound Megolm message ID is invalid");
                }
                let owner_user_id = value.get("ownerUserId").and_then(Value::as_str)
                    .filter(|uid| valid_user_id(uid))
                    .ok_or("Saved pending outbound Megolm owner account is invalid")?;
                let group_id = value.get("groupId").and_then(Value::as_str)
                    .filter(|id| valid_group_id(id))
                    .ok_or("Saved pending outbound Megolm group ID is invalid")?;
                let membership_epoch = value.get("membershipEpoch").and_then(Value::as_u64)
                    .filter(|epoch| *epoch > 0)
                    .ok_or("Saved pending outbound Megolm epoch is invalid")?;
                let stored_message_id = value.get("messageId").and_then(Value::as_str)
                    .filter(|id| valid_user_id(id))
                    .ok_or("Saved pending outbound Megolm message ID is invalid")?;
                if stored_message_id != message_id {
                    return Err("Saved pending outbound Megolm message key does not match metadata");
                }
                let sender_user_id = value.get("senderUserId").and_then(Value::as_str)
                    .filter(|uid| valid_user_id(uid))
                    .ok_or("Saved pending outbound Megolm sender account is invalid")?;
                let sender_device_id = value.get("senderDeviceId").and_then(Value::as_str)
                    .filter(|id| valid_device_id(id))
                    .ok_or("Saved pending outbound Megolm sender device is invalid")?;
                let session_id = value.get("sessionId").and_then(Value::as_str)
                    .filter(|id| id.len() >= 16 && id.len() <= 128 && id.bytes().all(|b| {
                        b.is_ascii_alphanumeric() || b == b'_' || b == b'-' || b == b'+' || b == b'/' || b == b'='
                    }))
                    .ok_or("Saved pending outbound Megolm session ID is invalid")?;
                let message_index = value.get("messageIndex").and_then(Value::as_u64)
                    .and_then(|index| u32::try_from(index).ok())
                    .filter(|index| *index < u32::MAX)
                    .ok_or("Saved pending outbound Megolm message index is invalid")?;
                let sent_at_millis = value.get("sentAtMillis").and_then(Value::as_u64)
                    .filter(|timestamp| *timestamp <= i64::MAX as u64)
                    .ok_or("Saved pending outbound Megolm timestamp is invalid")?;
                let parse_bytes = |name: &str, minimum: usize, maximum: usize| {
                    let bytes = value.get(name).and_then(Value::as_array)
                        .ok_or("Saved pending outbound Megolm byte field is missing")?
                        .iter()
                        .map(|byte| byte.as_u64().and_then(|number| u8::try_from(number).ok())
                            .ok_or("Saved pending outbound Megolm byte field is invalid"))
                        .collect::<Result<Vec<u8>, _>>()?;
                    if bytes.len() < minimum || bytes.len() > maximum {
                        return Err("Saved pending outbound Megolm byte field has an invalid size");
                    }
                    Ok(bytes)
                };
                let plaintext_sha256 = parse_bytes("plaintextSha256", 32, 32)?;
                let ciphertext = parse_bytes(
                    "ciphertext",
                    1,
                    crate::megolm::MAX_GROUP_CIPHERTEXT_BYTES,
                )?;
                pending_outbound_group_messages.insert(
                    message_id.clone(),
                    PendingOutboundMegolmMessage {
                        owner_user_id: owner_user_id.to_owned(),
                        group_id: group_id.to_owned(),
                        membership_epoch,
                        message_id: stored_message_id.to_owned(),
                        sender_user_id: sender_user_id.to_owned(),
                        sender_device_id: sender_device_id.to_owned(),
                        session_id: session_id.to_owned(),
                        message_index,
                        sent_at_millis,
                        plaintext_sha256,
                        ciphertext,
                    },
                );
            }
        } else if envelope.get("pendingOutboundGroupMessages").is_some() {
            return Err("Saved pending outbound Megolm messages have an invalid format");
        }

        let mut outbound_group_sessions = std::collections::BTreeMap::new();
        if let Some(values) = envelope
            .get("outboundGroupSessions")
            .and_then(Value::as_object)
        {
            if values.len() > 1_000 {
                return Err("Saved Olm state contains too many outbound Megolm sessions");
            }
            for (group_id, value) in values {
                if !valid_group_id(group_id) {
                    return Err("Saved outbound Megolm group ID has an invalid format");
                }
                let membership_epoch = value
                    .get("membershipEpoch")
                    .and_then(Value::as_u64)
                    .filter(|epoch| *epoch > 0)
                    .ok_or("Saved outbound Megolm epoch is invalid")?;
                let sender_user_id = value
                    .get("senderUserId")
                    .and_then(Value::as_str)
                    .filter(|uid| valid_user_id(uid))
                    .ok_or("Saved outbound Megolm sender account is invalid")?;
                let sender_device_id = value
                    .get("senderDeviceId")
                    .and_then(Value::as_str)
                    .ok_or("Saved outbound Megolm session has no sender device")?;
                if sender_device_id != expected_device_id {
                    return Err("Saved outbound Megolm session belongs to another device");
                }
                let target_roster_fingerprint = value
                    .get("targetRosterFingerprint")
                    .and_then(Value::as_str)
                    .unwrap_or("");
                if !target_roster_fingerprint.is_empty() &&
                    !valid_roster_fingerprint(target_roster_fingerprint) {
                    return Err("Saved outbound Megolm target roster fingerprint is invalid");
                }
                let session_id = value
                    .get("sessionId")
                    .and_then(Value::as_str)
                    .filter(|id| !id.is_empty() && id.len() <= 128)
                    .ok_or("Saved outbound Megolm session ID is invalid")?;
                let pickle_value = value
                    .get("pickle")
                    .ok_or("Saved outbound Megolm session has no pickle")?;
                let mut pickle_bytes = serde_json::to_vec(pickle_value)
                    .map_err(|_| "Saved outbound Megolm pickle could not be decoded")?;
                if pickle_bytes.len() > crate::megolm::MAX_GROUP_SESSION_STATE_BYTES {
                    pickle_bytes.zeroize();
                    return Err("Saved outbound Megolm pickle exceeds the size limit");
                }
                let session = OutboundGroupSession::restore_from_encrypted_storage(&pickle_bytes)?;
                pickle_bytes.zeroize();
                if session.session_id() != session_id {
                    return Err("Saved outbound Megolm session ID does not match its pickle");
                }
                outbound_group_sessions.insert(
                    group_id.clone(),
                    StoredOutboundGroupSession {
                        membership_epoch,
                        sender_user_id: sender_user_id.to_owned(),
                        sender_device_id: sender_device_id.to_owned(),
                        target_roster_fingerprint: target_roster_fingerprint.to_ascii_lowercase(),
                        session,
                    },
                );
            }
        } else if envelope.get("outboundGroupSessions").is_some() {
            return Err("Saved outbound Megolm sessions have an invalid format");
        }

        let mut retired_outbound_group_sessions = std::collections::BTreeMap::new();
        if let Some(values) = envelope
            .get("retiredOutboundGroupSessions")
            .and_then(Value::as_object)
        {
            if values.len() + outbound_group_sessions.len() > 1_000 {
                return Err("Saved Olm state contains too many retained outbound Megolm sessions");
            }
            for (archive_key, value) in values {
                let group_id = value.get("groupId").and_then(Value::as_str)
                    .filter(|id| valid_group_id(id))
                    .ok_or("Saved retired outbound Megolm group ID is invalid")?;
                let membership_epoch = value.get("membershipEpoch").and_then(Value::as_u64)
                    .filter(|epoch| *epoch > 0)
                    .ok_or("Saved retired outbound Megolm epoch is invalid")?;
                let sender_user_id = value.get("senderUserId").and_then(Value::as_str)
                    .filter(|uid| valid_user_id(uid))
                    .ok_or("Saved retired outbound Megolm sender account is invalid")?;
                let sender_device_id = value.get("senderDeviceId").and_then(Value::as_str)
                    .filter(|id| valid_device_id(id) && *id == expected_device_id)
                    .ok_or("Saved retired outbound Megolm sender device is invalid")?;
                let target_roster_fingerprint = value.get("targetRosterFingerprint")
                    .and_then(Value::as_str)
                    .filter(|fingerprint| fingerprint.is_empty() || valid_roster_fingerprint(fingerprint))
                    .ok_or("Saved retired outbound Megolm roster fingerprint is invalid")?;
                let session_id = value.get("sessionId").and_then(Value::as_str)
                    .filter(|id| id.len() >= 16 && id.len() <= 128)
                    .ok_or("Saved retired outbound Megolm session ID is invalid")?;
                if archive_key != &outbound_group_session_archive_key(
                    group_id, membership_epoch, sender_user_id, sender_device_id, session_id,
                ) {
                    return Err("Saved retired outbound Megolm archive key does not match its metadata");
                }
                let pickle_value = value.get("pickle")
                    .ok_or("Saved retired outbound Megolm session has no pickle")?;
                let mut pickle_bytes = serde_json::to_vec(pickle_value)
                    .map_err(|_| "Saved retired outbound Megolm pickle could not be decoded")?;
                if pickle_bytes.len() > crate::megolm::MAX_GROUP_SESSION_STATE_BYTES {
                    pickle_bytes.zeroize();
                    return Err("Saved retired outbound Megolm pickle exceeds the size limit");
                }
                let session = OutboundGroupSession::restore_from_encrypted_storage(&pickle_bytes)?;
                pickle_bytes.zeroize();
                if session.session_id() != session_id {
                    return Err("Saved retired outbound Megolm session ID does not match its pickle");
                }
                retired_outbound_group_sessions.insert(
                    archive_key.clone(),
                    StoredOutboundGroupSession {
                        membership_epoch,
                        sender_user_id: sender_user_id.to_owned(),
                        sender_device_id: sender_device_id.to_owned(),
                        target_roster_fingerprint: target_roster_fingerprint.to_ascii_lowercase(),
                        session,
                    },
                );
            }
        } else if envelope.get("retiredOutboundGroupSessions").is_some() {
            return Err("Saved retired outbound Megolm sessions have an invalid format");
        }

        let mut inbound_group_sessions = std::collections::BTreeMap::new();
        if let Some(values) = envelope
            .get("inboundGroupSessions")
            .and_then(Value::as_object)
        {
            if values.len() > 10_000 {
                return Err("Saved Olm state contains too many inbound Megolm sessions");
            }
            for (key, value) in values {
                let group_id = value
                    .get("groupId")
                    .and_then(Value::as_str)
                    .ok_or("Saved inbound Megolm session has no group ID")?;
                let membership_epoch = value
                    .get("membershipEpoch")
                    .and_then(Value::as_u64)
                    .filter(|epoch| *epoch > 0)
                    .ok_or("Saved inbound Megolm epoch is invalid")?;
                let sender_user_id = value
                    .get("senderUserId")
                    .and_then(Value::as_str)
                    .filter(|uid| valid_user_id(uid))
                    .ok_or("Saved inbound Megolm sender account is invalid")?;
                let sender_device_id = value
                    .get("senderDeviceId")
                    .and_then(Value::as_str)
                    .filter(|id| valid_device_id(id))
                    .ok_or("Saved inbound Megolm sender device is invalid")?;
                let session_id = value
                    .get("sessionId")
                    .and_then(Value::as_str)
                    .filter(|id| !id.is_empty() && id.len() <= 128)
                    .ok_or("Saved inbound Megolm session ID is invalid")?;
                if !valid_group_id(group_id) ||
                    key != &inbound_group_session_key(
                        group_id,
                        membership_epoch,
                        sender_user_id,
                        sender_device_id,
                        session_id,
                    ) {
                    return Err("Saved inbound Megolm session key does not match its metadata");
                }
                let pickle_value = value
                    .get("pickle")
                    .ok_or("Saved inbound Megolm session has no pickle")?;
                let mut pickle_bytes = serde_json::to_vec(pickle_value)
                    .map_err(|_| "Saved inbound Megolm pickle could not be decoded")?;
                if pickle_bytes.len() > crate::megolm::MAX_GROUP_SESSION_STATE_BYTES {
                    pickle_bytes.zeroize();
                    return Err("Saved inbound Megolm pickle exceeds the size limit");
                }
                let session = InboundGroupSession::restore_from_encrypted_storage(&pickle_bytes)?;
                pickle_bytes.zeroize();
                if session.session_id() != session_id {
                    return Err("Saved inbound Megolm session ID does not match its pickle");
                }
                inbound_group_sessions.insert(
                    key.clone(),
                    StoredInboundGroupSession {
                        group_id: group_id.to_owned(),
                        membership_epoch,
                        sender_user_id: sender_user_id.to_owned(),
                        sender_device_id: sender_device_id.to_owned(),
                        session,
                    },
                );
            }
        } else if envelope.get("inboundGroupSessions").is_some() {
            return Err("Saved inbound Megolm sessions have an invalid format");
        }

        Ok(DeviceCryptoState {
            account: Account::from(account_pickle),
            sessions,
            session_remote_identity_keys,
            session_relay_routes,
            pending_decryptions,
            pending_group_decryptions,
            pending_outbound_group_messages,
            outbound_group_sessions,
            retired_outbound_group_sessions,
            inbound_group_sessions,
        })
    })();
    blob.zeroize();
    result
}

#[allow(dead_code)]
fn decode_device_account_state(blob: Vec<u8>, device_id: &str) -> Result<Account, &'static str> {
    Ok(decode_device_crypto_state(blob, device_id)?.account)
}

#[cfg(test)]
fn encode_device_account_state(
    device_id: &str,
    account: &Account,
) -> Result<Vec<u8>, &'static str> {
    let pickle = serde_json::to_value(account.pickle())
        .map_err(|_| "Olm device account serialization failed")?;
    let restored = Account::from(
        serde_json::from_value::<AccountPickle>(pickle)
            .map_err(|_| "Olm device account serialization failed")?,
    );
    encode_device_crypto_state(
        device_id,
        &DeviceCryptoState {
            account: restored,
            sessions: std::collections::BTreeMap::new(),
                session_remote_identity_keys: std::collections::BTreeMap::new(),
                session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
                pending_group_decryptions: std::collections::BTreeMap::new(),
                pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
                retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        },
    )
}

fn signed_key_payload(device_id: &str, key_kind: &str, key_id: &str, public_key: &str) -> String {
    format!("{SIGNATURE_CONTEXT}\n{device_id}\n{key_kind}\n{key_id}\n{public_key}")
}

fn signed_public_key(
    account: &Account,
    device_id: &str,
    key_kind: &str,
    key_id: KeyId,
    public_key: Curve25519PublicKey,
) -> Value {
    let key_id = key_id.to_base64();
    let public_key = public_key.to_base64();
    let payload = signed_key_payload(device_id, key_kind, &key_id, &public_key);
    let signature = account.sign(payload.as_bytes()).to_base64();

    json!({
        "keyKind": key_kind,
        "keyId": key_id,
        "key": public_key,
        "signature": signature
    })
}

fn public_device_key_bundle(account: &Account, device_id: &str) -> Value {
    let identity_keys = account.identity_keys();
    let curve25519_identity_key = identity_keys.curve25519.to_base64();
    let identity_payload =
        format!("{SIGNATURE_CONTEXT}\n{device_id}\nidentity_curve25519\n{curve25519_identity_key}");
    let curve25519_identity_signature = account.sign(identity_payload.as_bytes()).to_base64();

    let mut one_time_keys: Vec<_> = account.one_time_keys().into_iter().collect();
    one_time_keys.sort_by_key(|(key_id, _)| key_id.to_base64());
    let one_time_keys: Vec<Value> = one_time_keys
        .into_iter()
        .map(|(key_id, key)| signed_public_key(account, device_id, "one_time", key_id, key))
        .collect();

    let mut fallback_keys: Vec<_> = account.fallback_key().into_iter().collect();
    fallback_keys.sort_by_key(|(key_id, _)| key_id.to_base64());
    let fallback_key = fallback_keys
        .into_iter()
        .next()
        .map(|(key_id, key)| signed_public_key(account, device_id, "fallback", key_id, key));

    json!({
        "schemaVersion": 1,
        "deviceId": device_id,
        "identityKeys": {
            "ed25519": identity_keys.ed25519.to_base64(),
            "curve25519": curve25519_identity_key,
            "curve25519Signature": curve25519_identity_signature
        },
        "fallbackKey": fallback_key,
        "oneTimeKeys": one_time_keys
    })
}

/// Verify the identity binding and every signed prekey in an untrusted public bundle.
fn verify_public_device_key_bundle(encoded: &str) -> bool {
    let Ok(bundle) = serde_json::from_str::<Value>(encoded) else {
        return false;
    };
    let Some(device_id) = bundle.get("deviceId").and_then(Value::as_str) else {
        return false;
    };
    if !valid_device_id(device_id) || bundle.get("schemaVersion").and_then(Value::as_u64) != Some(1)
    {
        return false;
    }

    let Some(identity) = bundle.get("identityKeys") else {
        return false;
    };
    let Some(ed25519) = identity.get("ed25519").and_then(Value::as_str) else {
        return false;
    };
    let Some(curve25519) = identity.get("curve25519").and_then(Value::as_str) else {
        return false;
    };
    let Some(identity_signature) = identity.get("curve25519Signature").and_then(Value::as_str)
    else {
        return false;
    };
    let Ok(identity_key) = Ed25519PublicKey::from_base64(ed25519) else {
        return false;
    };
    let Ok(identity_signature) = Ed25519Signature::from_base64(identity_signature) else {
        return false;
    };
    let identity_payload =
        format!("{SIGNATURE_CONTEXT}\n{device_id}\nidentity_curve25519\n{curve25519}");
    if identity_key
        .verify(identity_payload.as_bytes(), &identity_signature)
        .is_err()
    {
        return false;
    }

    let Some(fallback) = bundle.get("fallbackKey").filter(|value| !value.is_null()) else {
        return false;
    };
    let Some(one_time_keys) = bundle.get("oneTimeKeys").and_then(Value::as_array) else {
        return false;
    };
    if one_time_keys.len() > INITIAL_ONE_TIME_KEY_COUNT {
        return false;
    }

    let verify_prekey = |entry: &Value, expected_kind: &str| -> bool {
        let Some(kind) = entry.get("keyKind").and_then(Value::as_str) else {
            return false;
        };
        let Some(key_id) = entry.get("keyId").and_then(Value::as_str) else {
            return false;
        };
        let Some(public_key) = entry.get("key").and_then(Value::as_str) else {
            return false;
        };
        let Some(signature) = entry.get("signature").and_then(Value::as_str) else {
            return false;
        };
        if kind != expected_kind || key_id.is_empty() || public_key.is_empty() {
            return false;
        }
        let Ok(_) = Curve25519PublicKey::from_base64(public_key) else {
            return false;
        };
        let Ok(signature) = Ed25519Signature::from_base64(signature) else {
            return false;
        };
        let payload = signed_key_payload(device_id, kind, key_id, public_key);
        identity_key.verify(payload.as_bytes(), &signature).is_ok()
    };

    verify_prekey(fallback, "fallback")
        && one_time_keys
            .iter()
            .all(|entry| verify_prekey(entry, "one_time"))
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeVerifyDeviceKeyBundle<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    encoded_bundle: JString<'local>,
) -> jboolean {
    let encoded: String = match env.get_string(&encoded_bundle) {
        Ok(value) => value.into(),
        Err(_) => return JNI_FALSE,
    };
    match catch_unwind(AssertUnwindSafe(|| {
        verify_public_device_key_bundle(&encoded)
    })) {
        Ok(true) => JNI_TRUE,
        Ok(false) | Err(_) => JNI_FALSE,
    }
}

fn read_optional_device_state<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
) -> Result<Option<Vec<u8>>, &'static str> {
    let stored_value = env
        .call_method(store, "readForNative", "()[B", &[])
        .map_err(|_| "Android Keystore could not read device identity state")?;
    let stored_object = stored_value
        .l()
        .map_err(|_| "Crypto state store returned an invalid value")?;
    if stored_object.is_null() {
        return Ok(None);
    }

    let stored_array = JByteArray::from(stored_object);
    let length = env
        .get_array_length(&stored_array)
        .map_err(|_| "Could not inspect saved device identity state")? as usize;
    if length > MAX_DEVICE_STATE_BYTES {
        let java_zeros = vec![0_i8; length];
        env.set_byte_array_region(&stored_array, 0, &java_zeros)
            .map_err(|_| "Could not clear oversized device identity state buffer")?;
        return Err("Saved device identity state exceeds the storage limit");
    }

    let mut java_copy = vec![0_i8; length];
    let copy_result = env.get_byte_array_region(&stored_array, 0, &mut java_copy);

    // Wipe the Java-side decrypted buffer immediately after the copy attempt.
    let java_zeros = vec![0_i8; length];
    let clear_result = env.set_byte_array_region(&stored_array, 0, &java_zeros);
    copy_result.map_err(|_| "Could not copy saved device identity state")?;
    clear_result.map_err(|_| "Could not clear temporary Java device state buffer")?;

    let mut state_blob: Vec<u8> = java_copy.iter().map(|value| *value as u8).collect();
    java_copy.zeroize();

    if state_blob.len() < DEVICE_STATE_HEADER_V1.len()
        || !(state_blob.starts_with(DEVICE_STATE_HEADER_V1)
            || state_blob.starts_with(DEVICE_STATE_HEADER_V2))
    {
        state_blob.zeroize();
        return Err("Saved device identity state uses an unsupported format");
    }

    Ok(Some(state_blob))
}

fn write_device_state<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    mut state_blob: Vec<u8>,
) -> Result<(), &'static str> {
    if state_blob.is_empty() || state_blob.len() > MAX_DEVICE_STATE_BYTES {
        state_blob.zeroize();
        return Err("Olm device identity state has an invalid size");
    }

    let java_state_result = env.byte_array_from_slice(&state_blob);
    state_blob.zeroize();
    let java_state =
        java_state_result.map_err(|_| "Could not create temporary device identity buffer")?;

    env.call_method(
        store,
        "writeForNative",
        "([B)V",
        &[JValue::Object(java_state.as_ref())],
    )
    .map_err(|_| "Android Keystore could not persist the Olm device identity")?;

    Ok(())
}

fn ensure_unpublished_prekeys(account: &mut Account) -> bool {
    let mut changed = false;
    let unpublished_count = account.one_time_keys().len();
    if unpublished_count < INITIAL_ONE_TIME_KEY_COUNT {
        account.generate_one_time_keys(INITIAL_ONE_TIME_KEY_COUNT - unpublished_count);
        changed = true;
    }
    if account.fallback_key().is_empty() {
        account.generate_fallback_key();
        changed = true;
    }
    changed
}

fn ensure_device_identity<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
) -> Result<String, &'static str> {
    if !valid_device_id(device_id) {
        return Err("Device ID has an invalid format");
    }

    let existing_state = read_optional_device_state(env, store)?;
    let (mut state, is_new) = match existing_state {
        Some(state_blob) => (decode_device_crypto_state(state_blob, device_id)?, false),
        None => (
            DeviceCryptoState {
                account: Account::new(),
                sessions: std::collections::BTreeMap::new(),
                session_remote_identity_keys: std::collections::BTreeMap::new(),
                session_relay_routes: std::collections::BTreeMap::new(),
                pending_decryptions: std::collections::BTreeMap::new(),
                pending_group_decryptions: std::collections::BTreeMap::new(),
                pending_outbound_group_messages: std::collections::BTreeMap::new(),
                outbound_group_sessions: std::collections::BTreeMap::new(),
                retired_outbound_group_sessions: std::collections::BTreeMap::new(),
                inbound_group_sessions: std::collections::BTreeMap::new(),
            },
            true,
        ),
    };

    // Replenish only unpublished keys. Published private keys remain in the
    // account until vodozemac consumes them while creating an inbound session.
    // A fresh batch is persisted before its public parts can be uploaded.
    let replenished = ensure_unpublished_prekeys(&mut state.account);
    if is_new || replenished {
        let state_blob = encode_device_crypto_state(device_id, &state)?;
        write_device_state(env, store, state_blob)?;
    }

    serde_json::to_string(&public_device_key_bundle(&state.account, device_id))
        .map_err(|_| "Could not encode the public Olm device key bundle")
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeEnsureDeviceIdentity<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };

    let result = catch_unwind(AssertUnwindSafe(|| {
        ensure_device_identity(&mut env, &store, &device_id)
    }));

    match result {
        Ok(Ok(public_bundle)) => env
            .new_string(public_bundle)
            .map(|value| value.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Ok(Err(_)) | Err(_) => std::ptr::null_mut(),
    }
}

fn mark_device_identity_published<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
) -> Result<(), &'static str> {
    let state_blob =
        read_optional_device_state(env, store)?.ok_or("No saved Olm device identity exists")?;
    let mut state = decode_device_crypto_state(state_blob, device_id)?;
    state.account.mark_keys_as_published();
    let updated_state = encode_device_crypto_state(device_id, &state)?;
    write_device_state(env, store, updated_state)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeMarkDeviceKeysPublished<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
) -> jboolean {
    let device_id: String = match env.get_string(&device_id) {
        Ok(value) => value.into(),
        Err(_) => return JNI_FALSE,
    };

    match catch_unwind(AssertUnwindSafe(|| {
        mark_device_identity_published(&mut env, &store, &device_id)
    })) {
        Ok(Ok(())) => JNI_TRUE,
        Ok(Err(_)) | Err(_) => JNI_FALSE,
    }
}

const MAX_OLM_PLAINTEXT_BYTES: usize = 64 * 1024;
const MAX_OLM_WIRE_BYTES: usize = 1024 * 1024;

fn read_olm_wire_message<'local>(
    env: &mut JNIEnv<'local>,
    bytes: &JByteArray<'local>,
) -> Result<Vec<u8>, &'static str> {
    let length = env
        .get_array_length(bytes)
        .map_err(|_| "Could not inspect encrypted Olm message")? as usize;
    if length < 2 || length > MAX_OLM_WIRE_BYTES {
        return Err("Encrypted Olm message has an invalid size");
    }
    let mut java_copy = vec![0_i8; length];
    let copy_result = env.get_byte_array_region(bytes, 0, &mut java_copy);
    let zeros = vec![0_i8; length];
    let clear_result = env.set_byte_array_region(bytes, 0, &zeros);
    copy_result.map_err(|_| "Could not copy encrypted Olm message")?;
    clear_result.map_err(|_| "Could not clear temporary encrypted message buffer")?;
    let result = java_copy.iter().map(|byte| *byte as u8).collect();
    java_copy.zeroize();
    Ok(result)
}

fn load_device_crypto_state<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
) -> Result<DeviceCryptoState, &'static str> {
    let blob =
        read_optional_device_state(env, store)?.ok_or("No saved Olm device identity exists")?;
    decode_device_crypto_state(blob, device_id)
}

fn create_outbound_olm_session<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
    remote_identity_key: &str,
    remote_one_time_key: &str,
) -> Result<String, &'static str> {
    let remote_identity = Curve25519PublicKey::from_base64(remote_identity_key)
        .map_err(|_| "Remote Olm identity key is invalid")?;
    let remote_one_time = Curve25519PublicKey::from_base64(remote_one_time_key)
        .map_err(|_| "Remote Olm one-time key is invalid")?;
    let mut state = load_device_crypto_state(env, store, device_id)?;
    let session = state
        .account
        .create_outbound_session(
            vodozemac::olm::SessionConfig::version_1(),
            remote_identity,
            remote_one_time,
        )
        .map_err(|_| "Could not create outbound Olm session")?;
    let session_id = session.session_id();
    if state.sessions.contains_key(&session_id) {
        return Err("An Olm session with this ID already exists");
    }
    state.sessions.insert(session_id.clone(), session);
    state.session_remote_identity_keys.insert(session_id.clone(), remote_identity.to_base64());
    let blob = encode_device_crypto_state(device_id, &state)?;
    write_device_state(env, store, blob)?;
    Ok(session_id)
}

/// Find an Olm channel that the peer has demonstrably established by replying.
/// The peer identity binding is stored alongside this native ratchet in the encrypted device state.
/// Never return an outbound session that has not received a peer message: a recipient
/// that has not processed the initial pre-key envelope may not have this session yet.
fn find_established_outbound_olm_session(
    state: &DeviceCryptoState,
    remote_identity_key: &str,
) -> Option<String> {
    state.session_remote_identity_keys.iter()
        .filter(|(session_id, identity_key)| {
            identity_key.as_str() == remote_identity_key &&
                state.sessions.get(*session_id)
                    .is_some_and(|session| session.has_received_message())
        })
        .map(|(session_id, _)| session_id.clone())
        .max()
}

/// Mark the exact outbound Olm session reusable after the recipient's durable
/// inbox acknowledgement. The session is bound to both the signed peer identity
/// and the relay whose FIFO mailbox accepted the initial prekey envelope.
fn confirm_outbound_olm_session_relay(
    state: &mut DeviceCryptoState,
    session_id: &str,
    remote_identity_key: &str,
    relay_route: &str,
) -> Result<(), &'static str> {
    if session_id.is_empty() || session_id.len() > 128 {
        return Err("Outbound Olm session ID has an invalid format");
    }
    if !valid_olm_relay_route(relay_route) {
        return Err("Outbound Olm relay route is invalid");
    }
    let parsed_identity = Curve25519PublicKey::from_base64(remote_identity_key)
        .map_err(|_| "Remote Olm identity key is invalid")?;
    let canonical_identity = parsed_identity.to_base64();
    if !state.sessions.contains_key(session_id) {
        return Err("Outbound Olm session was not found");
    }
    if state.session_remote_identity_keys.get(session_id) != Some(&canonical_identity) {
        return Err("Outbound Olm session does not match the acknowledged peer identity");
    }
    state.session_relay_routes.insert(session_id.to_owned(), relay_route.to_owned());
    Ok(())
}

/// Find a session whose initial prekey delivery was durably acknowledged
/// through this same relay. The peer may not have replied yet; Vodozemac
/// continues wrapping outgoing ratchet messages as pre-key messages until then.
fn find_relay_confirmed_outbound_olm_session(
    state: &DeviceCryptoState,
    remote_identity_key: &str,
    relay_route: &str,
) -> Option<String> {
    if !valid_olm_relay_route(relay_route) {
        return None;
    }
    state.session_relay_routes.iter()
        .filter(|(session_id, route)| {
            route.as_str() == relay_route
                && state.session_remote_identity_keys
                    .get(*session_id)
                    .is_some_and(|identity| identity == remote_identity_key)
                && state.sessions.contains_key(*session_id)
        })
        .map(|(session_id, _)| session_id.clone())
        .max()
}

fn read_established_outbound_olm_session<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
    remote_identity_key: &str,
) -> Result<Option<String>, &'static str> {
    let remote_identity = Curve25519PublicKey::from_base64(remote_identity_key)
        .map_err(|_| "Remote Olm identity key is invalid")?;
    let canonical_identity_key = remote_identity.to_base64();
    let state = load_device_crypto_state(env, store, device_id)?;
    Ok(find_established_outbound_olm_session(&state, &canonical_identity_key))
}

fn read_relay_confirmed_outbound_olm_session<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
    remote_identity_key: &str,
    relay_route: &str,
) -> Result<Option<String>, &'static str> {
    let remote_identity = Curve25519PublicKey::from_base64(remote_identity_key)
        .map_err(|_| "Remote Olm identity key is invalid")?;
    let canonical_identity_key = remote_identity.to_base64();
    if !valid_olm_relay_route(relay_route) {
        return Err("Outbound Olm relay route is invalid");
    }
    let state = load_device_crypto_state(env, store, device_id)?;
    Ok(find_relay_confirmed_outbound_olm_session(
        &state,
        &canonical_identity_key,
        relay_route,
    ))
}

fn confirm_outbound_olm_session_relay_in_store<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
    session_id: &str,
    remote_identity_key: &str,
    relay_route: &str,
) -> Result<(), &'static str> {
    let mut state = load_device_crypto_state(env, store, device_id)?;
    confirm_outbound_olm_session_relay(
        &mut state,
        session_id,
        remote_identity_key,
        relay_route,
    )?;
    let blob = encode_device_crypto_state(device_id, &state)?;
    write_device_state(env, store, blob)?;
    Ok(())
}

fn encrypt_olm_message<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
    session_id: &str,
    plaintext: &str,
) -> Result<Vec<u8>, &'static str> {
    if plaintext.len() > MAX_OLM_PLAINTEXT_BYTES {
        return Err("Olm plaintext exceeds the message size limit");
    }
    let mut state = load_device_crypto_state(env, store, device_id)?;
    let session = state
        .sessions
        .get_mut(session_id)
        .ok_or("Olm session was not found")?;
    let message = session
        .encrypt(plaintext)
        .map_err(|_| "Could not encrypt Olm message")?;
    let (message_type, ciphertext) = message.to_parts();
    let message_type =
        u8::try_from(message_type).map_err(|_| "Olm message type is out of range")?;
    if ciphertext.len() + 1 > MAX_OLM_WIRE_BYTES {
        return Err("Encrypted Olm message exceeds the size limit");
    }
    let mut wire = Vec::with_capacity(ciphertext.len() + 1);
    wire.push(message_type);
    wire.extend_from_slice(&ciphertext);
    let blob = encode_device_crypto_state(device_id, &state)?;
    write_device_state(env, store, blob)?;
    Ok(wire)
}

fn create_inbound_olm_session<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
    remote_identity_key: &str,
    wire: &[u8],
) -> Result<String, &'static str> {
    if wire.len() < 2 || wire.len() > MAX_OLM_WIRE_BYTES {
        return Err("Encrypted Olm pre-key message has an invalid size");
    }
    let remote_identity = Curve25519PublicKey::from_base64(remote_identity_key)
        .map_err(|_| "Remote Olm identity key is invalid")?;
    let message = OlmMessage::from_parts(wire[0] as usize, &wire[1..])
        .map_err(|_| "Encrypted Olm message has an invalid type or encoding")?;
    let pre_key = match message {
        OlmMessage::PreKey(message) => message,
        OlmMessage::Normal(_) => return Err("Initial Olm message must be a pre-key message"),
    };

    let mut state = load_device_crypto_state(env, store, device_id)?;
    // Account one-time-prekey consumption and new-session persistence share this
    // single encrypted AtomicFile write. No intermediate account-only save occurs.
    let inbound = state
        .account
        .create_inbound_session(
            vodozemac::olm::SessionConfig::version_1(),
            remote_identity,
            &pre_key,
        )
        .map_err(|_| "Could not establish inbound Olm session")?;
    let plaintext = String::from_utf8(inbound.plaintext)
        .map_err(|_| "Decrypted Olm message is not valid UTF-8")?;
    if plaintext.len() > MAX_OLM_PLAINTEXT_BYTES {
        return Err("Decrypted Olm plaintext exceeds the message size limit");
    }
    let session_id = inbound.session.session_id();
    if state.sessions.contains_key(&session_id) {
        return Err("Inbound Olm session already exists");
    }
    state.sessions.insert(session_id.clone(), inbound.session);
    state.session_remote_identity_keys.insert(session_id.clone(), remote_identity.to_base64());
    let blob = encode_device_crypto_state(device_id, &state)?;
    write_device_state(env, store, blob)?;
    // Return only session ID and application plaintext; never private state.
    serde_json::to_string(&json!({"sessionId": session_id, "plaintext": plaintext}))
        .map_err(|_| "Could not encode decrypted Olm message")
}

fn pending_decryption_result(
    pending: &PendingDecryption,
    receipt_id: &str,
    wire: &[u8],
    expected_session_id: Option<&str>,
) -> Result<String, &'static str> {
    if pending.ciphertext != wire
        || expected_session_id.is_some_and(|expected| expected != pending.session_id)
    {
        return Err("Receipt ID is already bound to different ciphertext or session metadata");
    }
    serde_json::to_string(&json!({
        "receiptId": receipt_id,
        "sessionId": pending.session_id,
        "plaintext": pending.plaintext
    }))
    .map_err(|_| "Could not encode recovered Olm plaintext")
}

/// Decrypt a pre-key message either by creating the first inbound session or
/// by advancing the exact existing session from an earlier pre-key message.
/// Repeated pre-key messages must carry the same full session keys and pinned
/// sender identity; the one-time key is consumed only when the session is new.
fn decrypt_or_establish_inbound_prekey_message(
    state: &mut DeviceCryptoState,
    remote_identity_key: &str,
    message: &OlmMessage,
) -> Result<(String, String), &'static str> {
    let pre_key = match message {
        OlmMessage::PreKey(pre_key) => pre_key,
        OlmMessage::Normal(_) => return Err("Initial Olm message must be a pre-key message"),
    };
    let remote_identity = Curve25519PublicKey::from_base64(remote_identity_key)
        .map_err(|_| "Remote Olm identity key is invalid")?;
    let canonical_identity_key = remote_identity.to_base64();
    if pre_key.identity_key().to_base64() != canonical_identity_key {
        return Err("Pre-key message identity does not match the verified remote device");
    }

    let session_id = pre_key.session_id();
    let plaintext_bytes = if state.sessions.contains_key(&session_id) {
        if state.session_remote_identity_keys.get(&session_id) != Some(&canonical_identity_key) {
            return Err("Existing Olm session is not bound to the verified remote identity");
        }
        let existing_session = state.sessions.get(&session_id)
            .ok_or("Existing Olm session disappeared")?;
        if existing_session.session_keys() != pre_key.session_keys() {
            return Err("Repeated pre-key message does not match the existing Olm session keys");
        }
        state.sessions.get_mut(&session_id)
            .ok_or("Existing Olm session disappeared")?
            .decrypt(message)
            .map_err(|_| "Could not decrypt repeated Olm pre-key message")?
    } else {
        if state.session_remote_identity_keys.contains_key(&session_id) {
            return Err("Saved Olm session identity exists without its session");
        }
        let inbound = state.account
            .create_inbound_session(
                vodozemac::olm::SessionConfig::version_1(),
                remote_identity,
                pre_key,
            )
            .map_err(|_| "Could not establish inbound Olm session")?;
        if inbound.session.session_id() != session_id {
            return Err("Created inbound Olm session does not match its pre-key message");
        }
        state.sessions.insert(session_id.clone(), inbound.session);
        state.session_remote_identity_keys.insert(
            session_id.clone(),
            canonical_identity_key,
        );
        inbound.plaintext
    };

    let mut plaintext = match String::from_utf8(plaintext_bytes) {
        Ok(plaintext) => plaintext,
        Err(error) => {
            let mut invalid_bytes = error.into_bytes();
            invalid_bytes.zeroize();
            return Err("Decrypted Olm message is not valid UTF-8");
        }
    };
    if plaintext.len() > MAX_OLM_PLAINTEXT_BYTES {
        plaintext.zeroize();
        return Err("Decrypted Olm plaintext exceeds the message size limit");
    }
    Ok((session_id, plaintext))
}

fn prepare_inbound_prekey_decryption<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
    receipt_id: &str,
    remote_identity_key: &str,
    wire: &[u8],
) -> Result<String, &'static str> {
    if !valid_receipt_id(receipt_id) {
        return Err("Inbound receipt ID must be a SHA-256 hex digest");
    }
    if wire.len() < 2 || wire.len() > MAX_OLM_WIRE_BYTES {
        return Err("Encrypted Olm pre-key message has an invalid size");
    }
    let mut state = load_device_crypto_state(env, store, device_id)?;
    if let Some(pending) = state.pending_decryptions.get(receipt_id) {
        return pending_decryption_result(pending, receipt_id, wire, None);
    }
    if state.pending_decryptions.len() >= 256 {
        return Err("Too many pending Olm decryptions; finalize committed receipts first");
    }

    let message = OlmMessage::from_parts(wire[0] as usize, &wire[1..])
        .map_err(|_| "Encrypted Olm message has an invalid type or encoding")?;
    // The first pre-key consumes the OTK and creates the session. Later
    // pre-keys on that exact session advance its existing receive ratchet.
    let (session_id, mut plaintext) =
        decrypt_or_establish_inbound_prekey_message(&mut state, remote_identity_key, &message)?;
    state.pending_decryptions.insert(
        receipt_id.to_owned(),
        PendingDecryption {
            session_id: session_id.clone(),
            ciphertext: wire.to_vec(),
            plaintext: plaintext.clone(),
        },
    );
    let blob = encode_device_crypto_state(device_id, &state)?;
    write_device_state(env, store, blob)?;
    let result = serde_json::to_string(&json!({
        "receiptId": receipt_id,
        "sessionId": session_id,
        "plaintext": plaintext
    }))
    .map_err(|_| "Could not encode staged Olm plaintext");
    plaintext.zeroize();
    result
}

fn prepare_existing_session_decryption<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
    receipt_id: &str,
    session_id: &str,
    wire: &[u8],
) -> Result<String, &'static str> {
    if !valid_receipt_id(receipt_id) {
        return Err("Inbound receipt ID must be a SHA-256 hex digest");
    }
    if session_id.is_empty() || session_id.len() > 128 {
        return Err("Olm session ID has an invalid format");
    }
    if wire.len() < 2 || wire.len() > MAX_OLM_WIRE_BYTES {
        return Err("Encrypted Olm message has an invalid size");
    }
    let mut state = load_device_crypto_state(env, store, device_id)?;
    if let Some(pending) = state.pending_decryptions.get(receipt_id) {
        return pending_decryption_result(pending, receipt_id, wire, Some(session_id));
    }
    if state.pending_decryptions.len() >= 256 {
        return Err("Too many pending Olm decryptions; finalize committed receipts first");
    }
    let message = OlmMessage::from_parts(wire[0] as usize, &wire[1..])
        .map_err(|_| "Encrypted Olm message has an invalid type or encoding")?;
    if matches!(&message, OlmMessage::PreKey(_)) {
        return Err("A pre-key message requires inbound-session creation");
    }
    let session = state
        .sessions
        .get_mut(session_id)
        .ok_or("Olm session was not found")?;
    let mut plaintext_bytes = session
        .decrypt(&message)
        .map_err(|_| "Could not decrypt Olm message")?;
    let mut plaintext = match String::from_utf8(plaintext_bytes.clone()) {
        Ok(value) => value,
        Err(_) => {
            plaintext_bytes.zeroize();
            return Err("Decrypted Olm message is not valid UTF-8");
        }
    };
    plaintext_bytes.zeroize();
    if plaintext.len() > MAX_OLM_PLAINTEXT_BYTES {
        plaintext.zeroize();
        return Err("Decrypted Olm plaintext exceeds the message size limit");
    }
    state.pending_decryptions.insert(
        receipt_id.to_owned(),
        PendingDecryption {
            session_id: session_id.to_owned(),
            ciphertext: wire.to_vec(),
            plaintext: plaintext.clone(),
        },
    );
    // Ratchet advancement and pending plaintext are persisted atomically.
    let blob = encode_device_crypto_state(device_id, &state)?;
    write_device_state(env, store, blob)?;
    let result = serde_json::to_string(&json!({
        "receiptId": receipt_id,
        "sessionId": session_id,
        "plaintext": plaintext
    }))
    .map_err(|_| "Could not encode staged Olm plaintext");
    plaintext.zeroize();
    result
}

fn finalize_pending_decryption<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
    receipt_id: &str,
) -> Result<bool, &'static str> {
    if !valid_receipt_id(receipt_id) {
        return Err("Inbound receipt ID must be a SHA-256 hex digest");
    }
    let mut state = load_device_crypto_state(env, store, device_id)?;
    if state.pending_decryptions.remove(receipt_id).is_none() {
        return Ok(true);
    }
    let blob = encode_device_crypto_state(device_id, &state)?;
    write_device_state(env, store, blob)?;
    Ok(true)
}

fn decrypt_olm_message<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
    session_id: &str,
    wire: &[u8],
) -> Result<String, &'static str> {
    if wire.len() < 2 || wire.len() > MAX_OLM_WIRE_BYTES {
        return Err("Encrypted Olm message has an invalid size");
    }
    let message = OlmMessage::from_parts(wire[0] as usize, &wire[1..])
        .map_err(|_| "Encrypted Olm message has an invalid type or encoding")?;
    if matches!(&message, OlmMessage::PreKey(_)) {
        return Err("A pre-key message requires inbound-session creation");
    }
    let mut state = load_device_crypto_state(env, store, device_id)?;
    let session = state
        .sessions
        .get_mut(session_id)
        .ok_or("Olm session was not found")?;
    let plaintext = session
        .decrypt(&message)
        .map_err(|_| "Could not decrypt Olm message")?;
    let plaintext =
        String::from_utf8(plaintext).map_err(|_| "Decrypted Olm message is not valid UTF-8")?;
    if plaintext.len() > MAX_OLM_PLAINTEXT_BYTES {
        return Err("Decrypted Olm plaintext exceeds the message size limit");
    }
    // Persist the advanced receive ratchet before returning plaintext to Kotlin.
    let blob = encode_device_crypto_state(device_id, &state)?;
    write_device_state(env, store, blob)?;
    Ok(plaintext)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeFindEstablishedOutboundOlmSession<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    remote_identity_key: JString<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let remote_identity_key: String = match env.get_string(&remote_identity_key) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    match catch_unwind(AssertUnwindSafe(|| {
        read_established_outbound_olm_session(
            &mut env,
            &store,
            &device_id,
            &remote_identity_key,
        )
    })) {
        Ok(Ok(Some(session_id))) => env
            .new_string(session_id)
            .map(|value| value.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Ok(Ok(None)) => env
            .new_string("")
            .map(|value| value.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Ok(Err(_)) | Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeConfirmOutboundOlmSessionRelay<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    session_id: JString<'local>,
    remote_identity_key: JString<'local>,
    relay_route: JString<'local>,
) -> jboolean {
    let device_id: String = match env.get_string(&device_id) {
        Ok(value) => value.into(),
        Err(_) => return 0,
    };
    let session_id: String = match env.get_string(&session_id) {
        Ok(value) => value.into(),
        Err(_) => return 0,
    };
    let remote_identity_key: String = match env.get_string(&remote_identity_key) {
        Ok(value) => value.into(),
        Err(_) => return 0,
    };
    let relay_route: String = match env.get_string(&relay_route) {
        Ok(value) => value.into(),
        Err(_) => return 0,
    };
    match catch_unwind(AssertUnwindSafe(|| {
        confirm_outbound_olm_session_relay_in_store(
            &mut env,
            &store,
            &device_id,
            &session_id,
            &remote_identity_key,
            &relay_route,
        )
    })) {
        Ok(Ok(())) => 1,
        _ => 0,
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeFindRelayConfirmedOutboundOlmSession<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    remote_identity_key: JString<'local>,
    relay_route: JString<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let remote_identity_key: String = match env.get_string(&remote_identity_key) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let relay_route: String = match env.get_string(&relay_route) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    match catch_unwind(AssertUnwindSafe(|| {
        read_relay_confirmed_outbound_olm_session(
            &mut env,
            &store,
            &device_id,
            &remote_identity_key,
            &relay_route,
        )
    })) {
        Ok(Ok(Some(session_id))) => env
            .new_string(session_id)
            .map(|value| value.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Ok(Ok(None)) => env
            .new_string("")
            .map(|value| value.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Ok(Err(_)) | Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeCreateOutboundOlmSession<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    remote_identity_key: JString<'local>,
    remote_one_time_key: JString<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let identity: String = match env.get_string(&remote_identity_key) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let one_time: String = match env.get_string(&remote_one_time_key) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    match catch_unwind(AssertUnwindSafe(|| {
        create_outbound_olm_session(&mut env, &store, &device_id, &identity, &one_time)
    })) {
        Ok(Ok(id)) => env
            .new_string(id)
            .map(|v| v.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        _ => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeEncryptOlmMessage<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    session_id: JString<'local>,
    plaintext: JString<'local>,
) -> jbyteArray {
    let device_id: String = match env.get_string(&device_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let session_id: String = match env.get_string(&session_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let mut plaintext: String = match env.get_string(&plaintext) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        encrypt_olm_message(&mut env, &store, &device_id, &session_id, &plaintext)
    }));
    plaintext.zeroize();
    match result {
        Ok(Ok(mut wire)) => {
            let output = env.byte_array_from_slice(&wire);
            wire.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeCreateInboundOlmSession<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    remote_identity_key: JString<'local>,
    wire_message: JByteArray<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let identity: String = match env.get_string(&remote_identity_key) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let mut wire = match read_olm_wire_message(&mut env, &wire_message) {
        Ok(v) => v,
        Err(_) => return std::ptr::null_mut(),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        create_inbound_olm_session(&mut env, &store, &device_id, &identity, &wire)
    }));
    wire.zeroize();
    match result {
        Ok(Ok(mut value)) => {
            let output = env.new_string(&value);
            value.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativePrepareInboundOlmSession<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    receipt_id: JString<'local>,
    remote_identity_key: JString<'local>,
    wire_message: JByteArray<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let receipt_id: String = match env.get_string(&receipt_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let identity: String = match env.get_string(&remote_identity_key) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let mut wire = match read_olm_wire_message(&mut env, &wire_message) {
        Ok(v) => v,
        Err(_) => return std::ptr::null_mut(),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        prepare_inbound_prekey_decryption(
            &mut env,
            &store,
            &device_id,
            &receipt_id,
            &identity,
            &wire,
        )
    }));
    wire.zeroize();
    match result {
        Ok(Ok(mut value)) => {
            let output = env.new_string(&value);
            value.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativePrepareOlmMessage<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    receipt_id: JString<'local>,
    session_id: JString<'local>,
    wire_message: JByteArray<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let receipt_id: String = match env.get_string(&receipt_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let session_id: String = match env.get_string(&session_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let mut wire = match read_olm_wire_message(&mut env, &wire_message) {
        Ok(v) => v,
        Err(error) => {
            return env
                .new_string(format!("INCHAT_CRYPTO_ERROR:{error}"))
                .map(|value| value.into_raw())
                .unwrap_or(std::ptr::null_mut());
        }
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        prepare_existing_session_decryption(
            &mut env,
            &store,
            &device_id,
            &receipt_id,
            &session_id,
            &wire,
        )
    }));
    wire.zeroize();
    match result {
        Ok(Ok(mut value)) => {
            let output = env.new_string(&value);
            value.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        Ok(Err(error)) => env
            .new_string(format!("INCHAT_CRYPTO_ERROR:{error}"))
            .map(|value| value.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Err(_) => env
            .new_string("INCHAT_CRYPTO_ERROR:native panic while preparing normal Olm message")
            .map(|value| value.into_raw())
            .unwrap_or(std::ptr::null_mut()),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeFinalizeInboundDecryption<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    receipt_id: JString<'local>,
) -> jboolean {
    let device_id: String = match env.get_string(&device_id) {
        Ok(v) => v.into(),
        Err(_) => return JNI_FALSE,
    };
    let receipt_id: String = match env.get_string(&receipt_id) {
        Ok(v) => v.into(),
        Err(_) => return JNI_FALSE,
    };
    match catch_unwind(AssertUnwindSafe(|| {
        finalize_pending_decryption(&mut env, &store, &device_id, &receipt_id)
    })) {
        Ok(Ok(true)) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeDecryptOlmMessage<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    session_id: JString<'local>,
    wire_message: JByteArray<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let session_id: String = match env.get_string(&session_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let mut wire = match read_olm_wire_message(&mut env, &wire_message) {
        Ok(v) => v,
        Err(_) => return std::ptr::null_mut(),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        decrypt_olm_message(&mut env, &store, &device_id, &session_id, &wire)
    }));
    wire.zeroize();
    match result {
        Ok(Ok(mut value)) => {
            let output = env.new_string(&value);
            value.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}

// Device-transfer envelopes are encrypted end-to-end with a random 256-bit
// one-time key exchanged out-of-band during pairing. The source ID, destination ID,
// and unique transaction ID are authenticated as associated data, so an envelope
// cannot be redirected or replayed into another transfer transaction.
const DEVICE_TRANSFER_HEADER: &[u8; 5] = b"ICTR\x02";
const DEVICE_TRANSFER_NONCE_BYTES: usize = 12;
const DEVICE_TRANSFER_KEY_BYTES: usize = 32;
const MAX_DEVICE_TRANSFER_BYTES: usize =
    DEVICE_TRANSFER_HEADER.len() + DEVICE_TRANSFER_NONCE_BYTES + MAX_DEVICE_STATE_BYTES + 16;

fn device_transfer_aad(source_device_id: &str, target_device_id: &str, transaction_id: &str) -> Vec<u8> {
    format!("INCHAT_DEVICE_IDENTITY_TRANSFER_V2\n{source_device_id}\n{target_device_id}\n{transaction_id}").into_bytes()
}

fn valid_transfer_id(value: &str) -> bool {
    value.len() == 32 && value.bytes().all(|byte| byte.is_ascii_digit() || (b'a'..=b'f').contains(&byte))
}

fn device_transfer_acknowledgement_payload(
    source_device_id: &str,
    target_device_id: &str,
    transaction_id: &str,
    identity_key: &str,
) -> Result<Vec<u8>, &'static str> {
    if !valid_device_id(source_device_id)
        || !valid_device_id(target_device_id)
        || source_device_id == target_device_id
        || !valid_transfer_id(transaction_id)
        || identity_key.is_empty()
        || identity_key.len() > 128
    {
        return Err("Acknowledgement context is invalid");
    }

    Ok(format!(
        "INCHAT_DEVICE_TRANSFER_ACK_V2\n{transaction_id}\n{source_device_id}\n{target_device_id}\n{identity_key}"
    )
    .into_bytes())
}

fn encrypt_device_transfer(
    mut state_blob: Vec<u8>,
    mut transfer_key: Vec<u8>,
    nonce: &[u8],
    source_device_id: &str,
    target_device_id: &str,
    transaction_id: &str,
) -> Result<Vec<u8>, &'static str> {
    if !valid_device_id(source_device_id)
        || !valid_device_id(target_device_id)
        || source_device_id == target_device_id
        || !valid_transfer_id(transaction_id)
        || transfer_key.len() != DEVICE_TRANSFER_KEY_BYTES
        || nonce.len() != DEVICE_TRANSFER_NONCE_BYTES
        || state_blob.is_empty()
        || state_blob.len() > MAX_DEVICE_STATE_BYTES
    {
        state_blob.zeroize();
        transfer_key.zeroize();
        return Err("Device transfer parameters are invalid");
    }

    let aad = device_transfer_aad(source_device_id, target_device_id, transaction_id);
    let cipher = match ChaCha20Poly1305::new_from_slice(&transfer_key) {
        Ok(cipher) => cipher,
        Err(_) => {
            state_blob.zeroize();
            transfer_key.zeroize();
            return Err("Device transfer key is invalid");
        }
    };
    let encrypted = cipher.encrypt(
        Nonce::from_slice(nonce),
        Payload {
            msg: &state_blob,
            aad: &aad,
        },
    );
    state_blob.zeroize();
    transfer_key.zeroize();

    let mut ciphertext = encrypted.map_err(|_| "Could not encrypt device identity transfer")?;
    let mut envelope = Vec::with_capacity(
        DEVICE_TRANSFER_HEADER.len() + nonce.len() + ciphertext.len(),
    );
    envelope.extend_from_slice(DEVICE_TRANSFER_HEADER);
    envelope.extend_from_slice(nonce);
    envelope.append(&mut ciphertext);
    if envelope.len() > MAX_DEVICE_TRANSFER_BYTES {
        envelope.zeroize();
        return Err("Encrypted device transfer exceeds the size limit");
    }
    Ok(envelope)
}

fn decrypt_device_transfer(
    mut envelope: Vec<u8>,
    mut transfer_key: Vec<u8>,
    source_device_id: &str,
    target_device_id: &str,
    transaction_id: &str,
) -> Result<Vec<u8>, &'static str> {
    let minimum = DEVICE_TRANSFER_HEADER.len() + DEVICE_TRANSFER_NONCE_BYTES + 16;
    if !valid_device_id(source_device_id)
        || !valid_device_id(target_device_id)
        || source_device_id == target_device_id
        || !valid_transfer_id(transaction_id)
        || transfer_key.len() != DEVICE_TRANSFER_KEY_BYTES
        || envelope.len() < minimum
        || envelope.len() > MAX_DEVICE_TRANSFER_BYTES
        || !envelope.starts_with(DEVICE_TRANSFER_HEADER)
    {
        envelope.zeroize();
        transfer_key.zeroize();
        return Err("Encrypted device transfer is invalid");
    }

    let nonce_start = DEVICE_TRANSFER_HEADER.len();
    let ciphertext_start = nonce_start + DEVICE_TRANSFER_NONCE_BYTES;
    let aad = device_transfer_aad(source_device_id, target_device_id, transaction_id);
    let cipher = match ChaCha20Poly1305::new_from_slice(&transfer_key) {
        Ok(cipher) => cipher,
        Err(_) => {
            envelope.zeroize();
            transfer_key.zeroize();
            return Err("Device transfer key is invalid");
        }
    };
    let plaintext = cipher.decrypt(
        Nonce::from_slice(&envelope[nonce_start..ciphertext_start]),
        Payload {
            msg: &envelope[ciphertext_start..],
            aad: &aad,
        },
    );
    envelope.zeroize();
    transfer_key.zeroize();
    plaintext.map_err(|_| "Device transfer authentication failed")
}

fn rebind_transferred_device_state(
    mut plaintext: Vec<u8>,
    source_device_id: &str,
    target_device_id: &str,
) -> Result<Vec<u8>, &'static str> {
    if !valid_device_id(source_device_id)
        || !valid_device_id(target_device_id)
        || source_device_id == target_device_id
    {
        plaintext.zeroize();
        return Err("Device transfer IDs are invalid");
    }
    let mut state = decode_device_crypto_state(plaintext, source_device_id)?;
    // Published prekeys were signed with the old device ID. Retire only the
    // unpublished batch and create a fresh batch which will be signed for the
    // destination ID. The long-term identity and all Olm sessions are retained.
    state.account.mark_keys_as_published();
    ensure_unpublished_prekeys(&mut state.account);
    for stored in state.outbound_group_sessions.values_mut() {
        stored.sender_device_id = target_device_id.to_owned();
    }
    encode_device_crypto_state(target_device_id, &state)
}

fn read_transfer_array<'local>(
    env: &mut JNIEnv<'local>,
    value: &JByteArray<'local>,
    expected_length: Option<usize>,
    minimum_length: usize,
    maximum_length: usize,
) -> Result<Vec<u8>, &'static str> {
    let length = env
        .get_array_length(value)
        .map_err(|_| "Could not inspect device transfer buffer")? as usize;
    let valid_length = length >= minimum_length
        && length <= maximum_length
        && expected_length.is_none_or(|expected| length == expected);
    if !valid_length {
        let zeros = vec![0_i8; length];
        let _ = env.set_byte_array_region(value, 0, &zeros);
        return Err("Device transfer buffer has an invalid size");
    }

    let mut java_copy = vec![0_i8; length];
    let copy_result = env.get_byte_array_region(value, 0, &mut java_copy);
    let zeros = vec![0_i8; length];
    let clear_result = env.set_byte_array_region(value, 0, &zeros);
    if copy_result.is_err() || clear_result.is_err() {
        java_copy.zeroize();
        return Err("Could not safely copy and clear temporary device transfer buffer");
    }

    let mut result: Vec<u8> = java_copy.iter().map(|byte| *byte as u8).collect();
    java_copy.zeroize();
    Ok(std::mem::take(&mut result))
}

fn export_device_identity<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    source_device_id: &str,
    target_device_id: &str,
    transaction_id: &str,
    transfer_key: Vec<u8>,
    nonce: Vec<u8>,
) -> Result<Vec<u8>, &'static str> {
    let mut transfer_key = transfer_key;
    let mut nonce = nonce;
    if !valid_device_id(source_device_id)
        || !valid_device_id(target_device_id)
        || source_device_id == target_device_id
        || !valid_transfer_id(transaction_id)
    {
        transfer_key.zeroize();
        nonce.zeroize();
        return Err("Device transfer IDs are invalid");
    }
    let state_blob = match read_optional_device_state(env, store) {
        Ok(Some(blob)) => blob,
        Ok(None) => {
            transfer_key.zeroize();
            nonce.zeroize();
            return Err("No saved Olm device identity exists");
        }
        Err(error) => {
            transfer_key.zeroize();
            nonce.zeroize();
            return Err(error);
        }
    };
    let state = match decode_device_crypto_state(state_blob, source_device_id) {
        Ok(state) => state,
        Err(error) => {
            transfer_key.zeroize();
            nonce.zeroize();
            return Err(error);
        }
    };
    let encoded_state = match encode_device_crypto_state(source_device_id, &state) {
        Ok(encoded) => encoded,
        Err(error) => {
            transfer_key.zeroize();
            nonce.zeroize();
            return Err(error);
        }
    };
    let result = encrypt_device_transfer(
        encoded_state,
        transfer_key,
        &nonce,
        source_device_id,
        target_device_id,
        transaction_id,
    );
    nonce.zeroize();
    result
}

fn import_device_identity<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    source_device_id: &str,
    target_device_id: &str,
    transaction_id: &str,
    mut transfer_key: Vec<u8>,
    mut encrypted_payload: Vec<u8>,
) -> Result<(), &'static str> {
    if !valid_device_id(source_device_id)
        || !valid_device_id(target_device_id)
        || source_device_id == target_device_id
        || !valid_transfer_id(transaction_id)
    {
        transfer_key.zeroize();
        encrypted_payload.zeroize();
        return Err("Device transfer IDs are invalid");
    }
    match read_optional_device_state(env, store) {
        Ok(Some(mut existing)) => {
            existing.zeroize();
            transfer_key.zeroize();
            encrypted_payload.zeroize();
            return Err("Destination already has a crypto identity; refusing to overwrite it");
        }
        Ok(None) => {}
        Err(error) => {
            transfer_key.zeroize();
            encrypted_payload.zeroize();
            return Err(error);
        }
    }

    let plaintext = decrypt_device_transfer(
        encrypted_payload,
        transfer_key,
        source_device_id,
        target_device_id,
        transaction_id,
    )?;
    let state_blob =
        rebind_transferred_device_state(plaintext, source_device_id, target_device_id)?;
    write_device_state(env, store, state_blob)
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeExportDeviceIdentity<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    source_device_id: JString<'local>,
    target_device_id: JString<'local>,
    transaction_id: JString<'local>,
    transfer_key: JByteArray<'local>,
    nonce: JByteArray<'local>,
) -> jbyteArray {
    let source_id: String = match env.get_string(&source_device_id) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let target_id: String = match env.get_string(&target_device_id) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let transaction: String = match env.get_string(&transaction_id) {
        Ok(value) => value.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let mut key = match read_transfer_array(
        &mut env,
        &transfer_key,
        Some(DEVICE_TRANSFER_KEY_BYTES),
        DEVICE_TRANSFER_KEY_BYTES,
        DEVICE_TRANSFER_KEY_BYTES,
    ) {
        Ok(value) => value,
        Err(_) => return std::ptr::null_mut(),
    };
    let mut nonce_bytes = match read_transfer_array(
        &mut env,
        &nonce,
        Some(DEVICE_TRANSFER_NONCE_BYTES),
        DEVICE_TRANSFER_NONCE_BYTES,
        DEVICE_TRANSFER_NONCE_BYTES,
    ) {
        Ok(value) => value,
        Err(_) => {
            key.zeroize();
            return std::ptr::null_mut();
        }
    };

    let result = catch_unwind(AssertUnwindSafe(|| {
        export_device_identity(
            &mut env,
            &store,
            &source_id,
            &target_id,
            &transaction,
            std::mem::take(&mut key),
            std::mem::take(&mut nonce_bytes),
        )
    }));
    key.zeroize();
    nonce_bytes.zeroize();

    match result {
        Ok(Ok(mut payload)) => {
            let output = env.byte_array_from_slice(&payload);
            payload.zeroize();
            output.map(|value| value.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        Ok(Err(_)) | Err(_) => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeImportDeviceIdentity<
    'local,
>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    source_device_id: JString<'local>,
    target_device_id: JString<'local>,
    transaction_id: JString<'local>,
    transfer_key: JByteArray<'local>,
    encrypted_payload: JByteArray<'local>,
) -> jboolean {
    let source_id: String = match env.get_string(&source_device_id) {
        Ok(value) => value.into(),
        Err(_) => return JNI_FALSE,
    };
    let target_id: String = match env.get_string(&target_device_id) {
        Ok(value) => value.into(),
        Err(_) => return JNI_FALSE,
    };
    let transaction: String = match env.get_string(&transaction_id) {
        Ok(value) => value.into(),
        Err(_) => return JNI_FALSE,
    };
    let mut key = match read_transfer_array(
        &mut env,
        &transfer_key,
        Some(DEVICE_TRANSFER_KEY_BYTES),
        DEVICE_TRANSFER_KEY_BYTES,
        DEVICE_TRANSFER_KEY_BYTES,
    ) {
        Ok(value) => value,
        Err(_) => return JNI_FALSE,
    };
    let mut payload = match read_transfer_array(
        &mut env,
        &encrypted_payload,
        None,
        DEVICE_TRANSFER_HEADER.len() + DEVICE_TRANSFER_NONCE_BYTES + 16,
        MAX_DEVICE_TRANSFER_BYTES,
    ) {
        Ok(value) => value,
        Err(_) => {
            key.zeroize();
            return JNI_FALSE;
        }
    };

    let result = catch_unwind(AssertUnwindSafe(|| {
        import_device_identity(
            &mut env,
            &store,
            &source_id,
            &target_id,
            &transaction,
            std::mem::take(&mut key),
            std::mem::take(&mut payload),
        )
    }));
    key.zeroize();
    payload.zeroize();

    match result {
        Ok(Ok(())) => JNI_TRUE,
        Ok(Err(_)) | Err(_) => JNI_FALSE,
    }
}

fn device_identity_ed25519_key<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    device_id: &str,
) -> Result<String, &'static str> {
    let blob = read_optional_device_state(env, store)?
        .ok_or("No Olm device identity exists")?;
    let state = decode_device_crypto_state(blob, device_id)?;
    Ok(state.account.identity_keys().ed25519.to_base64())
}

fn create_device_transfer_acknowledgement<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    source: &str,
    target: &str,
    transaction: &str,
) -> Result<Vec<u8>, &'static str> {
    let blob = read_optional_device_state(env, store)?
        .ok_or("No imported Olm device identity exists")?;
    let state = decode_device_crypto_state(blob, target)?;
    let identity_key = state.account.identity_keys().ed25519.to_base64();
    let payload = device_transfer_acknowledgement_payload(
        source,
        target,
        transaction,
        &identity_key,
    )?;
    // Sign the transaction context with the transferred identity key. The source
    // retains the same key until retirement, so this is not independent proof that
    // a distinct destination device completed import; authenticated pairing remains
    // a required prerequisite for the eventual user-facing transfer flow.
    Ok(state.account.sign(&payload).to_base64().into_bytes())
}

fn verify_device_transfer_acknowledgement<'local>(
    env: &mut JNIEnv<'local>,
    store: &JObject<'local>,
    source: &str,
    target: &str,
    transaction: &str,
    mut acknowledgement: Vec<u8>,
) -> Result<bool, &'static str> {
    let result = (|| {
        let encoded_signature = std::str::from_utf8(&acknowledgement)
            .map_err(|_| "Acknowledgement is not valid UTF-8")?;
        let signature = Ed25519Signature::from_base64(encoded_signature)
            .map_err(|_| "Acknowledgement signature is malformed")?;
        let identity_key = device_identity_ed25519_key(env, store, source)?;
        let public_key = Ed25519PublicKey::from_base64(&identity_key)
            .map_err(|_| "Source Ed25519 identity key is malformed")?;
        let payload = device_transfer_acknowledgement_payload(
            source,
            target,
            transaction,
            &identity_key,
        )?;
        Ok(public_key.verify(&payload, &signature).is_ok())
    })();
    acknowledgement.zeroize();
    result
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeCreateDeviceTransferAcknowledgement<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    source_device_id: JString<'local>,
    target_device_id: JString<'local>,
    transaction_id: JString<'local>,
) -> jbyteArray {
    let source: String = match env.get_string(&source_device_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let target: String = match env.get_string(&target_device_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let transaction: String = match env.get_string(&transaction_id) {
        Ok(v) => v.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        create_device_transfer_acknowledgement(
            &mut env,
            &store,
            &source,
            &target,
            &transaction,
        )
    }));
    match result {
        Ok(Ok(mut receipt)) => {
            let output = env.byte_array_from_slice(&receipt);
            receipt.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeVerifyDeviceTransferAcknowledgement<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    source_device_id: JString<'local>,
    target_device_id: JString<'local>,
    transaction_id: JString<'local>,
    acknowledgement: JByteArray<'local>,
) -> jboolean {
    let source: String = match env.get_string(&source_device_id) {
        Ok(v) => v.into(),
        Err(_) => return JNI_FALSE,
    };
    let target: String = match env.get_string(&target_device_id) {
        Ok(v) => v.into(),
        Err(_) => return JNI_FALSE,
    };
    let transaction: String = match env.get_string(&transaction_id) {
        Ok(v) => v.into(),
        Err(_) => return JNI_FALSE,
    };
    let mut receipt = match read_transfer_array(&mut env, &acknowledgement, None, 1, 128) {
        Ok(v) => v,
        Err(_) => return JNI_FALSE,
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        verify_device_transfer_acknowledgement(
            &mut env,
            &store,
            &source,
            &target,
            &transaction,
            std::mem::take(&mut receipt),
        )
    }));
    receipt.zeroize();
    match result {
        Ok(Ok(true)) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}

#[cfg(test)]
mod tests {
    use zeroize::Zeroize;
    use super::{
        decode_device_account_state, encode_device_account_state, public_device_key_bundle,
        signed_key_payload, valid_device_id, SIGNATURE_CONTEXT,
    };
    use vodozemac::olm::{Account, OlmMessage, Session, SessionConfig};
    use vodozemac::{Ed25519PublicKey, Ed25519Signature};
    use crate::megolm::{InboundGroupSession, OutboundGroupSession};

    #[test]
    fn outbound_group_sessions_are_idempotent_per_epoch_and_rotate_on_membership_change() {
        let mut state = super::DeviceCryptoState {
            account: Account::new(),
            sessions: std::collections::BTreeMap::new(),
                session_remote_identity_keys: std::collections::BTreeMap::new(),
                session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
            pending_group_decryptions: std::collections::BTreeMap::new(),
            pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
            retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };

        assert!(super::existing_outbound_group_session_id(
            &state, "group-1", 3, "sender-user", "sender-device",
        ).is_err());
        assert!(state.outbound_group_sessions.is_empty());

        let (first_id, created) = super::ensure_outbound_group_session(
            &mut state, "group-1", 3, "sender-user", "sender-device", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        ).unwrap();
        assert!(created);
        assert_eq!(
            super::existing_outbound_group_session_id(
                &state, "group-1", 3, "sender-user", "sender-device",
            ).unwrap(),
            first_id,
        );

        let (same_roster_id, same_roster_fingerprint) =
            super::existing_outbound_group_session_metadata(
                &state, "group-1", 3, "sender-user", "sender-device",
            ).unwrap();
        assert_eq!(same_roster_id, first_id);
        assert_eq!(
            same_roster_fingerprint,
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        );

        let (same_roster_id, created) = super::ensure_outbound_group_session(
            &mut state, "group-1", 3, "sender-user", "sender-device", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        ).unwrap();
        assert!(!created);
        assert_eq!(same_roster_id, first_id);
        assert_eq!(state.retired_outbound_group_sessions.len(), 0);

        let (rotated_id, created) = super::ensure_outbound_group_session(
            &mut state, "group-1", 3, "sender-user", "sender-device", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
        ).unwrap();
        assert!(created);
        assert_ne!(rotated_id, first_id);
        assert_eq!(state.retired_outbound_group_sessions.len(), 1);
        assert_eq!(
            super::existing_outbound_group_session_id_exact(
                &state, "group-1", 3, "sender-user", "sender-device", &first_id,
            ).unwrap(),
            first_id,
        );
        assert!(
            !super::export_outbound_group_session_key_for_id(
                &state, "group-1", 3, "sender-user", "sender-device", &first_id,
            ).unwrap().is_empty()
        );

        let session_count = state.outbound_group_sessions.len();
        assert!(super::existing_outbound_group_session_id(
            &state, "group-1", 2, "sender-user", "sender-device",
        ).is_err());
        assert_eq!(state.outbound_group_sessions.len(), session_count);

        let (next_epoch_id, created) = super::ensure_outbound_group_session(
            &mut state, "group-1", 4, "sender-user", "sender-device", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
        ).unwrap();
        assert!(created);
        assert_ne!(next_epoch_id, rotated_id);
        assert_eq!(state.retired_outbound_group_sessions.len(), 2);

        // The archive survives encrypted device-state serialization and restart.
        let encoded = super::encode_device_crypto_state("sender-device", &state)
            .expect("active and retired Megolm sessions should serialize");
        let restored = super::decode_device_crypto_state(encoded, "sender-device")
            .expect("active and retired Megolm sessions should restore");
        assert_eq!(restored.outbound_group_sessions.len(), 1);
        assert_eq!(restored.retired_outbound_group_sessions.len(), 2);
        assert_eq!(
            super::existing_outbound_group_session_id_exact(
                &restored, "group-1", 3, "sender-user", "sender-device", &first_id,
            ).unwrap(),
            first_id,
        );
        assert!(
            !super::export_outbound_group_session_key_for_id(
                &restored, "group-1", 3, "sender-user", "sender-device", &first_id,
            ).unwrap().is_empty()
        );
        assert!(
            !super::export_outbound_group_session_key(
                &restored, "group-1", 4, "sender-user", "sender-device",
            ).unwrap().is_empty()
        );
    }

    #[test]
    fn inbound_group_key_import_is_idempotent_and_binds_sender_epoch() {
        let mut sender = OutboundGroupSession::new();
        let session_key = sender.export_session_key();
        let session_id = sender.session_id();
        let mut state = super::DeviceCryptoState {
            account: Account::new(),
            sessions: std::collections::BTreeMap::new(),
                session_remote_identity_keys: std::collections::BTreeMap::new(),
                session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
                pending_group_decryptions: std::collections::BTreeMap::new(),
                pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
                retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };

        assert!(super::import_inbound_group_session(
            &mut state,
            "group-1",
            8,
            "sender-user",
            "sender-device",
            &session_id,
            &session_key,
        )
        .unwrap());
        let key = super::inbound_group_session_key(
            "group-1",
            8,
            "sender-user",
            "sender-device",
            &session_id,
        );
        let first = sender.encrypt(b"one").unwrap();
        let stored = state.inbound_group_sessions.get_mut(&key).unwrap();
        assert_eq!(stored.session.decrypt(&first.ciphertext).unwrap().0, b"one");
        let mut before = stored.session.serialize_for_encrypted_storage().unwrap();

        assert!(!super::import_inbound_group_session(
            &mut state,
            "group-1",
            8,
            "sender-user",
            "sender-device",
            &session_id,
            &session_key,
        )
        .unwrap());

        let stored = state.inbound_group_sessions.get(&key).unwrap();
        let after = stored.session.serialize_for_encrypted_storage().unwrap();
        assert_eq!(before, after);
        before.zeroize();

        assert!(super::import_inbound_group_session(
            &mut state,
            "group-1",
            9,
            "sender-user",
            "sender-device",
            &session_id,
            &session_key,
        )
        .is_err());
        assert_eq!(state.inbound_group_sessions.len(), 1);

        assert!(super::import_inbound_group_session(
            &mut state,
            "group-1",
            8,
            "sender-user",
            "sender-device",
            "another-session-id",
            &session_key,
        )
        .is_err());
        assert!(super::import_inbound_group_session(
            &mut state,
            "group-1",
            8,
            "sender-user",
            "sender/device",
            &session_id,
            &session_key,
        )
        .is_err());
    }

    #[test]
    fn device_account_pickle_round_trips_and_is_bound_to_device_id() {
        let mut account = Account::new();
        account.generate_one_time_keys(4);
        account.generate_fallback_key();
        let expected_identity = account.identity_keys();

        let state = encode_device_account_state("device-alpha", &account)
            .expect("device state should serialize");
        let restored = decode_device_account_state(state.clone(), "device-alpha")
            .expect("device state should restore");

        assert_eq!(expected_identity, restored.identity_keys());
        assert!(decode_device_account_state(state, "device-beta").is_err());
    }

    #[test]
    fn pending_decryption_records_round_trip_in_device_state() {
        let account = Account::new();
        let mut pending_decryptions = std::collections::BTreeMap::new();
        pending_decryptions.insert(
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef".to_owned(),
            super::PendingDecryption {
                session_id: "session-123".to_owned(),
                ciphertext: vec![1, 2, 3, 4],
                plaintext: "recover this exact plaintext".to_owned(),
            },
        );
        let state = super::DeviceCryptoState {
            account,
            sessions: std::collections::BTreeMap::new(),
                session_remote_identity_keys: std::collections::BTreeMap::new(),
                session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions,
            pending_group_decryptions: std::collections::BTreeMap::new(),
            pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
                retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };

        let encoded = super::encode_device_crypto_state("pending-device", &state)
            .expect("pending state should serialize");
        let restored = super::decode_device_crypto_state(encoded, "pending-device")
            .expect("pending state should restore");
        let pending = restored
            .pending_decryptions
            .get("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef")
            .expect("pending receipt should survive state restoration");

        assert_eq!(pending.session_id, "session-123");
        assert_eq!(pending.ciphertext, vec![1, 2, 3, 4]);
        assert_eq!(pending.plaintext, "recover this exact plaintext");
    }

    #[test]
    fn legacy_device_state_migrates_without_changing_identity() {
        let mut account = Account::new();
        account.generate_one_time_keys(3);
        account.generate_fallback_key();
        let expected_identity = account.identity_keys();
        let serialized =
            serde_json::to_vec(&account.pickle()).expect("legacy account should serialize");
        let device_id = "legacy-device";
        let mut legacy = Vec::new();
        legacy.extend_from_slice(super::DEVICE_STATE_HEADER_V1);
        legacy.push(device_id.len() as u8);
        legacy.extend_from_slice(device_id.as_bytes());
        legacy.extend_from_slice(&serialized);

        let restored = super::decode_device_crypto_state(legacy, device_id)
            .expect("legacy state should remain readable");
        assert_eq!(restored.account.identity_keys(), expected_identity);
        assert!(restored.sessions.is_empty());

        let migrated = super::encode_device_crypto_state(device_id, &restored)
            .expect("legacy state should migrate to the unified format");
        assert!(migrated.starts_with(super::DEVICE_STATE_HEADER_V2));
        let round_trip = super::decode_device_crypto_state(migrated, device_id)
            .expect("migrated state should restore");
        assert_eq!(round_trip.account.identity_keys(), expected_identity);
    }

    #[test]
    fn unified_device_state_restores_sessions_and_receive_ratchet() {
        let alice = Account::new();
        let mut bob = Account::new();
        bob.generate_one_time_keys(1);
        let bob_key = *bob.one_time_keys().values().next().expect("Bob key exists");
        let mut alice_session = alice
            .create_outbound_session(SessionConfig::version_1(), bob.curve25519_key(), bob_key)
            .expect("Alice session should be created");
        let session_id = alice_session.session_id();

        let first = alice_session
            .encrypt("hello")
            .expect("first message encrypts");
        let pre_key = match first {
            OlmMessage::PreKey(message) => message,
            OlmMessage::Normal(_) => panic!("first message should be a pre-key message"),
        };
        bob.mark_keys_as_published();
        let inbound = bob
            .create_inbound_session(SessionConfig::version_1(), alice.curve25519_key(), &pre_key)
            .expect("Bob should establish the inbound session");
        assert_eq!(inbound.plaintext.as_slice(), b"hello");
        let mut bob_session = inbound.session;

        let mut sessions = std::collections::BTreeMap::new();
        sessions.insert(session_id.clone(), alice_session);
        let bob_identity_key = bob.curve25519_key().to_base64();
        let mut session_remote_identity_keys = std::collections::BTreeMap::new();
        session_remote_identity_keys.insert(session_id.clone(), bob_identity_key.clone());
        let state = super::DeviceCryptoState {
            account: alice,
            sessions,
            session_remote_identity_keys,
            session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
                pending_group_decryptions: std::collections::BTreeMap::new(),
                pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
                retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };
        let encoded = super::encode_device_crypto_state("session-device", &state)
            .expect("unified state should serialize");
        let mut restored = super::decode_device_crypto_state(encoded, "session-device")
            .expect("unified state should restore");
        assert_eq!(restored.sessions.len(), 1);
        assert_eq!(
            restored.session_remote_identity_keys.get(&session_id),
            Some(&bob_identity_key),
        );

        let reply = bob_session
            .encrypt("persisted reply")
            .expect("reply encrypts");
        let session = restored
            .sessions
            .get_mut(&session_id)
            .expect("session restored");
        let plaintext = session
            .decrypt(&reply)
            .expect("restored ratchet decrypts reply");
        assert_eq!(plaintext.as_slice(), b"persisted reply");

        let second_save = super::encode_device_crypto_state("session-device", &restored)
            .expect("advanced ratchet should serialize");
        let mut restored_again = super::decode_device_crypto_state(second_save, "session-device")
            .expect("advanced ratchet should restore");
        let follow_up = bob_session
            .encrypt("second reply")
            .expect("second reply encrypts");
        let plaintext = restored_again
            .sessions
            .get_mut(&session_id)
            .expect("session survives second restore")
            .decrypt(&follow_up)
            .expect("second restored ratchet decrypts");
        assert_eq!(plaintext.as_slice(), b"second reply");
    }

    #[test]
    fn consecutive_prekey_messages_reuse_one_inbound_session_before_peer_reply() {
        let mut receiver = Account::new();
        receiver.generate_one_time_keys(1);
        let receiver_one_time_key = *receiver.one_time_keys().values().next()
            .expect("receiver one-time prekey exists");
        receiver.mark_keys_as_published();

        let sender = Account::new();
        let sender_identity_key = sender.curve25519_key().to_base64();
        let mut outbound = sender.create_outbound_session(
            SessionConfig::version_1(),
            receiver.curve25519_key(),
            receiver_one_time_key,
        ).expect("sender creates an outbound session");

        let mut state = super::DeviceCryptoState {
            account: receiver,
            sessions: std::collections::BTreeMap::new(),
            session_remote_identity_keys: std::collections::BTreeMap::new(),
            session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
            pending_group_decryptions: std::collections::BTreeMap::new(),
            pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
            retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };

        let first = outbound.encrypt("first message")
            .expect("first message encrypts");
        assert!(matches!(&first, OlmMessage::PreKey(_)));
        let (session_id, first_plaintext) =
            super::decrypt_or_establish_inbound_prekey_message(
                &mut state,
                &sender_identity_key,
                &first,
            ).expect("receiver establishes the inbound session");
        assert_eq!("first message", first_plaintext);

        // Until a reply is decrypted, Vodozemac still emits pre-key envelopes.
        // The receiver must advance the existing session instead of consuming
        // the same one-time key or trying to create a duplicate session.
        assert!(!outbound.has_received_message());
        let second = outbound.encrypt("second message")
            .expect("second message encrypts");
        assert!(matches!(&second, OlmMessage::PreKey(_)));
        let (second_session_id, second_plaintext) =
            super::decrypt_or_establish_inbound_prekey_message(
                &mut state,
                &sender_identity_key,
                &second,
            ).expect("receiver decrypts the repeated pre-key message");

        assert_eq!(session_id, second_session_id);
        assert_eq!("second message", second_plaintext);
        assert_eq!(1, state.sessions.len());
        assert_eq!(
            Some(&sender_identity_key),
            state.session_remote_identity_keys.get(&session_id),
        );
    }

    #[test]
    fn outbound_olm_session_reuse_requires_exact_relay_ack_and_peer_identity() {
        let alice = Account::new();
        let alice_identity_key = alice.curve25519_key();
        let mut bob = Account::new();
        bob.generate_one_time_keys(1);
        let bob_identity = bob.curve25519_key();
        let bob_identity_key = bob_identity.to_base64();
        let bob_one_time_key = *bob.one_time_keys().values().next().expect("Bob prekey exists");
        let session = alice
            .create_outbound_session(
                SessionConfig::version_1(),
                bob.curve25519_key(),
                bob_one_time_key,
            )
            .expect("Alice creates an outbound session");
        let session_id = session.session_id();

        let mut sessions = std::collections::BTreeMap::new();
        sessions.insert(session_id.clone(), session);
        let mut peer_identities = std::collections::BTreeMap::new();
        peer_identities.insert(session_id.clone(), bob_identity_key.clone());
        let mut state = super::DeviceCryptoState {
            account: alice,
            sessions,
            session_remote_identity_keys: peer_identities,
            session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
            pending_group_decryptions: std::collections::BTreeMap::new(),
            pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
            retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };

        assert_eq!(
            None,
            super::find_relay_confirmed_outbound_olm_session(
                &state,
                &bob_identity_key,
                "cloudflare",
            ),
            "A session is not reusable before the first delivery receipt is acknowledged",
        );
        assert!(
            super::confirm_outbound_olm_session_relay(
                &mut state,
                &session_id,
                "invalid-peer-identity",
                "cloudflare",
            ).is_err(),
            "A delivery acknowledgement must match the session's pinned peer identity",
        );
        assert!(
            super::confirm_outbound_olm_session_relay(
                &mut state,
                &session_id,
                &bob_identity_key,
                "unknown-relay",
            ).is_err(),
            "Only known relay routes may bind a session",
        );

        super::confirm_outbound_olm_session_relay(
            &mut state,
            &session_id,
            &bob_identity_key,
            "cloudflare",
        ).expect("exact durable acknowledgement binds the session to its relay");

        assert_eq!(
            Some(session_id.clone()),
            super::find_relay_confirmed_outbound_olm_session(
                &state,
                &bob_identity_key,
                "cloudflare",
            ),
            "An exact durable inbox ACK permits same-relay reuse before the peer replies",
        );

        // The peer must actually decrypt the prekey and send a reply before
        // the session can switch to normal Double Ratchet messages.
        let initial = state.sessions.get_mut(&session_id).unwrap()
            .encrypt("initial message")
            .expect("initial prekey encrypts");
        let prekey = match initial {
            OlmMessage::PreKey(message) => message,
            OlmMessage::Normal(_) => panic!("first session message must be prekey"),
        };
        bob.mark_keys_as_published();
        let mut inbound = bob.create_inbound_session(
            SessionConfig::version_1(),
            alice_identity_key,
            &prekey,
        ).expect("Bob decrypts the initial prekey");
        let reply = inbound.session.encrypt("peer reply")
            .expect("Bob's reply encrypts");
        state.sessions.get_mut(&session_id).unwrap()
            .decrypt(&reply)
            .expect("Alice receives and decrypts Bob's reply");

        assert_eq!(
            Some(session_id.clone()),
            super::find_relay_confirmed_outbound_olm_session(
                &state,
                &bob_identity_key,
                "cloudflare",
            ),
        );
        assert_eq!(
            None,
            super::find_relay_confirmed_outbound_olm_session(
                &state,
                &bob_identity_key,
                "firebase",
            ),
            "A session must not be moved across independently ordered relays",
        );

        let encoded = super::encode_device_crypto_state("sender-device", &state)
            .expect("relay confirmation should persist in encrypted device state");
        let restored = super::decode_device_crypto_state(encoded, "sender-device")
            .expect("relay-bound session state should decode");
        assert_eq!(
            Some(&"cloudflare".to_owned()),
            restored.session_relay_routes.get(&session_id),
        );
        assert_eq!(
            Some(session_id),
            super::find_relay_confirmed_outbound_olm_session(
                &restored,
                &bob_identity_key,
                "cloudflare",
            ),
        );
    }

    #[test]
    fn established_olm_session_lookup_requires_a_peer_reply_and_exact_identity() {
        let alice = Account::new();
        let mut bob = Account::new();
        bob.generate_one_time_keys(1);
        let bob_identity = bob.curve25519_key();
        let bob_identity_key = bob_identity.to_base64();
        let bob_one_time_key = *bob.one_time_keys().values().next().expect("Bob prekey exists");
        let alice_session = alice
            .create_outbound_session(SessionConfig::version_1(), bob_identity, bob_one_time_key)
            .expect("Alice creates an outbound session");
        let session_id = alice_session.session_id();
        let mut sessions = std::collections::BTreeMap::new();
        sessions.insert(session_id.clone(), alice_session);

        let mut peer_identities = std::collections::BTreeMap::new();
        peer_identities.insert(session_id.clone(), bob_identity_key.clone());
        let unestablished = super::DeviceCryptoState {
            account: alice,
            sessions,
            session_remote_identity_keys: peer_identities.clone(),
            session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
            pending_group_decryptions: std::collections::BTreeMap::new(),
            pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
            retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };
        assert_eq!(
            None,
            super::find_established_outbound_olm_session(&unestablished, &bob_identity_key),
            "A first-message session must not be reused before the recipient replies",
        );

        let alice_session_pickle = unestablished.sessions.get(&session_id).unwrap().pickle();
        let mut alice_session = vodozemac::olm::Session::from_pickle(alice_session_pickle);
        let first = alice_session.encrypt("initial hello").expect("prekey message encrypts");
        let pre_key = match first {
            OlmMessage::PreKey(message) => message,
            OlmMessage::Normal(_) => panic!("the first message must be a prekey message"),
        };
        bob.mark_keys_as_published();
        let mut inbound = bob
            .create_inbound_session(SessionConfig::version_1(), unestablished.account.curve25519_key(), &pre_key)
            .expect("Bob establishes the matching inbound session");
        let reply = inbound.session.encrypt("reply").expect("Bob reply encrypts");
        alice_session.decrypt(&reply).expect("Alice receives Bob's reply");

        let mut established_sessions = std::collections::BTreeMap::new();
        established_sessions.insert(session_id.clone(), alice_session);
        let established = super::DeviceCryptoState {
            account: unestablished.account,
            sessions: established_sessions,
            session_remote_identity_keys: peer_identities,
            session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
            pending_group_decryptions: std::collections::BTreeMap::new(),
            pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
            retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };
        assert_eq!(
            Some(session_id),
            super::find_established_outbound_olm_session(&established, &bob_identity_key),
        );
        let unrelated_identity = Account::new().curve25519_key().to_base64();
        assert_eq!(
            None,
            super::find_established_outbound_olm_session(&established, &unrelated_identity),
            "An established session must never cross device-identity boundaries",
        );
    }

    #[test]
    fn outbound_megolm_ratchet_round_trips_in_keystore_device_state() {
        let mut sender = OutboundGroupSession::new();
        let session_id = sender.session_id();
        let session_key = sender.export_session_key();
        let mut recipient =
            InboundGroupSession::from_session_key(&session_key).expect("session key imports");

        let first = sender.encrypt(b"before native state restart").unwrap();
        assert_eq!(
            recipient.decrypt(&first.ciphertext).unwrap().0,
            b"before native state restart"
        );

        let mut outbound_group_sessions = std::collections::BTreeMap::new();
        outbound_group_sessions.insert(
            "group-1".to_owned(),
            super::StoredOutboundGroupSession {
                membership_epoch: 4,
                sender_user_id: "sender-user".to_owned(),
                sender_device_id: "sender-device".to_owned(),
                target_roster_fingerprint: "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa".to_owned(),
                session: sender,
            },
        );
        let state = super::DeviceCryptoState {
            account: Account::new(),
            sessions: std::collections::BTreeMap::new(),
                session_remote_identity_keys: std::collections::BTreeMap::new(),
                session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
                pending_group_decryptions: std::collections::BTreeMap::new(),
                pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions,
            retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };

        let encoded = super::encode_device_crypto_state("sender-device", &state)
            .expect("outbound Megolm state should serialize");
        let mut restored =
            super::decode_device_crypto_state(encoded, "sender-device")
                .expect("outbound Megolm state should restore");
        let stored = restored
            .outbound_group_sessions
            .get_mut("group-1")
            .expect("outbound Megolm session should be restored");
        assert_eq!(stored.membership_epoch, 4);
        assert_eq!(stored.sender_device_id, "sender-device");
        assert_eq!(stored.session.session_id(), session_id);

        let second = stored
            .session
            .encrypt(b"after native state restart")
            .unwrap();
        assert_eq!(
            recipient.decrypt(&second.ciphertext).unwrap().0,
            b"after native state restart"
        );
    }

    #[test]
    fn inbound_megolm_ratchet_round_trips_with_authenticated_sender_metadata() {
        let mut sender = OutboundGroupSession::new();
        let session_id = sender.session_id();
        let mut recipient =
            InboundGroupSession::from_session_key(&sender.export_session_key())
                .expect("signed Megolm session key imports");

        let first = sender.encrypt(b"before recipient restart").unwrap();
        assert_eq!(
            recipient.decrypt(&first.ciphertext).unwrap().0,
            b"before recipient restart"
        );

        let key = super::inbound_group_session_key(
            "group-1",
            7,
            "sender-user",
            "sender-device",
            &session_id,
        );
        let mut inbound_group_sessions = std::collections::BTreeMap::new();
        inbound_group_sessions.insert(
            key,
            super::StoredInboundGroupSession {
                group_id: "group-1".to_owned(),
                membership_epoch: 7,
                sender_user_id: "sender-user".to_owned(),
                sender_device_id: "sender-device".to_owned(),
                session: recipient,
            },
        );
        let state = super::DeviceCryptoState {
            account: Account::new(),
            sessions: std::collections::BTreeMap::new(),
                session_remote_identity_keys: std::collections::BTreeMap::new(),
                session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
                pending_group_decryptions: std::collections::BTreeMap::new(),
                pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
                retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions,
        };

        let encoded = super::encode_device_crypto_state("recipient-device", &state)
            .expect("inbound Megolm state should serialize");
        let mut restored =
            super::decode_device_crypto_state(encoded, "recipient-device")
                .expect("inbound Megolm state should restore");
        let key = super::inbound_group_session_key(
            "group-1",
            7,
            "sender-user",
            "sender-device",
            &session_id,
        );
        let stored = restored
            .inbound_group_sessions
            .get_mut(&key)
            .expect("inbound Megolm session should be restored");
        assert_eq!(stored.group_id, "group-1");
        assert_eq!(stored.membership_epoch, 7);
        assert_eq!(stored.sender_user_id, "sender-user");
        assert_eq!(stored.sender_device_id, "sender-device");
        assert_eq!(stored.session.session_id(), session_id);

        let second = sender.encrypt(b"after recipient restart").unwrap();
        assert_eq!(
            stored.session.decrypt(&second.ciphertext).unwrap().0,
            b"after recipient restart"
        );
    }

    #[test]
    fn previous_v2_device_state_without_megolm_fields_remains_readable() {
        let device_id = "legacy-v2-device";
        let state = super::DeviceCryptoState {
            account: Account::new(),
            sessions: std::collections::BTreeMap::new(),
                session_remote_identity_keys: std::collections::BTreeMap::new(),
                session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
                pending_group_decryptions: std::collections::BTreeMap::new(),
                pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
                retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };
        let encoded = super::encode_device_crypto_state(device_id, &state)
            .expect("current state should encode");
        let prefix_len = super::DEVICE_STATE_HEADER_V2.len() + 1 + device_id.len();
        let mut envelope: serde_json::Value =
            serde_json::from_slice(&encoded[prefix_len..]).unwrap();
        let object = envelope.as_object_mut().unwrap();
        object.remove("outboundGroupSessions");
        object.remove("inboundGroupSessions");

        let mut legacy_v2 = Vec::new();
        legacy_v2.extend_from_slice(super::DEVICE_STATE_HEADER_V2);
        legacy_v2.push(device_id.len() as u8);
        legacy_v2.extend_from_slice(device_id.as_bytes());
        legacy_v2.extend_from_slice(&serde_json::to_vec(&envelope).unwrap());

        let restored = super::decode_device_crypto_state(legacy_v2, device_id)
            .expect("previous v2 state must default missing Megolm maps to empty");
        assert!(restored.outbound_group_sessions.is_empty());
        assert!(restored.inbound_group_sessions.is_empty());
    }

    #[test]
    fn transfer_acknowledgement_signature_binds_the_transfer_context() {
        let account = Account::new();
        let public_key = account.identity_keys().ed25519;
        let identity_key = public_key.to_base64();
        let source = "source";
        let target = "target";
        let transaction = "0123456789abcdef0123456789abcdef";
        let payload = super::device_transfer_acknowledgement_payload(
            source,
            target,
            transaction,
            &identity_key,
        )
        .unwrap();
        let signature = account.sign(&payload);
        assert!(public_key.verify(&payload, &signature).is_ok());

        for (other_source, other_target, other_transaction) in [
            ("other", target, transaction),
            (source, "other", transaction),
            (source, target, "1123456789abcdef0123456789abcdef"),
        ] {
            let different_payload = super::device_transfer_acknowledgement_payload(
                other_source,
                other_target,
                other_transaction,
                &identity_key,
            )
            .unwrap();
            assert!(public_key.verify(&different_payload, &signature).is_err());
        }

        let other_account = Account::new();
        let forged_signature = other_account.sign(&payload);
        assert!(public_key.verify(&payload, &forged_signature).is_err());
    }

    #[test]
    fn device_ids_reject_delimiters_and_unbounded_values() {
        assert!(valid_device_id("device-123_abc"));
        assert!(!valid_device_id(""));
        assert!(!valid_device_id("device/other"));
        assert!(!valid_device_id("device\nother"));
        assert!(!valid_device_id(&"x".repeat(65)));
    }

    #[test]
    fn public_bundle_contains_signed_one_time_and_fallback_keys() {
        let mut account = Account::new();
        account.generate_one_time_keys(3);
        account.generate_fallback_key();

        let device_id = "device-test-1";
        let bundle = public_device_key_bundle(&account, device_id);
        assert_eq!(bundle["schemaVersion"], 1);
        assert_eq!(bundle["deviceId"], device_id);

        let identity_key = Ed25519PublicKey::from_base64(
            bundle["identityKeys"]["ed25519"]
                .as_str()
                .expect("Ed25519 identity key should be a string"),
        )
        .expect("Ed25519 identity key should decode");

        let curve25519_identity_key = bundle["identityKeys"]["curve25519"]
            .as_str()
            .expect("Curve25519 identity key should be a string");
        let curve25519_identity_signature = Ed25519Signature::from_base64(
            bundle["identityKeys"]["curve25519Signature"]
                .as_str()
                .expect("Curve25519 identity signature should be a string"),
        )
        .expect("Curve25519 identity signature should decode");
        let identity_payload = format!(
            "{SIGNATURE_CONTEXT}\n{device_id}\nidentity_curve25519\n{curve25519_identity_key}"
        );
        identity_key
            .verify(identity_payload.as_bytes(), &curve25519_identity_signature)
            .expect("Curve25519 identity key should be signed by the Ed25519 identity");

        let mut entries = bundle["oneTimeKeys"]
            .as_array()
            .expect("one-time keys should be an array")
            .clone();
        entries.push(
            bundle["fallbackKey"]
                .as_object()
                .map(|_| bundle["fallbackKey"].clone())
                .expect("fallback key should exist"),
        );

        assert_eq!(entries.len(), 4);
        for entry in entries {
            let key_id = entry["keyId"].as_str().expect("key ID should be a string");
            let public_key = entry["key"]
                .as_str()
                .expect("public prekey should be a string");
            let signature = Ed25519Signature::from_base64(
                entry["signature"]
                    .as_str()
                    .expect("signature should be a string"),
            )
            .expect("signature should decode");

            let kind = entry["keyKind"]
                .as_str()
                .expect("prekey kind should be a string");
            assert!(kind == "one_time" || kind == "fallback");
            let payload = signed_key_payload(device_id, kind, key_id, public_key);
            identity_key
                .verify(payload.as_bytes(), &signature)
                .expect("public prekey signature should verify");
        }

        assert!(SIGNATURE_CONTEXT.starts_with("INCHAT_"));
    }

    #[test]
    fn public_device_bundle_verification_rejects_tampering() {
        let mut account = Account::new();
        account.generate_one_time_keys(2);
        account.generate_fallback_key();

        let mut bundle = public_device_key_bundle(&account, "device-verify-1");
        let encoded = serde_json::to_string(&bundle).expect("bundle should encode");
        assert!(super::verify_public_device_key_bundle(&encoded));

        bundle["fallbackKey"]["key"] =
            serde_json::json!("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");
        let tampered = serde_json::to_string(&bundle).expect("tampered bundle should encode");
        assert!(!super::verify_public_device_key_bundle(&tampered));

        let mut bundle = public_device_key_bundle(&account, "device-verify-1");
        bundle["identityKeys"]["curve25519"] =
            serde_json::json!("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");
        let tampered_identity =
            serde_json::to_string(&bundle).expect("tampered identity should encode");
        assert!(!super::verify_public_device_key_bundle(&tampered_identity));
    }

    #[test]
    fn unpublished_prekeys_replenish_after_previous_batch_is_published() {
        let mut account = Account::new();
        assert!(super::ensure_unpublished_prekeys(&mut account));
        let first_ids: std::collections::HashSet<_> = account
            .one_time_keys()
            .keys()
            .map(|id| id.to_base64())
            .collect();
        assert_eq!(first_ids.len(), 20);
        assert_eq!(account.fallback_key().len(), 1);

        account.mark_keys_as_published();
        assert!(account.one_time_keys().is_empty());
        assert!(account.fallback_key().is_empty());

        assert!(super::ensure_unpublished_prekeys(&mut account));
        let next_ids: std::collections::HashSet<_> = account
            .one_time_keys()
            .keys()
            .map(|id| id.to_base64())
            .collect();
        assert_eq!(next_ids.len(), 20);
        assert!(first_ids.is_disjoint(&next_ids));
        assert_eq!(account.fallback_key().len(), 1);
    }

    #[test]
    fn existing_unpublished_prekeys_are_not_regenerated() {
        let mut account = Account::new();
        account.generate_one_time_keys(7);
        account.generate_fallback_key();
        let before: std::collections::HashSet<_> = account
            .one_time_keys()
            .keys()
            .map(|id| id.to_base64())
            .collect();

        assert!(super::ensure_unpublished_prekeys(&mut account));
        let after: std::collections::HashSet<_> = account
            .one_time_keys()
            .keys()
            .map(|id| id.to_base64())
            .collect();
        assert!(before.is_subset(&after));
        assert_eq!(after.len(), 20);
    }

    #[test]
    fn olm_prekey_handshake_consumes_key_and_ratchets_both_directions() {
        let alice = Account::new();
        let mut bob = Account::new();
        bob.generate_one_time_keys(1);
        bob.generate_fallback_key();

        let bob_one_time_key = *bob
            .one_time_keys()
            .values()
            .next()
            .expect("Bob should have one unpublished one-time key");
        assert_eq!(bob.stored_one_time_key_count(), 1);

        let mut alice_session = alice
            .create_outbound_session(
                SessionConfig::version_1(),
                bob.curve25519_key(),
                bob_one_time_key,
            )
            .expect("Alice should create an outbound Olm session");

        bob.mark_keys_as_published();
        assert!(bob.one_time_keys().is_empty());
        assert_eq!(bob.stored_one_time_key_count(), 1);

        let first_plaintext = b"InChat native Olm handshake test";
        let first_message = alice_session
            .encrypt(first_plaintext)
            .expect("Alice should encrypt the first message");
        let pre_key_message = match first_message {
            OlmMessage::PreKey(message) => message,
            OlmMessage::Normal(_) => panic!("First Olm message must be a pre-key message"),
        };

        let inbound = bob
            .create_inbound_session(
                SessionConfig::version_1(),
                alice.curve25519_key(),
                &pre_key_message,
            )
            .expect("Bob should authenticate and decrypt the pre-key message");

        assert_eq!(inbound.plaintext, first_plaintext);
        assert_eq!(alice_session.session_id(), inbound.session.session_id());
        assert_eq!(bob.stored_one_time_key_count(), 0);

        let mut bob_session = inbound.session;
        let bob_reply = b"Olm reply received";
        let encrypted_reply = bob_session
            .encrypt(bob_reply)
            .expect("Bob should encrypt a reply");
        let decrypted_reply = alice_session
            .decrypt(&encrypted_reply)
            .expect("Alice should decrypt Bob's reply");
        assert_eq!(decrypted_reply, bob_reply);

        let saved_account = serde_json::to_vec(&bob.pickle())
            .expect("Bob's consumed account state should serialize");
        let restored_account = Account::from(
            serde_json::from_slice::<vodozemac::olm::AccountPickle>(&saved_account)
                .expect("Bob's consumed account state should deserialize"),
        );
        assert_eq!(restored_account.stored_one_time_key_count(), 0);

        let saved_session = serde_json::to_vec(&bob_session.pickle())
            .expect("Bob's ratchet state should serialize");
        let mut restored_session = Session::from_pickle(
            serde_json::from_slice(&saved_session).expect("Bob's ratchet state should deserialize"),
        );
        let next_reply = b"Ratchet state survived persistence";
        let encrypted_next_reply = restored_session
            .encrypt(next_reply)
            .expect("Restored session should continue encrypting");
        let decrypted_next_reply = alice_session
            .decrypt(&encrypted_next_reply)
            .expect("Alice should decrypt after Bob's session restore");
        assert_eq!(decrypted_next_reply, next_reply);
    }

    #[test]
    fn independent_accounts_have_distinct_device_identity_keys() {
        let first = Account::new();
        let second = Account::new();

        assert_ne!(first.identity_keys(), second.identity_keys());
    }
}


#[cfg(test)]
mod transfer_tests {
    use super::{
        decrypt_device_transfer, encrypt_device_transfer, rebind_transferred_device_state,
        DeviceCryptoState, DEVICE_TRANSFER_KEY_BYTES, DEVICE_TRANSFER_NONCE_BYTES,
    };
    use vodozemac::olm::{Account, SessionConfig};

    #[test]
    fn encrypted_transfer_rebinds_identity_and_preserves_sessions() {
        let mut source_account = Account::new();
        source_account.generate_one_time_keys(3);
        source_account.generate_fallback_key();
        let expected_identity = source_account.identity_keys();

        let mut peer = Account::new();
        peer.generate_one_time_keys(1);
        let peer_key = *peer.one_time_keys().values().next().unwrap();
        let session = source_account
            .create_outbound_session(
                SessionConfig::version_1(),
                peer.curve25519_key(),
                peer_key,
            )
            .expect("source session should be created");
        let session_id = session.session_id();

        let mut sessions = std::collections::BTreeMap::new();
        sessions.insert(session_id.clone(), session);
        let peer_identity_key = peer.curve25519_key().to_base64();
        let mut session_remote_identity_keys = std::collections::BTreeMap::new();
        session_remote_identity_keys.insert(session_id.clone(), peer_identity_key.clone());
        let state = DeviceCryptoState {
            account: source_account,
            sessions,
            session_remote_identity_keys,
            session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
                pending_group_decryptions: std::collections::BTreeMap::new(),
                pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
                retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };
        let source_id = "source-device";
        let target_id = "target-device";
        let transaction_id = "0123456789abcdef0123456789abcdef";
        let state_blob = super::encode_device_crypto_state(source_id, &state)
            .expect("source state should encode");
        let key = vec![0x42; DEVICE_TRANSFER_KEY_BYTES];
        let nonce = vec![0x24; DEVICE_TRANSFER_NONCE_BYTES];

        let encrypted = encrypt_device_transfer(
            state_blob.clone(),
            key.clone(),
            &nonce,
            source_id,
            target_id,
            transaction_id,
        )
        .expect("transfer should encrypt");
        assert!(!encrypted
            .windows(state_blob.len())
            .any(|part| part == state_blob.as_slice()));
        let plaintext = decrypt_device_transfer(
            encrypted,
            key.clone(),
            source_id,
            target_id,
            transaction_id,
        )
        .expect("transfer should authenticate and decrypt");
        let rebound = rebind_transferred_device_state(plaintext, source_id, target_id)
            .expect("state should rebind to destination ID");
        let restored = super::decode_device_crypto_state(rebound, target_id)
            .expect("destination state should decode");

        assert_eq!(restored.account.identity_keys(), expected_identity);
        assert_eq!(restored.sessions.len(), 1);
        assert!(restored.sessions.contains_key(&session_id));
        assert_eq!(
            restored.session_remote_identity_keys.get(&session_id),
            Some(&peer_identity_key),
        );
        assert_eq!(restored.account.one_time_keys().len(), 20);
        assert_eq!(restored.account.fallback_key().len(), 1);
    }

    #[test]
    fn encrypted_transfer_preserves_and_rebinds_outbound_megolm_session() {
        use crate::megolm::OutboundGroupSession;

        let sender_device_id = "source-device";
        let target_device_id = "target-device";
        let mut group_session = OutboundGroupSession::new();
        let session_id = group_session.session_id();
        let session_key = group_session.export_session_key();
        let mut recipient =
            crate::megolm::InboundGroupSession::from_session_key(&session_key)
                .unwrap();
        let message = group_session.encrypt(b"before transfer").unwrap();
        assert_eq!(
            recipient.decrypt(&message.ciphertext).unwrap().0,
            b"before transfer"
        );

        let mut outbound_group_sessions = std::collections::BTreeMap::new();
        outbound_group_sessions.insert(
            "group-1".to_owned(),
            super::StoredOutboundGroupSession {
                membership_epoch: 11,
                sender_user_id: "sender-user".to_owned(),
                sender_device_id: sender_device_id.to_owned(),
                target_roster_fingerprint: "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa".to_owned(),
                session: group_session,
            },
        );
        let state = DeviceCryptoState {
            account: Account::new(),
            sessions: std::collections::BTreeMap::new(),
                session_remote_identity_keys: std::collections::BTreeMap::new(),
                session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
                pending_group_decryptions: std::collections::BTreeMap::new(),
                pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions,
            retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };
        let transaction_id = "0123456789abcdef0123456789abcdef";
        let state_blob = super::encode_device_crypto_state(sender_device_id, &state).unwrap();
        let key = vec![0x42; DEVICE_TRANSFER_KEY_BYTES];
        let nonce = vec![0x24; DEVICE_TRANSFER_NONCE_BYTES];

        let envelope = encrypt_device_transfer(
            state_blob,
            key.clone(),
            &nonce,
            sender_device_id,
            target_device_id,
            transaction_id,
        )
        .unwrap();
        let plaintext = decrypt_device_transfer(
            envelope,
            key,
            sender_device_id,
            target_device_id,
            transaction_id,
        )
        .unwrap();
        let rebound =
            rebind_transferred_device_state(plaintext, sender_device_id, target_device_id)
                .expect("Megolm sender metadata should rebind with device identity");
        let mut restored =
            super::decode_device_crypto_state(rebound, target_device_id).unwrap();
        let stored = restored.outbound_group_sessions.get_mut("group-1").unwrap();

        assert_eq!(stored.membership_epoch, 11);
        assert_eq!(stored.sender_device_id, target_device_id);
        assert_eq!(stored.session.session_id(), session_id);
        let after = stored.session.encrypt(b"after transfer").unwrap();
        assert_eq!(
            recipient.decrypt(&after.ciphertext).unwrap().0,
            b"after transfer"
        );
    }

    #[test]
    fn transfer_authentication_rejects_wrong_key_ids_and_tampering() {
        let state = DeviceCryptoState {
            account: Account::new(),
            sessions: std::collections::BTreeMap::new(),
                session_remote_identity_keys: std::collections::BTreeMap::new(),
                session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
                pending_group_decryptions: std::collections::BTreeMap::new(),
                pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
                retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };
        let source_id = "source-device";
        let target_id = "target-device";
        let transaction_id = "fedcba9876543210fedcba9876543210";
        let state_blob = super::encode_device_crypto_state(source_id, &state).unwrap();
        let key = vec![0xA5; DEVICE_TRANSFER_KEY_BYTES];
        let nonce = vec![0x5A; DEVICE_TRANSFER_NONCE_BYTES];
        let encrypted = encrypt_device_transfer(
            state_blob,
            key.clone(),
            &nonce,
            source_id,
            target_id,
            transaction_id,
        )
        .unwrap();

        assert!(decrypt_device_transfer(
            encrypted.clone(),
            vec![0xA4; DEVICE_TRANSFER_KEY_BYTES],
            source_id,
            target_id,
            transaction_id,
        )
        .is_err());
        assert!(decrypt_device_transfer(
            encrypted.clone(),
            key.clone(),
            source_id,
            "attacker-device",
            transaction_id,
        )
        .is_err());
        assert!(decrypt_device_transfer(
            encrypted.clone(),
            key.clone(),
            source_id,
            target_id,
            "0123456789abcdef0123456789abcdef",
        )
        .is_err());

        let mut tampered = encrypted;
        let last = tampered.len() - 1;
        tampered[last] ^= 0x01;
        assert!(decrypt_device_transfer(
            tampered,
            key,
            source_id,
            target_id,
            transaction_id,
        )
        .is_err());
    }
}


// Isolated Megolm JNI surface. Callers must hold CryptoStateStore.withExclusiveAccess
// around every operation so a ratchet read-modify-write cannot race another caller.
// Membership authorization is deliberately enforced by the Android protocol layer,
// not inferred from these primitive parameters.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeEnsureOutboundMegolmSession<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    group_id: JString<'local>,
    membership_epoch: jni::sys::jlong,
    sender_user_id: JString<'local>,
    target_roster_fingerprint: JString<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let group_id: String = match env.get_string(&group_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let sender_user_id: String = match env.get_string(&sender_user_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let target_roster_fingerprint: String = match env.get_string(&target_roster_fingerprint) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    if membership_epoch <= 0 { return std::ptr::null_mut(); }
    let result = catch_unwind(AssertUnwindSafe(|| {
        let mut state = load_device_crypto_state(&mut env, &store, &device_id)?;
        let (session_id, created) = ensure_outbound_group_session(
            &mut state, &group_id, membership_epoch as u64, &sender_user_id, &device_id,
            &target_roster_fingerprint,
        )?;
        if created {
            let blob = encode_device_crypto_state(&device_id, &state)?;
            write_device_state(&mut env, &store, blob)?;
        }
        serde_json::to_string(&json!({
            "sessionId": session_id,
            "membershipEpoch": membership_epoch,
            "created": created
        })).map_err(|_| "Could not encode outbound Megolm session metadata")
    }));
    match result {
        Ok(Ok(mut value)) => {
            let output = env.new_string(&value);
            value.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}


/// Read an existing sender ratchet for recovery. Unlike ensure, this function
/// never creates or mutates a session when the saved ratchet is absent.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeGetExistingOutboundMegolmSession<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    group_id: JString<'local>,
    membership_epoch: jni::sys::jlong,
    sender_user_id: JString<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let group_id: String = match env.get_string(&group_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let sender_user_id: String = match env.get_string(&sender_user_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    if membership_epoch <= 0 { return std::ptr::null_mut(); }
    let result = catch_unwind(AssertUnwindSafe(|| {
        let state = load_device_crypto_state(&mut env, &store, &device_id)?;
        let (session_id, target_roster_fingerprint) = existing_outbound_group_session_metadata(
            &state, &group_id, membership_epoch as u64, &sender_user_id, &device_id
        )?;
        serde_json::to_string(&json!({
            "sessionId": session_id,
            "membershipEpoch": membership_epoch,
            "targetRosterFingerprint": target_roster_fingerprint,
            "created": false
        })).map_err(|_| "Could not encode existing outbound Megolm session metadata")
    }));
    match result {
        Ok(Ok(mut value)) => {
            let output = env.new_string(&value);
            value.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeGetExistingOutboundMegolmSessionById<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    group_id: JString<'local>,
    membership_epoch: jni::sys::jlong,
    sender_user_id: JString<'local>,
    expected_session_id: JString<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let group_id: String = match env.get_string(&group_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let sender_user_id: String = match env.get_string(&sender_user_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let expected_session_id: String = match env.get_string(&expected_session_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    if membership_epoch <= 0 { return std::ptr::null_mut(); }
    let result = catch_unwind(AssertUnwindSafe(|| {
        let state = load_device_crypto_state(&mut env, &store, &device_id)?;
        let session_id = existing_outbound_group_session_id_exact(
            &state, &group_id, membership_epoch as u64, &sender_user_id, &device_id,
            &expected_session_id,
        )?;
        serde_json::to_string(&json!({
            "sessionId": session_id,
            "membershipEpoch": membership_epoch,
            "created": false
        })).map_err(|_| "Could not encode exact existing outbound Megolm session metadata")
    }));
    match result {
        Ok(Ok(mut value)) => {
            let output = env.new_string(&value);
            value.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeExportOutboundMegolmSessionKey<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    group_id: JString<'local>,
    membership_epoch: jni::sys::jlong,
    sender_user_id: JString<'local>,
) -> jbyteArray {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let group_id: String = match env.get_string(&group_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let sender_user_id: String = match env.get_string(&sender_user_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    if membership_epoch <= 0 { return std::ptr::null_mut(); }
    let result = catch_unwind(AssertUnwindSafe(|| {
        let state = load_device_crypto_state(&mut env, &store, &device_id)?;
        export_outbound_group_session_key(
            &state, &group_id, membership_epoch as u64, &sender_user_id, &device_id
        )
    }));
    match result {
        Ok(Ok(mut key)) => {
            let output = env.byte_array_from_slice(&key);
            key.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeExportOutboundMegolmSessionKeyById<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    group_id: JString<'local>,
    membership_epoch: jni::sys::jlong,
    sender_user_id: JString<'local>,
    expected_session_id: JString<'local>,
) -> jbyteArray {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let group_id: String = match env.get_string(&group_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let sender_user_id: String = match env.get_string(&sender_user_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let expected_session_id: String = match env.get_string(&expected_session_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    if membership_epoch <= 0 { return std::ptr::null_mut(); }
    let result = catch_unwind(AssertUnwindSafe(|| {
        let state = load_device_crypto_state(&mut env, &store, &device_id)?;
        export_outbound_group_session_key_for_id(
            &state, &group_id, membership_epoch as u64, &sender_user_id, &device_id,
            &expected_session_id,
        )
    }));
    match result {
        Ok(Ok(mut key)) => {
            let output = env.byte_array_from_slice(&key);
            key.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeImportInboundMegolmSessionKey<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    group_id: JString<'local>,
    membership_epoch: jni::sys::jlong,
    sender_user_id: JString<'local>,
    sender_device_id: JString<'local>,
    expected_session_id: JString<'local>,
    session_key: JByteArray<'local>,
) -> jboolean {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return JNI_FALSE };
    let group_id: String = match env.get_string(&group_id) { Ok(v) => v.into(), Err(_) => return JNI_FALSE };
    let sender_user_id: String = match env.get_string(&sender_user_id) { Ok(v) => v.into(), Err(_) => return JNI_FALSE };
    let sender_device_id: String = match env.get_string(&sender_device_id) { Ok(v) => v.into(), Err(_) => return JNI_FALSE };
    let expected_session_id: String = match env.get_string(&expected_session_id) { Ok(v) => v.into(), Err(_) => return JNI_FALSE };
    if membership_epoch <= 0 { return JNI_FALSE; }
    let mut key = match read_transfer_array(&mut env, &session_key, None, 16, 1024) {
        Ok(v) => v,
        Err(_) => return JNI_FALSE,
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        let mut state = load_device_crypto_state(&mut env, &store, &device_id)?;
        let inserted = import_inbound_group_session(
            &mut state, &group_id, membership_epoch as u64, &sender_user_id,
            &sender_device_id, &expected_session_id, &key
        )?;
        if inserted {
            let blob = encode_device_crypto_state(&device_id, &state)?;
            write_device_state(&mut env, &store, blob)?;
        }
        Ok::<bool, &'static str>(inserted)
    }));
    key.zeroize();
    match result {
        Ok(Ok(_)) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeEncryptOutboundMegolmMessage<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    group_id: JString<'local>,
    membership_epoch: jni::sys::jlong,
    sender_user_id: JString<'local>,
    message_id: JString<'local>,
    sent_at_millis: jni::sys::jlong,
    plaintext: JString<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let group_id: String = match env.get_string(&group_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let sender_user_id: String = match env.get_string(&sender_user_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let message_id: String = match env.get_string(&message_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let mut plaintext: String = match env.get_string(&plaintext) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    if membership_epoch <= 0 || sent_at_millis < 0 {
        plaintext.zeroize();
        return std::ptr::null_mut();
    }
    let result = catch_unwind(AssertUnwindSafe(|| {
        let mut state = load_device_crypto_state(&mut env, &store, &device_id)?;
        prepare_outbound_megolm_message(
            &mut state,
            &sender_user_id,
            &group_id,
            membership_epoch as u64,
            &message_id,
            &sender_user_id,
            &device_id,
            sent_at_millis as u64,
            plaintext.as_bytes(),
        )?;
        let pending = state.pending_outbound_group_messages.get(&message_id)
            .ok_or("Staged outbound Megolm message disappeared before persistence")?;
        let output = pending_outbound_megolm_message_json(pending)?;
        let blob = encode_device_crypto_state(&device_id, &state)?;
        write_device_state(&mut env, &store, blob)?;
        Ok::<String, &'static str>(output)
    }));
    plaintext.zeroize();
    match result {
        Ok(Ok(mut value)) => {
            let output = env.new_string(&value);
            value.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        Ok(Err(error)) => env
            .new_string(format!("INCHAT_CRYPTO_ERROR:{error}"))
            .map(|value| value.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Err(_) => env
            .new_string("INCHAT_CRYPTO_ERROR:native panic while staging outbound Megolm message")
            .map(|value| value.into_raw())
            .unwrap_or(std::ptr::null_mut()),
    }
}

/// List staged sender messages that still need to be committed to the Olm outbox.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeListPendingOutboundMegolmMessageIds<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    match catch_unwind(AssertUnwindSafe(|| {
        let state = load_device_crypto_state(&mut env, &store, &device_id)?;
        let message_ids: Vec<&String> = state.pending_outbound_group_messages.keys().collect();
        serde_json::to_string(&message_ids)
            .map_err(|_| "Could not encode pending outbound Megolm message IDs")
    })) {
        Ok(Ok(mut value)) => {
            let output = env.new_string(&value);
            value.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}

/// Read a ciphertext that was already staged with the advanced sender ratchet.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeReadPendingOutboundMegolmMessage<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    message_id: JString<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let message_id: String = match env.get_string(&message_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    match catch_unwind(AssertUnwindSafe(|| {
        if !valid_user_id(&message_id) {
            return Err("Outbound Megolm message ID is invalid");
        }
        let state = load_device_crypto_state(&mut env, &store, &device_id)?;
        let pending = state.pending_outbound_group_messages.get(&message_id)
            .ok_or("No pending outbound Megolm message exists for this ID")?;
        pending_outbound_megolm_message_json(pending)
    })) {
        Ok(Ok(mut value)) => {
            let output = env.new_string(&value);
            value.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}

/// Clear a staged sender ciphertext only after every per-device envelope is
/// durable in the Room outbox. Repeated calls are safe.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeFinalizeOutboundMegolmMessage<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    message_id: JString<'local>,
) -> jboolean {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return JNI_FALSE };
    let message_id: String = match env.get_string(&message_id) { Ok(v) => v.into(), Err(_) => return JNI_FALSE };
    match catch_unwind(AssertUnwindSafe(|| {
        let mut state = load_device_crypto_state(&mut env, &store, &device_id)?;
        let removed = finalize_pending_outbound_megolm_message(&mut state, &message_id)?;
        if removed {
            let blob = encode_device_crypto_state(&device_id, &state)?;
            write_device_state(&mut env, &store, blob)?;
        }
        Ok::<bool, &'static str>(true)
    })) {
        Ok(Ok(_)) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}

/// Stage an authenticated group-message decrypt. The caller must first validate
/// the outer Olm envelope, SAS trust, membership snapshot and inner routing fields.
/// The native ratchet advance and plaintext stage are persisted atomically.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativePrepareInboundMegolmDecryption<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    receipt_id: JString<'local>,
    owner_user_id: JString<'local>,
    group_id: JString<'local>,
    membership_epoch: jni::sys::jlong,
    message_id: JString<'local>,
    sender_user_id: JString<'local>,
    sender_device_id: JString<'local>,
    session_id: JString<'local>,
    expected_message_index: jni::sys::jlong,
    sent_at_millis: jni::sys::jlong,
    received_at_millis: jni::sys::jlong,
    ciphertext: JByteArray<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let receipt_id: String = match env.get_string(&receipt_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let owner_user_id: String = match env.get_string(&owner_user_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let group_id: String = match env.get_string(&group_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let message_id: String = match env.get_string(&message_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let sender_user_id: String = match env.get_string(&sender_user_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let sender_device_id: String = match env.get_string(&sender_device_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let session_id: String = match env.get_string(&session_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    if membership_epoch <= 0 || expected_message_index < 0
        || expected_message_index > u32::MAX as jlong || sent_at_millis < 0
        || received_at_millis < 0 {
        return std::ptr::null_mut();
    }
    let mut wire = match read_transfer_array(
        &mut env,
        &ciphertext,
        None,
        1,
        crate::megolm::MAX_GROUP_CIPHERTEXT_BYTES,
    ) {
        Ok(value) => value,
        Err(_) => return std::ptr::null_mut(),
    };
    let result = catch_unwind(AssertUnwindSafe(|| {
        let mut state = load_device_crypto_state(&mut env, &store, &device_id)?;
        prepare_inbound_megolm_decryption(
            &mut state,
            &receipt_id,
            &owner_user_id,
            &group_id,
            membership_epoch as u64,
            &message_id,
            &sender_user_id,
            &sender_device_id,
            &session_id,
            expected_message_index as u32,
            sent_at_millis as u64,
            received_at_millis as u64,
            &wire,
        )?;
        let pending = state.pending_group_decryptions.get(&receipt_id)
            .ok_or("Staged Megolm decryption disappeared before persistence")?;
        let output = pending_megolm_decryption_json(&receipt_id, pending)?;
        let blob = encode_device_crypto_state(&device_id, &state)?;
        write_device_state(&mut env, &store, blob)?;
        Ok::<String, &'static str>(output)
    }));
    wire.zeroize();
    match result {
        Ok(Ok(mut value)) => {
            let output = env.new_string(&value);
            value.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        Ok(Err(error)) => env
            .new_string(format!("INCHAT_CRYPTO_ERROR:{error}"))
            .map(|value| value.into_raw())
            .unwrap_or(std::ptr::null_mut()),
        Err(_) => env
            .new_string("INCHAT_CRYPTO_ERROR:native panic while staging Megolm decryption")
            .map(|value| value.into_raw())
            .unwrap_or(std::ptr::null_mut()),
    }
}

/// Return all staged receipt IDs so Kotlin can recover the Room-commit crash window.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeListPendingMegolmDecryptionReceipts<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    match catch_unwind(AssertUnwindSafe(|| {
        let state = load_device_crypto_state(&mut env, &store, &device_id)?;
        let receipt_ids: Vec<&String> = state.pending_group_decryptions.keys().collect();
        serde_json::to_string(&receipt_ids)
            .map_err(|_| "Could not encode pending Megolm receipt IDs")
    })) {
        Ok(Ok(mut value)) => {
            let output = env.new_string(&value);
            value.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}

/// Read one already-staged group plaintext for idempotent Room recovery.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeReadPendingMegolmDecryption<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    receipt_id: JString<'local>,
) -> jstring {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    let receipt_id: String = match env.get_string(&receipt_id) { Ok(v) => v.into(), Err(_) => return std::ptr::null_mut() };
    match catch_unwind(AssertUnwindSafe(|| {
        if !valid_receipt_id(&receipt_id) {
            return Err("Inbound Megolm receipt ID must be a SHA-256 hex digest");
        }
        let state = load_device_crypto_state(&mut env, &store, &device_id)?;
        let pending = state.pending_group_decryptions.get(&receipt_id)
            .ok_or("No pending Megolm decryption exists for this receipt")?;
        pending_megolm_decryption_json(&receipt_id, pending)
    })) {
        Ok(Ok(mut value)) => {
            let output = env.new_string(&value);
            value.zeroize();
            output.map(|v| v.into_raw()).unwrap_or(std::ptr::null_mut())
        }
        _ => std::ptr::null_mut(),
    }
}

/// Clear a native staged plaintext only after the matching Room message and
/// replay record have committed. Repeated calls are intentionally idempotent.
#[unsafe(no_mangle)]
pub extern "system" fn Java_com_example_inchat_crypto_NativeCryptoBridge_nativeFinalizeInboundMegolmDecryption<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    store: JObject<'local>,
    device_id: JString<'local>,
    receipt_id: JString<'local>,
) -> jboolean {
    let device_id: String = match env.get_string(&device_id) { Ok(v) => v.into(), Err(_) => return JNI_FALSE };
    let receipt_id: String = match env.get_string(&receipt_id) { Ok(v) => v.into(), Err(_) => return JNI_FALSE };
    match catch_unwind(AssertUnwindSafe(|| {
        let mut state = load_device_crypto_state(&mut env, &store, &device_id)?;
        let removed = finalize_pending_megolm_decryption(&mut state, &receipt_id)?;
        if removed {
            let blob = encode_device_crypto_state(&device_id, &state)?;
            write_device_state(&mut env, &store, blob)?;
        }
        Ok::<bool, &'static str>(true)
    })) {
        Ok(Ok(_)) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}


#[cfg(test)]
mod pending_megolm_receive_tests {
    use super::{
        decode_device_crypto_state, encode_device_crypto_state, finalize_pending_megolm_decryption,
        import_inbound_group_session, inbound_group_session_key, prepare_inbound_megolm_decryption,
        DeviceCryptoState,
    };
    use crate::megolm::OutboundGroupSession;
    use vodozemac::olm::Account;
    use zeroize::Zeroize;

    fn receiver_state(
        sender: &OutboundGroupSession,
    ) -> (DeviceCryptoState, String) {
        let session_id = sender.session_id();
        let mut state = DeviceCryptoState {
            account: Account::new(),
            sessions: std::collections::BTreeMap::new(),
                session_remote_identity_keys: std::collections::BTreeMap::new(),
                session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
            pending_group_decryptions: std::collections::BTreeMap::new(),
            pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions: std::collections::BTreeMap::new(),
                retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        };
        let key = sender.export_session_key();
        import_inbound_group_session(
            &mut state,
            "group-1",
            7,
            "sender-user",
            "sender-device",
            &session_id,
            &key,
        )
        .unwrap();
        let mut key = key;
        key.zeroize();
        (state, session_id)
    }

    #[test]
    fn megolm_ratchet_and_plaintext_are_staged_atomically_and_recovered_after_restart() {
        let mut sender = OutboundGroupSession::new();
        // Capture the session key before the sender advances to message index 0.
        let (mut state, session_id) = receiver_state(&sender);
        let encrypted = sender.encrypt(b"staged group plaintext").unwrap();
        let receipt_id = "a".repeat(64);

        prepare_inbound_megolm_decryption(
            &mut state,
            &receipt_id,
            "local-user",
            "group-1",
            7,
            "message-1",
            "sender-user",
            "sender-device",
            &session_id,
            encrypted.message_index,
            1_700_000_000_000,
            1_700_000_000_100,
            &encrypted.ciphertext,
        )
        .unwrap();

        assert_eq!(state.pending_group_decryptions.len(), 1);
        assert_eq!(
            state.pending_group_decryptions[&receipt_id].plaintext,
            b"staged group plaintext"
        );

        let persisted = encode_device_crypto_state("local-device", &state).unwrap();
        let mut restored = decode_device_crypto_state(persisted, "local-device")
            .expect("native encrypted state snapshot restores");
        let pending = restored.pending_group_decryptions.get(&receipt_id).unwrap();
        assert_eq!(pending.group_id, "group-1");
        assert_eq!(pending.membership_epoch, 7);
        assert_eq!(pending.message_id, "message-1");
        assert_eq!(pending.sender_user_id, "sender-user");
        assert_eq!(pending.sender_device_id, "sender-device");
        assert_eq!(pending.session_id, session_id);
        assert_eq!(pending.message_index, encrypted.message_index);
        assert_eq!(pending.sent_at_millis, 1_700_000_000_000);
        assert_eq!(pending.received_at_millis, 1_700_000_000_100);
        assert_eq!(pending.ciphertext, encrypted.ciphertext);

        // Retrying the same durable receipt returns the staged result and does
        // not re-run Megolm decrypt or advance the inbound ratchet a second time.
        prepare_inbound_megolm_decryption(
            &mut restored,
            &receipt_id,
            "local-user",
            "group-1",
            7,
            "message-1",
            "sender-user",
            "sender-device",
            &session_id,
            encrypted.message_index,
            1_700_000_000_000,
            1_700_000_000_100,
            &encrypted.ciphertext,
        )
        .unwrap();
        assert_eq!(restored.pending_group_decryptions.len(), 1);

        assert!(finalize_pending_megolm_decryption(&mut restored, &receipt_id).unwrap());
        assert!(!finalize_pending_megolm_decryption(&mut restored, &receipt_id).unwrap());
        assert!(restored.pending_group_decryptions.is_empty());
    }

    #[test]
    fn pending_megolm_receipt_rejects_conflicting_reuse_and_duplicate_index() {
        let mut sender = OutboundGroupSession::new();
        let (mut state, session_id) = receiver_state(&sender);
        let encrypted = sender.encrypt(b"one valid message").unwrap();
        let first_receipt = "b".repeat(64);

        prepare_inbound_megolm_decryption(
            &mut state,
            &first_receipt,
            "local-user",
            "group-1",
            7,
            "message-1",
            "sender-user",
            "sender-device",
            &session_id,
            encrypted.message_index,
            100,
            200,
            &encrypted.ciphertext,
        )
        .unwrap();

        assert!(prepare_inbound_megolm_decryption(
            &mut state,
            &first_receipt,
            "local-user",
            "group-1",
            7,
            "different-message",
            "sender-user",
            "sender-device",
            &session_id,
            encrypted.message_index,
            100,
            200,
            &encrypted.ciphertext,
        )
        .is_err());

        assert!(prepare_inbound_megolm_decryption(
            &mut state,
            &"c".repeat(64),
            "local-user",
            "group-1",
            7,
            "message-1",
            "sender-user",
            "sender-device",
            &session_id,
            encrypted.message_index,
            100,
            200,
            &encrypted.ciphertext,
        )
        .is_err());
        assert_eq!(state.pending_group_decryptions.len(), 1);
    }

    #[test]
    fn mismatched_authenticated_message_index_is_not_persisted() {
        let mut sender = OutboundGroupSession::new();
        let (mut state, session_id) = receiver_state(&sender);
        let encrypted = sender.encrypt(b"message index binding").unwrap();
        let receipt_id = "d".repeat(64);
        let mut snapshot = encode_device_crypto_state("local-device", &state).unwrap();

        assert!(prepare_inbound_megolm_decryption(
            &mut state,
            &receipt_id,
            "local-user",
            "group-1",
            7,
            "message-1",
            "sender-user",
            "sender-device",
            &session_id,
            encrypted.message_index + 1,
            100,
            200,
            &encrypted.ciphertext,
        )
        .is_err());

        // A failed metadata check is never saved. The stored snapshot remains
        // usable and can successfully stage the correct authenticated index.
        let mut state = decode_device_crypto_state(snapshot, "local-device").unwrap();
        prepare_inbound_megolm_decryption(
            &mut state,
            &receipt_id,
            "local-user",
            "group-1",
            7,
            "message-1",
            "sender-user",
            "sender-device",
            &session_id,
            encrypted.message_index,
            100,
            200,
            &encrypted.ciphertext,
        )
        .unwrap();
        assert_eq!(state.pending_group_decryptions.len(), 1);
    }
}



#[cfg(test)]
mod pending_outbound_megolm_tests {
    use super::{
        decode_device_crypto_state, encode_device_crypto_state,
        finalize_pending_outbound_megolm_message, prepare_outbound_megolm_message,
        DeviceCryptoState, StoredOutboundGroupSession,
    };
    use crate::megolm::OutboundGroupSession;
    use vodozemac::olm::Account;

    fn sender_state() -> DeviceCryptoState {
        let session = OutboundGroupSession::new();
        let mut outbound_group_sessions = std::collections::BTreeMap::new();
        outbound_group_sessions.insert(
            "group-1".to_owned(),
            StoredOutboundGroupSession {
                membership_epoch: 7,
                sender_user_id: "alice".to_owned(),
                sender_device_id: "local-device".to_owned(),
                target_roster_fingerprint: "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa".to_owned(),
                session,
            },
        );
        DeviceCryptoState {
            account: Account::new(),
            sessions: std::collections::BTreeMap::new(),
                session_remote_identity_keys: std::collections::BTreeMap::new(),
                session_relay_routes: std::collections::BTreeMap::new(),
            pending_decryptions: std::collections::BTreeMap::new(),
            pending_group_decryptions: std::collections::BTreeMap::new(),
            pending_outbound_group_messages: std::collections::BTreeMap::new(),
            outbound_group_sessions,
            retired_outbound_group_sessions: std::collections::BTreeMap::new(),
            inbound_group_sessions: std::collections::BTreeMap::new(),
        }
    }

    fn encrypt(
        state: &mut DeviceCryptoState,
        message_id: &str,
        plaintext: &[u8],
        sent_at_millis: u64,
    ) -> crate::megolm::EncryptedGroupMessage {
        prepare_outbound_megolm_message(
            state,
            "alice",
            "group-1",
            7,
            message_id,
            "alice",
            "local-device",
            sent_at_millis,
            plaintext,
        )
        .unwrap()
    }

    #[test]
    fn retries_reuse_exact_ciphertext_and_do_not_advance_sender_ratchet_twice() {
        let mut state = sender_state();
        let first = encrypt(&mut state, "message-1", b"same plaintext", 1234);
        let next_index = state.outbound_group_sessions["group-1"].session.message_index();
        let retried = encrypt(&mut state, "message-1", b"same plaintext", 1234);

        assert_eq!(first, retried);
        assert_eq!(state.outbound_group_sessions["group-1"].session.message_index(), next_index);
        assert_eq!(state.pending_outbound_group_messages.len(), 1);
    }

    #[test]
    fn staged_ciphertext_survives_device_state_restart_and_finalizes_idempotently() {
        let mut state = sender_state();
        let expected = encrypt(&mut state, "message-2", b"recover after crash", 5678);
        let encoded = encode_device_crypto_state("local-device", &state).unwrap();
        let mut restored = decode_device_crypto_state(encoded, "local-device").unwrap();

        let recovered = encrypt(&mut restored, "message-2", b"recover after crash", 5678);
        assert_eq!(recovered, expected);

        let pending = restored.pending_outbound_group_messages.get("message-2").unwrap();
        assert_eq!(pending.owner_user_id, "alice");
        assert_eq!(pending.group_id, "group-1");
        assert_eq!(pending.membership_epoch, 7);
        assert_eq!(pending.sender_device_id, "local-device");
        assert_eq!(pending.sent_at_millis, 5678);
        assert_eq!(pending.ciphertext, expected.ciphertext);

        assert!(finalize_pending_outbound_megolm_message(&mut restored, "message-2").unwrap());
        assert!(!finalize_pending_outbound_megolm_message(&mut restored, "message-2").unwrap());
        assert!(restored.pending_outbound_group_messages.is_empty());
    }

    #[test]
    fn staged_message_id_cannot_be_reused_with_different_plaintext_or_routing() {
        let mut state = sender_state();
        let expected = encrypt(&mut state, "message-3", b"original text", 42);

        assert!(prepare_outbound_megolm_message(
            &mut state,
            "alice",
            "group-1",
            7,
            "message-3",
            "alice",
            "local-device",
            42,
            b"modified text",
        )
        .is_err());
        assert!(prepare_outbound_megolm_message(
            &mut state,
            "alice",
            "group-1",
            8,
            "message-3",
            "alice",
            "local-device",
            42,
            b"original text",
        )
        .is_err());
        assert_eq!(
            state.pending_outbound_group_messages["message-3"].ciphertext,
            expected.ciphertext
        );
        assert_eq!(state.pending_outbound_group_messages.len(), 1);
    }

    #[test]
    fn invalid_outbound_metadata_is_rejected_before_sender_ratchet_advances() {
        let mut state = sender_state();
        assert!(prepare_outbound_megolm_message(
            &mut state,
            "alice",
            "group-1",
            0,
            "message-4",
            "alice",
            "local-device",
            42,
            b"message",
        )
        .is_err());
        assert!(prepare_outbound_megolm_message(
            &mut state,
            "mallory",
            "group-1",
            7,
            "message-4",
            "alice",
            "local-device",
            42,
            b"message",
        )
        .is_err());
        assert_eq!(state.outbound_group_sessions["group-1"].session.message_index(), 0);
        assert!(state.pending_outbound_group_messages.is_empty());
    }
}

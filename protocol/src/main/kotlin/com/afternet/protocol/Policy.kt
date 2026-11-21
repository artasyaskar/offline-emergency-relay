package com.afternet.protocol

/** Reasons a receiver refuses data. Sent in NACK bodies as the uppercase name. */
enum class NackReason {
    VERSION_UNSUPPORTED,
    INVALID_DIGEST,
    INVALID_SCHEMA,
    EXPIRED,
    TOO_LARGE,
    STORAGE_FAILED,
    /** The same messageId arrived with different immutable fields. Never merged. */
    CONFLICTING_DUPLICATE,
    /** The attached senderPublicKey or signature failed ECDSA P-256 verification. */
    INVALID_SIGNATURE,
}

/** Validation rules a receiver applies before it stores a message. */
object MessagePolicy {
    private val UUID_PATTERN = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

    /** Current user-facing emergency categories. */
    val PRODUCT_CATEGORIES: Set<String> = setOf(
        "MEDICAL",
        "FIRE",
        "RESCUE",
        "FLOOD",
        "VIOLENCE",
        "INFRASTRUCTURE",
        "OTHER",
    )

    /** Earlier v1 draft categories retained for backward compatibility with stored records and older builds. */
    val LEGACY_CATEGORIES: Set<String> = setOf("STRUCTURAL", "SECURITY", "UTILITIES")

    val CATEGORIES: Set<String> = PRODUCT_CATEGORIES + LEGACY_CATEGORIES

    const val MAX_AFFECTED_PEOPLE: Int = 100_000

    /** True when [value] is a lowercase 8-4-4-4-12 UUID, as required for message and device IDs. */
    fun isValidUuid(value: String): Boolean = UUID_PATTERN.matches(value)

    /**
     * SHA-256 (lowercase hex) over the immutable report fields only: messageId, originDeviceId, createdAtMs,
     * expiresAtMs, category, priority, content, location, protocolVersion (plus optional affectedPeople and
     * location.capturedAtMs when non-null). Relay budgets are excluded, so every copy of one report has the
     * same digest. When optional v1.1 fields are null, the canonical text matches the original v1 format byte-for-byte.
     */
    fun immutableDigest(body: EmergencyBody): String {
        val location = body.location?.let {
            String.format(java.util.Locale.ROOT, "%.7f|%.7f|%s", it.lat, it.lon, it.accuracyM?.let { a -> String.format(java.util.Locale.ROOT, "%.2f", a) } ?: "-")
        } ?: "-"
        val fields = mutableListOf(
            body.messageId,
            body.originDeviceId,
            body.createdAtMs.toString(),
            body.expiresAtMs.toString(),
            body.category,
            body.priority.toString(),
            body.content,
            location,
            body.protocolVersion.toString(),
        )
        if (body.affectedPeople != null || body.location?.capturedAtMs != null) {
            fields += "affectedPeople=${body.affectedPeople ?: "-"}"
            fields += "locationCapturedAtMs=${body.location?.capturedAtMs ?: "-"}"
        }
        val canonical = fields.joinToString("\n")
        return Envelope.digest(canonical.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    /** Returns null when the message may be stored at [nowMs], otherwise the reason to refuse it. */
    fun validate(message: EmergencyBody, nowMs: Long): NackReason? {
        if (message.protocolVersion !in AfternetProtocol.SUPPORTED_VERSIONS) return NackReason.VERSION_UNSUPPORTED
        if (!UUID_PATTERN.matches(message.messageId)) return NackReason.INVALID_SCHEMA
        if (!UUID_PATTERN.matches(message.originDeviceId)) return NackReason.INVALID_SCHEMA
        if (message.category !in CATEGORIES) return NackReason.INVALID_SCHEMA
        if (message.priority !in 1..5) return NackReason.INVALID_SCHEMA
        if (message.content.isBlank()) return NackReason.INVALID_SCHEMA
        if (message.content.toByteArray(Charsets.UTF_8).size > AfternetProtocol.MAX_CONTENT_BYTES) {
            return NackReason.TOO_LARGE
        }
        message.affectedPeople?.let { count ->
            if (count !in 1..MAX_AFFECTED_PEOPLE) return NackReason.INVALID_SCHEMA
        }
        if (message.hopsRemaining !in 0..AfternetProtocol.MAX_HOPS) return NackReason.INVALID_SCHEMA
        if (message.replicationRemaining !in 0..AfternetProtocol.MAX_REPLICATION) return NackReason.INVALID_SCHEMA

        val ttl = message.expiresAtMs - message.createdAtMs
        if (ttl <= 0 || ttl > AfternetProtocol.MAX_TTL_MS) return NackReason.INVALID_SCHEMA
        if (message.createdAtMs > nowMs + AfternetProtocol.MAX_CLOCK_SKEW_MS) return NackReason.INVALID_SCHEMA

        message.location?.let { location ->
            if (location.lat !in -90.0..90.0 || location.lon !in -180.0..180.0) return NackReason.INVALID_SCHEMA
            location.capturedAtMs?.let { ts ->
                if (ts <= 0L || ts > nowMs + AfternetProtocol.MAX_CLOCK_SKEW_MS) return NackReason.INVALID_SCHEMA
            }
        }
        if (message.expiresAtMs <= nowMs) return NackReason.EXPIRED
        val hasKey = !message.senderPublicKey.isNullOrBlank()
        val hasSig = !message.signature.isNullOrBlank()
        if (hasKey != hasSig) return NackReason.INVALID_SIGNATURE
        if (hasKey && hasSig) {
            if (!isCryptographicallySigned(message)) return NackReason.INVALID_SIGNATURE
        }
        return null
    }

    /** True only when both [EmergencyBody.senderPublicKey] and [EmergencyBody.signature] verify over [immutableDigest]. */
    fun isCryptographicallySigned(message: EmergencyBody): Boolean {
        val pub = message.senderPublicKey?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        val sig = message.signature?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return MessageCrypto.verifySignature(pub, immutableDigest(message), sig)
    }
}

/** Version negotiation: the highest version both sides support, or null when none is shared. */
object Negotiation {
    fun selectVersion(localVersions: List<Int>, remoteVersions: List<Int>): Int? =
        localVersions.filter { it in remoteVersions }.maxOrNull()
}

package com.afternet.protocol

/**
 * Delivery states as seen by one device for one message. These states never imply rescue.
 * Only ACKNOWLEDGED_BY_RESPONDER means an authorized responder took the report.
 */
enum class DeliveryState {
    /** Committed to this device's storage. Nothing is confirmed beyond this device. */
    SAVED_LOCALLY,

    /** Stored and eligible for transfer. No peer has acknowledged it yet. */
    QUEUED,

    /** A peer returned STORED for a copy this device sent. The peer stored it. */
    RECEIVED_BY_PEER,

    /** This device relayed a message it did not originate, and a peer stored the copy. */
    FORWARDED,

    /** A gateway device returned STORED. It reached a gateway, not a responder. */
    RECEIVED_BY_GATEWAY,

    /** An authorized responder confirmed the report. Requires responder authentication, not yet built. */
    ACKNOWLEDGED_BY_RESPONDER,

    /** The expiry time passed. The message is no longer forwarded. */
    EXPIRED,

    /** Local validation or storage failed for this message. */
    FAILED,
}

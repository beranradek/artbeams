package org.xbery.artbeams.mcp.oauth

import org.springframework.security.crypto.codec.Hex
import java.security.MessageDigest

/**
 * Codes and tokens are random values with 768 bits, so a plain SHA-256 is enough. A slow hash is only for passwords.
 * @author Radek Beran
 */
internal object TokenHashes {
    // Reason: a value read from the database is only a hash. The prefix marks it, so that it is not hashed again when it is saved.
    private const val STORED_PREFIX = "sha256:"

    fun hash(token: String): String = String(Hex.encode(MessageDigest.getInstance("SHA-256").digest(token.toByteArray())))

    /** Placeholder of a token whose value is not known. It is never accepted as a token, because each received value is hashed. */
    fun placeholder(hash: String): String = STORED_PREFIX + hash

    fun hashOf(tokenOrPlaceholder: String): String =
        if (tokenOrPlaceholder.startsWith(STORED_PREFIX)) tokenOrPlaceholder.removePrefix(STORED_PREFIX) else hash(tokenOrPlaceholder)
}

package org.xbery.artbeams.mcp.server

import com.github.benmanes.caffeine.cache.Caffeine
import org.springframework.security.crypto.keygen.Base64StringKeyGenerator
import org.springframework.stereotype.Component
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import java.time.Duration
import java.util.Base64

/** File that an agent will send. */
class PendingUpload(
    /** Access of the agent that asked for the upload. */
    val accessId: String,
    val arguments: Map<String, Any?>
)

/**
 * Uploads that agents announced by the tool `media_upload`. The file is then sent by an ordinary HTTP request with a token.
 *
 * Reason: a language model writes the arguments of a tool character by character, so it cannot send a usual picture in them.
 * The token is valid once, for one file name and a short time, and only while the access of the agent is valid.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class PendingUploads {
    private val keyGenerator = Base64StringKeyGenerator(Base64.getUrlEncoder().withoutPadding(), TOKEN_BYTES)
    private val uploads = Caffeine
        .newBuilder()
        .maximumSize(MAX_UPLOADS)
        .expireAfterWrite(VALIDITY)
        .build<String, PendingUpload>()

    /** @return token for the upload */
    fun add(upload: PendingUpload): String = keyGenerator.generateKey().also { uploads.put(it, upload) }

    /** Returns the upload only once. */
    fun take(token: String): PendingUpload? = uploads.asMap().remove(token)

    companion object {
        val VALIDITY: Duration = Duration.ofMinutes(10)
        private const val MAX_UPLOADS = 1000L
        private const val TOKEN_BYTES = 32
    }
}

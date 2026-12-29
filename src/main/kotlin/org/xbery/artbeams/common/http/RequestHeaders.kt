package org.xbery.artbeams.common.http

import org.springframework.http.HttpHeaders
import jakarta.servlet.http.HttpServletRequest

/** Size of the "user_agent" columns in the database. */
private const val USER_AGENT_MAX_CHARS = 200

/** Identification of the client to be stored: null when the client does not send it, shortened to the size of the database column. */
fun HttpServletRequest.storedUserAgent(): String? = getHeader(HttpHeaders.USER_AGENT)?.take(USER_AGENT_MAX_CHARS)

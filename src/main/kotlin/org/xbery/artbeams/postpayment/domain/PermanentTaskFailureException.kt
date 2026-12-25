package org.xbery.artbeams.postpayment.domain

/** Failure that another attempt cannot fix. The message must not contain personal data. */
class PermanentTaskFailureException(
    message: String
) : RuntimeException(message)

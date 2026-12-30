package org.xbery.artbeams.salespages.service

/**
 * Result of the confirmation of an address for the message about the release.
 * @author Radek Beran
 */
enum class ReleaseNotificationResult {
    DONE,

    /** The link is wrong or too old. */
    INVALID,

    /** The mailing service cannot send e-mails to the address, no consent is recorded. */
    REFUSED
}

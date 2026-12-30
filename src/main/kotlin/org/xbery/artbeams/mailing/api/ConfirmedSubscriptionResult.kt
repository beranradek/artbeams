package org.xbery.artbeams.mailing.api

/**
 * Result of a subscription with a confirmed consent.
 * @author Radek Beran
 */
enum class ConfirmedSubscriptionResult {
    SUBSCRIBED,

    /** The person unsubscribed before and is active again. */
    RESUBSCRIBED,

    /** The address cannot get e-mails: they were not delivered, or somebody marked them as spam. */
    REFUSED
}

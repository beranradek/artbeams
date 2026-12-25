package org.xbery.artbeams.common

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.slf4j.LoggerFactory
import kotlin.reflect.KClass

/** Returns errors that the class logged during the action. */
fun captureErrors(loggerOf: KClass<*>, action: () -> Unit): List<ILoggingEvent> {
    val appender = ListAppender<ILoggingEvent>().apply { start() }
    val logger = LoggerFactory.getLogger(loggerOf.java) as Logger
    logger.addAppender(appender)
    try {
        action()
    } finally {
        logger.detachAppender(appender)
    }
    return appender.list.filter { it.level == Level.ERROR }
}

package org.xbery.artbeams.config

import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler
import org.xbery.artbeams.common.tasks.service.BackgroundTaskErrors
import java.lang.reflect.Method

/**
 * @author Radek Beran
 */
open class AsyncExceptionHandler : AsyncUncaughtExceptionHandler {
    private val logger: Logger = LoggerFactory.getLogger(this::class.java)

    override fun handleUncaughtException(ex: Throwable, method: Method, vararg params: Any?) {
        // Reason: parameters can contain personal data, e.g. a comment or an order with the customer.
        logger.error("Error in async method ${method.declaringClass.simpleName}.${method.name}: ${BackgroundTaskErrors.stackTrace(ex)}")
    }
}

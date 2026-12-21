package org.xbery.artbeams.payments.comgate.api

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.xbery.artbeams.payments.comgate.config.ComgateConfig
import org.xbery.artbeams.payments.comgate.config.ComgateCredentials
import org.xbery.artbeams.payments.domain.PaymentProvider
import org.xbery.artbeams.payments.gateway.PaymentGatewayException
import org.xbery.artbeams.payments.gateway.PaymentGatewayTimeoutException
import tools.jackson.databind.ObjectMapper
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException

/**
 * HTTP client of Comgate REST API v2.0 (JSON). Authentication by "Authorization: Basic base64(merchant:secret)" header.
 * Neither the Authorization header nor request/response bodies are logged (they contain the secret or personal data).
 *
 * Docs: https://apidoc.comgate.cz/en/api/rest/ , security: https://apidoc.comgate.cz/en/zabezpeceni
 *
 * @author Radek Beran
 */
@Component
class ComgateApiClient(
    private val config: ComgateConfig,
    private val objectMapper: ObjectMapper
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    // Reason: dedicated client with a short connect timeout and without following redirects
    // (an API redirect is unexpected and the Authorization header must not be sent elsewhere).
    private val httpClient: HttpClient by lazy {
        HttpClient
            .newBuilder()
            .connectTimeout(config.connectTimeout())
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()
    }

    /**
     * Creates a payment in the background ("create" method), `POST /v2.0/payment.json`.
     * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-create
     * @return response with code 0, transId and redirect URL
     * @throws ComgateApiException for a non-zero code or HTTP error, [PaymentGatewayTimeoutException] for a timeout
     */
    fun createPayment(request: ComgateCreatePaymentRequest): ComgateCreatePaymentResponse {
        val response = send(
            operation = "create",
            method = "POST",
            path = "/v2.0/payment.json",
            body = request,
            responseType = ComgateCreatePaymentResponse::class.java
        )
        requireOkCode("create", response.code, response.message)
        if (response.transId.isNullOrBlank() || response.redirect.isNullOrBlank()) {
            throw ComgateApiException(0, 200, "Comgate create returned code 0 without transId or redirect", retryable = false)
        }
        logger.info("Comgate payment created: refId=${request.refId}, transId=${response.transId}, test=${request.test}")
        return response
    }

    /**
     * Gets the payment status in the background ("status" method), `GET /v2.0/payment/transId/{transId}.json`.
     * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-status
     * @return response with code 0 and payment fields
     */
    fun getStatus(transId: String): ComgatePaymentStatusResponse {
        val response = send(
            operation = "status",
            method = "GET",
            path = "/v2.0/payment/transId/${requireValidTransId(transId)}.json",
            body = null,
            responseType = ComgatePaymentStatusResponse::class.java
        )
        requireOkCode("status", response.code, response.message)
        logger.info("Comgate payment status: transId=$transId, status=${response.status}, refId=${response.refId}")
        return response
    }

    /**
     * Refunds a paid payment ("refund" method), `POST /v2.0/refund.json`.
     * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-refund
     */
    fun refund(request: ComgateRefundRequest): ComgateResultResponse {
        requireValidTransId(request.transId)
        val response = send(
            operation = "refund",
            method = "POST",
            path = "/v2.0/refund.json",
            body = request,
            responseType = ComgateResultResponse::class.java
        )
        requireOkCode("refund", response.code, response.message)
        logger.info("Comgate refund accepted: transId=${request.transId}, amount=${request.amount}, test=${request.test}")
        return response
    }

    /**
     * Cancels a payment in PENDING status ("cancel" method), `DELETE /v2.0/payment/transId/{transId}.json`.
     * Docs: https://apidoc.comgate.cz/en/api/rest/#operation/v2-0-cancel
     */
    fun cancel(transId: String): ComgateResultResponse {
        val response = send(
            operation = "cancel",
            method = "DELETE",
            path = "/v2.0/payment/transId/${requireValidTransId(transId)}.json",
            body = null,
            responseType = ComgateResultResponse::class.java
        )
        requireOkCode("cancel", response.code, response.message)
        logger.info("Comgate payment cancelled: transId=$transId")
        return response
    }

    private fun <T : Any> send(
        operation: String,
        method: String,
        path: String,
        body: Any?,
        responseType: Class<T>
    ): T {
        val credentials = requireCredentials()
        val bodyPublisher = if (body != null) {
            HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body))
        } else {
            HttpRequest.BodyPublishers.noBody()
        }
        val request = HttpRequest
            .newBuilder()
            .uri(URI.create(config.apiBaseUrl() + path))
            .timeout(config.requestTimeout())
            .header("Authorization", credentials.basicAuthorizationHeader())
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .method(method, bodyPublisher)
            .build()

        val response = try {
            httpClient.send(request, HttpResponse.BodyHandlers.ofString())
        } catch (e: HttpTimeoutException) {
            throw PaymentGatewayTimeoutException(PaymentProvider.COMGATE, "Comgate $operation timed out", e)
        } catch (e: IOException) {
            throw PaymentGatewayTimeoutException(PaymentProvider.COMGATE, "Comgate $operation connection failed: ${e.javaClass.simpleName}", e)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw PaymentGatewayTimeoutException(PaymentProvider.COMGATE, "Comgate $operation interrupted", e)
        }

        val status = response.statusCode()
        if (status == 204) {
            throw ComgateApiException(null, status, "Comgate $operation returned no content (HTTP 204)", retryable = false)
        }
        if (status !in 200..299) {
            // Reason: 5xx is a temporary server error; 4xx (400, 403, 405) means our request or access is wrong.
            logger.warn("Comgate $operation failed with HTTP $status")
            throw ComgateApiException(null, status, "Comgate $operation failed with HTTP $status", retryable = status >= 500)
        }
        return try {
            objectMapper.readValue(response.body(), responseType)
        } catch (e: Exception) {
            throw ComgateApiException(null, status, "Comgate $operation returned an unreadable response", retryable = false)
        }
    }

    private fun requireOkCode(operation: String, code: Int?, message: String?) {
        if (code == ComgateResultCode.OK.code) return
        val documented = code?.let { ComgateResultCode.fromCode(it) }
        val description = documented?.description ?: message ?: "unknown code"
        logger.warn("Comgate $operation returned code $code ($description)")
        throw ComgateApiException(
            resultCode = code,
            httpStatus = 200,
            message = "Comgate $operation returned code $code: $description",
            retryable = documented?.retryable ?: false
        )
    }

    private fun requireCredentials(): ComgateCredentials = config.credentials
        ?: throw PaymentGatewayException(PaymentProvider.COMGATE, null, "Comgate credentials are not configured", retryable = false)

    companion object {
        private val TRANS_ID_REGEX = Regex("^[A-Za-z0-9-]{1,64}$")

        /** True if the value has the format of a transaction id (safe to use in a URL path). */
        fun isValidTransId(transId: String): Boolean = TRANS_ID_REGEX.matches(transId)

        /** Validates transaction id before it is used in a URL path. */
        fun requireValidTransId(transId: String): String {
            if (!isValidTransId(transId)) {
                throw PaymentGatewayException(PaymentProvider.COMGATE, null, "Invalid Comgate transaction id format", retryable = false)
            }
            return transId
        }
    }
}

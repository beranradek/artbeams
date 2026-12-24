package org.xbery.artbeams.indexnow.service

import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.http.HttpMethod
import org.springframework.stereotype.Component
import org.springframework.web.client.RestTemplate
import org.xbery.artbeams.common.api.AbstractJsonApi

/**
 * Client of the IndexNow protocol.
 * @author Radek Beran
 */
@Component
class IndexNowApi(
    @Qualifier(IndexNowConfig.FEATURE_NAME) restTemplate: RestTemplate
) : AbstractJsonApi(IndexNowConfig.FEATURE_NAME, restTemplate) {

    /**
     * Tells the search engine that the pages were added or changed.
     * @throws org.springframework.web.client.RestClientException when the search engine is not available or refuses the request
     */
    fun submit(endpoint: String, request: IndexNowRequest) {
        exchangeEntity(HttpMethod.POST, endpoint, emptyMap(), createRequestEntity(request))
    }
}

data class IndexNowRequest(
    val host: String,
    val key: String,
    val keyLocation: String,
    val urlList: List<String>
)

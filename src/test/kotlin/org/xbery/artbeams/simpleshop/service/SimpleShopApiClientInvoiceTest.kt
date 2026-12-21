package org.xbery.artbeams.simpleshop.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.xbery.artbeams.simpleshop.domain.SimpleShopInvoice
import tools.jackson.databind.json.JsonMapper

class SimpleShopApiClientInvoiceTest :
    StringSpec({
        val client = SimpleShopApiClient(mockk(relaxed = true), JsonMapper.builder().build(), mockk())

        "parses paid document" {
            val json = """{"id": 123, "number": "2025001", "VS": "2512010001", "order_number": "", "flags": 7}"""
            client.parseInvoiceResponse(json, "123") shouldBe
                SimpleShopInvoice("123", "2025001", "2512010001", null, 7)
            client.parseInvoiceResponse(json, "123")!!.isPaid shouldBe true
        }

        "parses flags sent as text" {
            client.parseInvoiceResponse("""{"id": "5", "VS": "1", "flags": "8"}""", "5")!!.isCancelled shouldBe true
        }

        "returns null for document without flags or with another ID" {
            client.parseInvoiceResponse("""{"id": 5, "VS": "1"}""", "5").shouldBeNull()
            client.parseInvoiceResponse("""{"id": 6, "VS": "1", "flags": 2}""", "5").shouldBeNull()
            client.parseInvoiceResponse("not json", "5").shouldBeNull()
        }

        "rejects invalid document ID before calling API" {
            shouldThrow<IllegalArgumentException> { client.getInvoice("../user") }
        }
    })

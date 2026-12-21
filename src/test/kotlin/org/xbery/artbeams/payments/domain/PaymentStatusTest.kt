package org.xbery.artbeams.payments.domain

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class PaymentStatusTest :
    FunSpec({
        val allowed = setOf(
            PaymentStatus.CREATED to PaymentStatus.PENDING,
            PaymentStatus.CREATED to PaymentStatus.FAILED,
            PaymentStatus.PENDING to PaymentStatus.AUTHORIZED,
            PaymentStatus.PENDING to PaymentStatus.PAID,
            PaymentStatus.PENDING to PaymentStatus.CANCELLED,
            PaymentStatus.AUTHORIZED to PaymentStatus.PAID,
            PaymentStatus.AUTHORIZED to PaymentStatus.CANCELLED,
            PaymentStatus.PAID to PaymentStatus.REFUNDED
        )

        test("only documented transitions are allowed") {
            PaymentStatus.entries.forEach { from ->
                PaymentStatus.entries.forEach { to ->
                    withClue("$from -> $to") { from.canTransitionTo(to) shouldBe ((from to to) in allowed) }
                }
            }
        }

        test("allowed predecessors") {
            PaymentStatus.PAID.allowedPredecessors() shouldBe setOf(PaymentStatus.PENDING, PaymentStatus.AUTHORIZED)
            PaymentStatus.REFUNDED.allowedPredecessors() shouldBe setOf(PaymentStatus.PAID)
            PaymentStatus.CREATED.allowedPredecessors() shouldBe emptySet()
        }

        test("final statuses") {
            PaymentStatus.entries.filter { it.isFinal }.toSet() shouldBe
                setOf(PaymentStatus.CANCELLED, PaymentStatus.REFUNDED, PaymentStatus.FAILED)
        }
    })

private inline fun <T> withClue(clue: String, block: () -> T): T = io.kotest.assertions.withClue(clue, block)

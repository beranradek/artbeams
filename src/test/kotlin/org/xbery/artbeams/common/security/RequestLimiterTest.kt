package org.xbery.artbeams.common.security

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import java.time.Duration

class RequestLimiterTest :
    StringSpec({
        "requests over the limit are refused until the period ends, each key has its own limit" {
            var time = 0L
            val limiter = RequestLimiter(2, Duration.ofHours(1), { time })

            limiter.tryAcquire("a") shouldBe true
            time += Duration.ofMinutes(50).toNanos()
            limiter.tryAcquire("a") shouldBe true
            limiter.tryAcquire("a") shouldBe false
            limiter.tryAcquire("b") shouldBe true

            time += Duration.ofMinutes(11).toNanos()
            limiter.tryAcquire("a") shouldBe true
        }
    })

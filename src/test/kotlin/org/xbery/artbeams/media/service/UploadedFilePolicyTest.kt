package org.xbery.artbeams.media.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import javax.imageio.ImageIO

class UploadedFilePolicyTest :
    StringSpec({
        fun image(format: String): ByteArray =
            ByteArrayOutputStream().also { ImageIO.write(BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB), format, it) }.toByteArray()

        fun shouldRefuse(filename: String, data: ByteArray, message: String) = withClue(filename) {
            shouldThrow<IllegalArgumentException> { UploadedFilePolicy.requireAllowed(filename, data) }.message.orEmpty() shouldContain message
        }

        "pictures and PDF are recognised by their content" {
            UploadedFilePolicy.requireAllowed("a.png", image("png")) shouldBe "image/png"
            UploadedFilePolicy.requireAllowed("Foto_1.JPEG", image("jpg")) shouldBe "image/jpeg"
            UploadedFilePolicy.requireAllowed("a.gif", image("gif")) shouldBe "image/gif"
            UploadedFilePolicy.requireAllowed("a.pdf", "%PDF-1.7".toByteArray()) shouldBe "application/pdf"
            ImageDimensions.read(image("png"), "image/png") shouldBe ImageDimensions(20, 10)
        }

        "a wrong name, type or extension is refused" {
            listOf(
                "../a.png",
                "a b.png",
                "ž.png",
                ".png",
                "",
                "a/b.png",
                "a".repeat(101) + ".png"
            ).forEach { shouldRefuse(it, image("png"), "file name") }
            shouldRefuse("a.html", image("png"), "must end with .png")
            shouldRefuse("a.png", "<svg onload=alert(1)>".toByteArray(), "Only JPEG")
            shouldRefuse("a.png", ByteArray(0), "Only JPEG")
            shouldRefuse("a.png", image("png").copyOf(12), "cannot be read")
        }

        "files that need too much memory are refused before they are decoded" {
            shouldRefuse("a.png", image("png").copyOf(UploadedFilePolicy.MAX_FILE_SIZE + 1), "larger than 4 MB")
            val huge = image("png").also { ByteBuffer.wrap(it).putInt(16, 100_000).putInt(20, 100_000) }
            shouldRefuse("a.png", huge, "megapixels")
            val phonePhoto = image("png").also { ByteBuffer.wrap(it).putInt(16, 4000).putInt(20, 3000) }
            UploadedFilePolicy.requireAllowed("a.png", phonePhoto) shouldBe "image/png"
            shouldThrow<IllegalArgumentException> { UploadedFilePolicy.requireConvertible(phonePhoto, "image/png", 100) }
            UploadedFilePolicy.requireConvertible(image("png"), "image/png", 20)
            shouldThrow<IllegalArgumentException> { UploadedFilePolicy.requireConvertible(image("png"), "image/png", 21) }
        }
    })

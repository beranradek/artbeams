package org.xbery.artbeams.mcp.tools

import org.springframework.stereotype.Component
import org.xbery.artbeams.activitylog.domain.ActionType
import org.xbery.artbeams.activitylog.domain.EntityType
import org.xbery.artbeams.common.file.FileNames
import org.xbery.artbeams.common.overview.ResultPage
import org.xbery.artbeams.mcp.access.domain.McpScope
import org.xbery.artbeams.mcp.config.ConditionalOnMcp
import org.xbery.artbeams.mcp.config.McpAddress
import org.xbery.artbeams.mcp.config.McpProperties
import org.xbery.artbeams.mcp.server.AdminRequests
import org.xbery.artbeams.mcp.server.ChangeResult
import org.xbery.artbeams.mcp.server.ChangeTool
import org.xbery.artbeams.mcp.server.ChangedObject
import org.xbery.artbeams.mcp.server.McpController
import org.xbery.artbeams.mcp.server.McpRateLimiter
import org.xbery.artbeams.mcp.server.McpTool
import org.xbery.artbeams.mcp.server.McpToolGroup
import org.xbery.artbeams.mcp.server.PendingUpload
import org.xbery.artbeams.mcp.server.PendingUploads
import org.xbery.artbeams.mcp.server.ReadTool
import org.xbery.artbeams.mcp.server.ToolCall
import org.xbery.artbeams.mcp.server.ToolInput
import org.xbery.artbeams.mcp.server.ToolInputException
import org.xbery.artbeams.mcp.server.toResult
import org.xbery.artbeams.media.domain.FileData
import org.xbery.artbeams.media.domain.ImageFormat
import org.xbery.artbeams.media.repository.MediaRepository
import org.xbery.artbeams.media.service.UploadedFilePolicy
import java.io.ByteArrayInputStream
import java.util.Base64
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Media gallery. An agent can only add files, not replace them.
 * @author Radek Beran
 */
@Component
@ConditionalOnMcp
class MediaTools(
    private val mediaRepository: MediaRepository,
    private val rateLimiter: McpRateLimiter,
    private val pendingUploads: PendingUploads,
    private val address: McpAddress
) : McpToolGroup {
    private val conversion = Semaphore(1)

    override val tools: List<McpTool> = listOf(
        ReadTool(
            "media_list",
            "List files of the media gallery",
            "Lists files with their type and size, without the content. A public file has the address /media/{filename}.",
            McpScope.MEDIA_READ,
            AdminRequests.MEDIA,
            ToolInput {
                string("search", "Part of the file name.", MAX_NAME_LENGTH)
                string("content_type", "Start of the type, for example image/ or application/pdf.", MAX_NAME_LENGTH)
                page()
            },
            ::list
        ),
        ChangeTool(
            McpController.UPLOAD_TOOL,
            "Upload a file to the media gallery",
            "Adds a new picture (JPEG, PNG, GIF, WebP) or a PDF, at most 4 MB. It is public at once at /media/{filename} unless private is true. " +
                "A file of a paid product must be private. An existing file cannot be replaced. Call it without content_base64: " +
                "the answer has a command that sends the file from the disk. Use content_base64 only for a file of a few kilobytes.",
            McpScope.MEDIA_WRITE,
            AdminRequests.MEDIA_UPLOAD,
            ToolInput {
                string("filename", "New name with an extension, without accents and spaces.", MAX_NAME_LENGTH, required = true)
                string(McpController.CONTENT_ARGUMENT, "Content of a small file in Base64.", MAX_BASE64_LENGTH)
                boolean("private", "true: only customers of a product can download the file. Default false.")
                string(
                    "convert_to",
                    "Converts the picture to this format. Only for pictures up to 4 megapixels.",
                    MAX_NAME_LENGTH,
                    values = ImageFormat.entries.map { it.name.lowercase() }
                )
                integer("width", "Makes the picture smaller, to this width in pixels.", 1, MAX_WIDTH)
            },
            ::upload
        )
    )

    private fun list(call: ToolCall): Any {
        val files = mediaRepository.searchFiles(call.arguments.string("search"), call.arguments.string("content_type"), null)
        val pagination = call.pagination.withTotalCount(files.size.toLong())
        return ResultPage(files.drop(pagination.offset).take(pagination.limit), pagination).toResult(::toDetail)
    }

    private fun upload(call: ToolCall): ChangeResult {
        val filename = call.arguments.requireString("filename")
        if (!call.arguments.has(McpController.CONTENT_ARGUMENT)) return announce(filename, call)
        val data = decode(call.arguments.requireString(McpController.CONTENT_ARGUMENT))
        val contentType = UploadedFilePolicy.requireAllowed(filename, data)
        val format = call.arguments.string("convert_to")
        val width = call.arguments.optionalInt("width", null)
        val isConverted = format != null || width != null
        if (isConverted && contentType == UploadedFilePolicy.PDF_CONTENT_TYPE) throw ToolInputException("A PDF cannot be converted or resized")

        if (isConverted) UploadedFilePolicy.requireConvertible(data, contentType, width)

        val storedFormat = format ?: ImageFormat.entries
            .find { it.contentType == contentType }
            ?.name
            ?.lowercase()
        val storedName = if (isConverted) FileNames.replaceOrAddExtension(filename, requireNotNull(storedFormat)) else filename
        if (mediaRepository
                .findExistingNames(
                    setOf(storedName)
                ).isNotEmpty()
        ) {
            throw ToolInputException("The file $storedName already exists, choose another name")
        }
        rateLimiter.countUpload(call.user.id, data.size)
        val isPrivate = call.arguments.boolean("private", false)
        val store = {
            mediaRepository.storeFile(
                ByteArrayInputStream(data),
                filename,
                data.size.toLong(),
                contentType,
                storedFormat.takeIf { isConverted },
                width,
                isPrivate
            )
        }
        val isStored = if (isConverted) oneAtATime(store) else store()
        check(isStored) { "The file was not stored" }
        return ChangeResult(
            ChangedObject(ActionType.CONTENT_CREATED, EntityType.MEDIA, storedName),
            mapOf("filename" to storedName, "private" to isPrivate) + if (isPrivate) emptyMap() else mapOf("path" to "/media/$storedName")
        )
    }

    private fun announce(filename: String, call: ToolCall): ChangeResult {
        UploadedFilePolicy.requireName(filename)
        val token = pendingUploads.add(PendingUpload(call.agent.accessId, call.arguments.values))
        return ChangeResult(
            changed = null,
            data = mapOf(
                "next_step" to "Send the file by this command within ${PendingUploads.VALIDITY.toMinutes()} minutes. The token is valid only once.",
                "command" to
                    "curl -sS -T FILE_PATH -H \"${McpController.UPLOAD_TOKEN_HEADER}: $token\" ${address.issuer}${McpProperties.UPLOAD_ENDPOINT}"
            )
        )
    }

    // Reason: a decoded picture needs tens of megabytes of memory.
    private fun oneAtATime(convert: () -> Boolean): Boolean {
        if (!conversion.tryAcquire(
                CONVERSION_WAIT_SECONDS,
                TimeUnit.SECONDS
            )
        ) {
            throw ToolInputException("Another picture is being converted, try it again")
        }
        return try {
            convert()
        } finally {
            conversion.release()
        }
    }

    private fun decode(base64: String): ByteArray = try {
        Base64.getDecoder().decode(base64)
    } catch (_: IllegalArgumentException) {
        throw ToolInputException("content_base64 is not valid Base64")
    }

    private fun toDetail(file: FileData): Map<String, Any?> = mapOf(
        "filename" to file.filename,
        "content_type" to file.contentType,
        "size" to file.size,
        "width" to file.width,
        "height" to file.height,
        "private" to file.privateAccess
    )

    private companion object {
        const val MAX_NAME_LENGTH = 100
        const val MAX_WIDTH = 4000
        const val CONVERSION_WAIT_SECONDS = 20L

        /** Base64 has 4 characters for each 3 bytes. */
        const val MAX_BASE64_LENGTH = (UploadedFilePolicy.MAX_FILE_SIZE + 2) / 3 * 4
    }
}

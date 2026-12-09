package com.hatch.marketplace.data.media

import com.hatch.marketplace.BuildConfig
import com.hatch.marketplace.data.remote.FirebaseClientsHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
private data class R2PresignPayload(
    val provider: String,
    val action: String,
    val mediaType: String,
    val byteSize: Long,
    val durationMs: Long,
    val visibility: String,
    val fileName: String,
    val contextId: String? = null
)

@Serializable
data class R2PresignTicket(
    val provider: String = MediaStorageProvider.CLOUDFLARE_R2.wireValue,
    val uploadUrl: String = "",
    val publicUrl: String = "",
    val objectKey: String = "",
    val contentType: String = "",
    val requiredHeaders: Map<String, String> = emptyMap()
)

@Serializable
private data class R2HealthPayload(
    val status: String = "",
    val provider: String = ""
)

data class R2HttpResponse(
    val code: Int,
    val body: String = ""
)

interface FirebaseIdTokenProvider {
    suspend fun getIdToken(forceRefresh: Boolean): String?
}

interface R2HttpClient {
    suspend fun getJson(url: String): R2HttpResponse

    suspend fun postJson(
        url: String,
        bearerToken: String,
        jsonBody: String
    ): R2HttpResponse

    suspend fun putBytes(
        url: String,
        bytes: ByteArray,
        contentType: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): R2HttpResponse
}

internal class FirebaseClientsIdTokenProvider(
    private val firebaseClients: FirebaseClientsHolder
) : FirebaseIdTokenProvider {
    override suspend fun getIdToken(forceRefresh: Boolean): String? {
        val user = firebaseClients.auth?.currentUser
            ?: throw IllegalStateException("User must be signed in to upload media.")
        return user.getIdToken(forceRefresh).await()?.token
    }
}

internal class HttpUrlConnectionR2HttpClient : R2HttpClient {
    override suspend fun getJson(url: String): R2HttpResponse = withContext(Dispatchers.IO) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            connectTimeout = 6_000
            readTimeout = 6_000
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.readText().orEmpty()
            R2HttpResponse(code = code, body = body)
        } finally {
            conn.disconnect()
        }
    }

    override suspend fun postJson(
        url: String,
        bearerToken: String,
        jsonBody: String
    ): R2HttpResponse = withContext(Dispatchers.IO) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Authorization", "Bearer $bearerToken")
            setRequestProperty("Content-Type", "application/json")
            connectTimeout = 12_000
            readTimeout = 12_000
        }
        try {
            conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.readText().orEmpty()
            R2HttpResponse(code = code, body = body)
        } finally {
            conn.disconnect()
        }
    }

    override suspend fun putBytes(
        url: String,
        bytes: ByteArray,
        contentType: String,
        extraHeaders: Map<String, String>
    ): R2HttpResponse = withContext(Dispatchers.IO) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "PUT"
            doOutput = true
            setFixedLengthStreamingMode(bytes.size)
            setRequestProperty("Content-Type", contentType)
            extraHeaders.forEach { (k, v) ->
                if (!k.equals("Content-Type", ignoreCase = true) && !k.equals("Authorization", ignoreCase = true)) {
                    setRequestProperty(k, v)
                }
            }
            connectTimeout = 20_000
            readTimeout = 30_000
        }
        try {
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.readText().orEmpty()
            R2HttpResponse(code = code, body = body)
        } finally {
            conn.disconnect()
        }
    }
}

/**
 * Cloudflare R2 upload service backed by a signed Cloudflare Worker (MEDIA_SIGNER_URL).
 *
 * Security Guarantees:
 * - NO R2 Access Key ID, Secret Access Key, or Cloudflare API token exists in Android.
 * - All endpoints (Worker & presigned PUT URL & publicUrl) strictly require HTTPS.
 * - Every upload request authenticates with the user's Firebase ID Token (`Authorization: Bearer`).
 * - Admin upload permissions and private asset access are enforced server-side by the Worker (B2/B3).
 * - Fail-closed: if MEDIA_SIGNER_URL is empty or non-HTTPS, uploads reject immediately.
 */
@Singleton
class R2MediaService internal constructor(
    private val tokenProvider: FirebaseIdTokenProvider,
    private val httpClient: R2HttpClient,
    private val workerBaseUrl: String
) : MediaStorageService {

    @Inject
    constructor(firebaseClients: FirebaseClientsHolder) : this(
        tokenProvider = FirebaseClientsIdTokenProvider(firebaseClients),
        httpClient = HttpUrlConnectionR2HttpClient(),
        workerBaseUrl = BuildConfig.MEDIA_SIGNER_URL
    )

    override val provider: MediaStorageProvider = MediaStorageProvider.CLOUDFLARE_R2

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun isConfigured(): Boolean = MediaUploadPolicy.isWorkerConfigured(workerBaseUrl)

    override suspend fun uploadMedia(request: MediaUploadRequest): Result<MediaUploadResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                validateRequestLocally(request)

                val ticket = requestPresignedTicket(request).getOrThrow()
                val uploadContentType = ticket.contentType.trim().ifBlank { request.mimeType }
                val safeExtraHeaders = sanitizeHeaders(ticket.requiredHeaders)

                val putResponse = httpClient.putBytes(
                    url = ticket.uploadUrl.trim(),
                    bytes = request.bytes,
                    contentType = uploadContentType,
                    extraHeaders = safeExtraHeaders
                )
                require(putResponse.code in 200..299) {
                    "Cloudflare R2 upload failed (${putResponse.code}): ${putResponse.body.ifBlank { "HTTP error" }}"
                }

                MediaUploadResult(
                    provider = MediaStorageProvider.CLOUDFLARE_R2.wireValue,
                    publicUrl = ticket.publicUrl.trim(),
                    objectKey = ticket.objectKey.trim(),
                    thumbnailUrl = null,
                    thumbnailObjectKey = null,
                    mediaType = request.mimeType,
                    visibility = request.visibility
                )
            }
        }

    override suspend fun uploadProductImageWithThumbnail(
        media: CompressedProductMedia,
        contextId: String?
    ): Result<MediaUploadResult> = runCatching {
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        val fullResult = uploadMedia(
            MediaUploadRequest(
                action = MediaUploadPolicy.UploadAction.PRODUCT_IMAGE,
                bytes = media.fullWebpBytes,
                mimeType = "image/webp",
                fileName = "prod_$id.webp",
                contextId = contextId,
                isAdmin = false,
                visibility = MediaVisibility.PUBLIC_CDN
            )
        ).getOrThrow()

        val thumbResult = uploadMedia(
            MediaUploadRequest(
                action = MediaUploadPolicy.UploadAction.PRODUCT_THUMBNAIL,
                bytes = media.thumbnailWebpBytes,
                mimeType = "image/webp",
                fileName = "thumb_$id.webp",
                contextId = contextId,
                isAdmin = false,
                visibility = MediaVisibility.PUBLIC_CDN
            )
        ).getOrThrow()

        fullResult.copy(
            thumbnailUrl = thumbResult.publicUrl,
            thumbnailObjectKey = thumbResult.objectKey
        )
    }

    override suspend fun uploadUserAvatar(
        bytes: ByteArray,
        mimeType: String,
        ownerId: String?
    ): Result<MediaUploadResult> {
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        return uploadMedia(
            MediaUploadRequest(
                action = MediaUploadPolicy.UploadAction.USER_AVATAR,
                bytes = bytes,
                mimeType = mimeType,
                fileName = "avatar_$id.webp",
                contextId = ownerId,
                isAdmin = false,
                visibility = MediaVisibility.PUBLIC_CDN
            )
        )
    }

    override suspend fun uploadBusinessLogo(
        bytes: ByteArray,
        mimeType: String,
        ownerId: String?
    ): Result<MediaUploadResult> {
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        return uploadMedia(
            MediaUploadRequest(
                action = MediaUploadPolicy.UploadAction.BUSINESS_LOGO,
                bytes = bytes,
                mimeType = mimeType,
                fileName = "logo_$id.webp",
                contextId = ownerId,
                isAdmin = false,
                visibility = MediaVisibility.PUBLIC_CDN
            )
        )
    }

    override suspend fun uploadSponsoredAdImage(
        bytes: ByteArray,
        mimeType: String,
        isAdmin: Boolean,
        adId: String?
    ): Result<MediaUploadResult> {
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        return uploadMedia(
            MediaUploadRequest(
                action = MediaUploadPolicy.UploadAction.SPONSORED_AD_IMAGE,
                bytes = bytes,
                mimeType = mimeType,
                fileName = "ad_$id.webp",
                contextId = adId,
                isAdmin = isAdmin,
                visibility = MediaVisibility.PUBLIC_CDN
            )
        )
    }

    override suspend fun uploadSponsoredAdVideo(
        validatedVideo: ValidatedAdVideo,
        isAdmin: Boolean,
        adId: String?
    ): Result<MediaUploadResult> {
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        val ext = if (validatedVideo.mimeType.equals("video/webm", ignoreCase = true)) "webm" else "mp4"
        return uploadMedia(
            MediaUploadRequest(
                action = MediaUploadPolicy.UploadAction.SPONSORED_AD_VIDEO,
                bytes = validatedVideo.videoBytes,
                mimeType = validatedVideo.mimeType,
                fileName = "ad_$id.$ext",
                durationMs = validatedVideo.durationMs,
                contextId = adId,
                isAdmin = isAdmin,
                visibility = MediaVisibility.PUBLIC_CDN
            )
        )
    }

    override suspend fun fetchStorageStatus(isAdmin: Boolean): Result<MediaStorageStatus> = runCatching {
        val configured = isConfigured()
        val connectionState = if (!configured) {
            R2ConnectionState.NOT_CONFIGURED
        } else {
            val signerBase = workerBaseUrl.trim().trimEnd('/')
            val isHealthy = runCatching {
                val response = httpClient.getJson("$signerBase$HEALTH_PATH")
                if (response.code == 200) {
                    val health = json.decodeFromString<R2HealthPayload>(response.body)
                    health.status.trim() == "ok" &&
                        health.provider.trim() == MediaStorageProvider.CLOUDFLARE_R2.wireValue
                } else {
                    false
                }
            }.getOrDefault(false)

            if (isHealthy) {
                R2ConnectionState.CONNECTED
            } else {
                R2ConnectionState.CONFIGURED_NOT_VERIFIED
            }
        }

        MediaStorageStatus(
            provider = MediaStorageProvider.CLOUDFLARE_R2.wireValue,
            connectionState = connectionState,
            workerConfigured = configured,
            videoUploadsEnabled = MediaUploadPolicy.isVideoUploadSecurelyEnabled(
                isAdmin = isAdmin,
                workerUrl = workerBaseUrl
            )
        )
    }

    private fun validateRequestLocally(request: MediaUploadRequest) {
        MediaUploadPolicy.canUserPerformUpload(
            action = request.action,
            isAdmin = request.isAdmin,
            workerUrl = workerBaseUrl
        ).getOrThrow()

        require(isConfigured()) {
            "Cloudflare R2 upload worker (MEDIA_SIGNER_URL) is not configured yet."
        }
        require(request.bytes.isNotEmpty()) {
            "Media payload cannot be empty."
        }

        val normalizedMime = request.mimeType.trim().lowercase()
        when (request.action) {
            MediaUploadPolicy.UploadAction.SPONSORED_AD_VIDEO -> {
                require(normalizedMime in MediaUploadPolicy.ALLOWED_VIDEO_MIME_TYPES) {
                    "Unsupported video format: $normalizedMime."
                }
                require(request.bytes.size.toLong() <= MediaUploadPolicy.MAX_AD_VIDEO_BYTES) {
                    "Video exceeds 15 MB limit."
                }
                require(request.durationMs in 1..MediaUploadPolicy.MAX_AD_VIDEO_DURATION_MS) {
                    "Video duration must be between 1 ms and 30 seconds."
                }
            }
            MediaUploadPolicy.UploadAction.SPONSORED_AD_IMAGE -> {
                require(normalizedMime in MediaUploadPolicy.ALLOWED_IMAGE_MIME_TYPES) {
                    "Unsupported image format: $normalizedMime."
                }
                require(request.bytes.size.toLong() <= MediaUploadPolicy.MAX_AD_IMAGE_BYTES) {
                    "Sponsored ad image exceeds 2 MB limit."
                }
            }
            MediaUploadPolicy.UploadAction.PRODUCT_THUMBNAIL -> {
                require(normalizedMime in MediaUploadPolicy.ALLOWED_IMAGE_MIME_TYPES) {
                    "Unsupported image format: $normalizedMime."
                }
                require(request.bytes.size.toLong() <= MediaUploadPolicy.MAX_THUMBNAIL_BYTES) {
                    "Thumbnail exceeds 150 KB limit."
                }
            }
            MediaUploadPolicy.UploadAction.PRODUCT_IMAGE,
            MediaUploadPolicy.UploadAction.USER_AVATAR,
            MediaUploadPolicy.UploadAction.BUSINESS_LOGO -> {
                require(normalizedMime in MediaUploadPolicy.ALLOWED_IMAGE_MIME_TYPES) {
                    "Unsupported image format: $normalizedMime."
                }
                require(request.bytes.size.toLong() <= MediaUploadPolicy.MAX_PRODUCT_IMAGE_BYTES) {
                    "Compressed image exceeds 1.5 MB limit."
                }
            }
        }
    }

    private suspend fun requestPresignedTicket(request: MediaUploadRequest): Result<R2PresignTicket> =
        runCatching {
            val signerBase = workerBaseUrl.trim().trimEnd('/')
            require(MediaUploadPolicy.isWorkerConfigured(signerBase)) {
                "Cloudflare R2 upload worker (MEDIA_SIGNER_URL) is not configured yet."
            }

            val requiresAdminClaim = request.action == MediaUploadPolicy.UploadAction.SPONSORED_AD_IMAGE ||
                request.action == MediaUploadPolicy.UploadAction.SPONSORED_AD_VIDEO

            val payload = json.encodeToString(
                R2PresignPayload(
                    provider = MediaStorageProvider.CLOUDFLARE_R2.wireValue,
                    action = request.action.name,
                    mediaType = request.mimeType.trim(),
                    byteSize = request.bytes.size.toLong(),
                    durationMs = request.durationMs,
                    visibility = request.visibility.wireValue,
                    fileName = request.fileName.trim(),
                    contextId = request.contextId?.trim()?.takeIf { it.isNotEmpty() }
                )
            )

            suspend fun executePresign(forceRefresh: Boolean): R2HttpResponse {
                val idToken = tokenProvider.getIdToken(forceRefresh)?.trim()
                require(!idToken.isNullOrBlank()) {
                    "Missing Firebase ID token."
                }
                return httpClient.postJson(
                    url = "$signerBase$PRESIGN_UPLOAD_PATH",
                    bearerToken = idToken,
                    jsonBody = payload
                )
            }

            var response = executePresign(forceRefresh = requiresAdminClaim)
            if (response.code == 401 && !requiresAdminClaim) {
                response = executePresign(forceRefresh = true)
            } else if (response.code == 403 && requiresAdminClaim) {
                runCatching { tokenProvider.getIdToken(true) }
            }

            require(response.code in 200..299) {
                "R2 upload authorization denied (${response.code}): ${response.body.ifBlank { "Worker rejected request" }}"
            }

            val ticket = runCatching {
                json.decodeFromString<R2PresignTicket>(response.body)
            }.getOrElse { err ->
                throw IllegalStateException("Invalid R2 worker response format: ${err.message}")
            }

            validatePresignTicket(ticket)
            ticket
        }

    private fun validatePresignTicket(ticket: R2PresignTicket) {
        val returnedProvider = ticket.provider.trim()
        require(returnedProvider.isEmpty() || returnedProvider == MediaStorageProvider.CLOUDFLARE_R2.wireValue) {
            "Unexpected storage provider from worker: $returnedProvider"
        }
        require(isValidHttpsUrl(ticket.uploadUrl)) {
            "Worker response missing valid HTTPS uploadUrl."
        }
        require(isValidHttpsUrl(ticket.publicUrl)) {
            "Worker response missing valid HTTPS publicUrl."
        }
        val key = ticket.objectKey.trim()
        require(key.isNotEmpty() && !key.startsWith("/") && !key.contains("..") && key.length <= 512) {
            "Worker response missing valid objectKey."
        }
    }

    private fun isValidHttpsUrl(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.isISOControl() }) return false
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        return try {
            val uri = URI(trimmed)
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    private fun sanitizeHeaders(raw: Map<String, String>): Map<String, String> =
        raw.entries.mapNotNull { (k, v) ->
            val cleanKey = k.trim()
            val cleanValue = v.trim()
            val validKey = cleanKey.isNotEmpty() && cleanKey.none { it == '\r' || it == '\n' }
            val validValue = cleanValue.none { it == '\r' || it == '\n' }
            if (validKey && validValue) cleanKey to cleanValue else null
        }.toMap()

    companion object {
        const val PRESIGN_UPLOAD_PATH = "/media/presign-upload"
        const val HEALTH_PATH = "/health"
    }
}

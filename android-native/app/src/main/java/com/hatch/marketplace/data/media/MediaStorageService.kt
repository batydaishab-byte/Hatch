package com.hatch.marketplace.data.media

import kotlinx.serialization.Serializable

enum class MediaStorageProvider(val wireValue: String) {
    CLOUDFLARE_R2("cloudflare_r2")
}

enum class MediaVisibility(val wireValue: String) {
    PUBLIC_CDN("public_cdn"),
    PRIVATE_AUTHENTICATED("private_authenticated")
}

@Serializable
data class MediaUploadResult(
    val provider: String = MediaStorageProvider.CLOUDFLARE_R2.wireValue,
    val publicUrl: String,
    val objectKey: String,
    val thumbnailUrl: String? = null,
    val thumbnailObjectKey: String? = null,
    val mediaType: String,
    val visibility: MediaVisibility = MediaVisibility.PUBLIC_CDN
)

enum class R2ConnectionState {
    NOT_CONFIGURED,
    CONFIGURED_NOT_VERIFIED,
    CONNECTED
}

@Serializable
data class MediaStorageStatus(
    val provider: String = MediaStorageProvider.CLOUDFLARE_R2.wireValue,
    val connectionState: R2ConnectionState = R2ConnectionState.NOT_CONFIGURED,
    val workerConfigured: Boolean = false,
    val videoUploadsEnabled: Boolean = false
)

data class MediaUploadRequest(
    val action: MediaUploadPolicy.UploadAction,
    val bytes: ByteArray,
    val mimeType: String,
    val fileName: String,
    val durationMs: Long = 0L,
    val contextId: String? = null,
    val isAdmin: Boolean = false,
    val visibility: MediaVisibility = MediaUploadPolicy.visibilityFor(action)
)

/**
 * Unified media storage contract for HATCH Android Native.
 * Backed exclusively by Cloudflare R2 via a signed Cloudflare Worker.
 */
interface MediaStorageService {
    val provider: MediaStorageProvider

    fun isConfigured(): Boolean

    suspend fun uploadMedia(request: MediaUploadRequest): Result<MediaUploadResult>

    suspend fun uploadProductImageWithThumbnail(
        media: CompressedProductMedia,
        contextId: String? = null
    ): Result<MediaUploadResult>

    suspend fun uploadUserAvatar(
        bytes: ByteArray,
        mimeType: String = "image/webp",
        ownerId: String? = null
    ): Result<MediaUploadResult>

    suspend fun uploadBusinessLogo(
        bytes: ByteArray,
        mimeType: String = "image/webp",
        ownerId: String? = null
    ): Result<MediaUploadResult>

    suspend fun uploadSponsoredAdImage(
        bytes: ByteArray,
        mimeType: String = "image/webp",
        isAdmin: Boolean,
        adId: String? = null
    ): Result<MediaUploadResult>

    suspend fun uploadSponsoredAdVideo(
        validatedVideo: ValidatedAdVideo,
        isAdmin: Boolean,
        adId: String? = null
    ): Result<MediaUploadResult>

    suspend fun fetchStorageStatus(isAdmin: Boolean): Result<MediaStorageStatus>
}

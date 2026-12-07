package com.hatch.marketplace.data.media

import com.hatch.marketplace.BuildConfig
import java.net.URI

/**
 * Enforces HATCH Media Upload Policy for Cloudflare R2 via Cloudflare Worker:
 * 1. Regular users can upload compressed WebP images ONLY for products (full + thumbnail),
 *    personal avatars, and commercial business logos.
 * 2. Admins ONLY can upload sponsored ad images (<= 2 MB) and videos (<= 15 MB, <= 30s).
 * 3. Chat image attachments and voice/audio recordings are permanently discontinued and have NO upload path.
 * 4. Verification documents are private (`PRIVATE_AUTHENTICATED`) and must never be served via a public CDN.
 * 5. Client isAdmin flag is only an initial guard; the Cloudflare Worker must verify Firebase Auth & Admin claims server-side.
 * 6. No R2 Access Key / Secret Key exists anywhere in Android.
 * 7. Fail-closed: if MEDIA_SIGNER_URL is empty or non-HTTPS, device/video uploads stay disabled.
 */
object MediaUploadPolicy {
    const val ACTIVE_STORAGE_PROVIDER = "cloudflare_r2"
    const val PRIVATE_VERIFICATION_DOCUMENT_SCOPE = "verification_document"

    // Product Image Limits (Regular Users & Admins)
    const val MAX_PRODUCT_IMAGES_PER_LISTING = 5
    const val MAX_PRODUCT_IMAGE_DIMENSION_PX = 1280
    const val PRODUCT_IMAGE_WEBP_QUALITY = 82
    const val MAX_PRODUCT_IMAGE_BYTES = 1_572_864L // 1.5 MB

    // Product Thumbnail Limits (Reduces feed bandwidth)
    const val THUMBNAIL_MAX_DIMENSION_PX = 400
    const val THUMBNAIL_WEBP_QUALITY = 75
    const val MAX_THUMBNAIL_BYTES = 153_600L // 150 KB

    // Sponsored Ad Media Limits (Admin ONLY)
    const val MAX_AD_IMAGE_BYTES = 2_097_152L // 2 MB
    const val MAX_AD_VIDEO_BYTES = 15_728_640L // 15 MB
    const val MAX_AD_VIDEO_DURATION_MS = 30_000L // 30 seconds

    val ALLOWED_IMAGE_MIME_TYPES = setOf("image/webp", "image/jpeg", "image/jpg", "image/png")
    val ALLOWED_VIDEO_MIME_TYPES = setOf("video/mp4", "video/webm")

    enum class UploadAction {
        PRODUCT_IMAGE,
        PRODUCT_THUMBNAIL,
        USER_AVATAR,
        BUSINESS_LOGO,
        SPONSORED_AD_IMAGE,
        SPONSORED_AD_VIDEO
    }

    fun isWorkerConfigured(workerUrl: String = BuildConfig.MEDIA_SIGNER_URL): Boolean {
        val trimmed = workerUrl.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it.isISOControl() }) return false
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        return try {
            val uri = URI(trimmed)
            uri.scheme.equals("https", ignoreCase = true) &&
                !uri.host.isNullOrBlank() &&
                uri.userInfo == null &&
                uri.query == null &&
                uri.fragment == null
        } catch (_: Exception) {
            false
        }
    }

    fun visibilityFor(action: UploadAction): MediaVisibility = when (action) {
        UploadAction.PRODUCT_IMAGE,
        UploadAction.PRODUCT_THUMBNAIL,
        UploadAction.USER_AVATAR,
        UploadAction.BUSINESS_LOGO,
        UploadAction.SPONSORED_AD_IMAGE,
        UploadAction.SPONSORED_AD_VIDEO -> MediaVisibility.PUBLIC_CDN
    }

    fun visibilityForVerificationDocument(): MediaVisibility = MediaVisibility.PRIVATE_AUTHENTICATED

    fun isPublicCdnAllowed(visibility: MediaVisibility): Boolean =
        visibility == MediaVisibility.PUBLIC_CDN

    /**
     * Fail-closed gate: Video upload requires BOTH:
     * - Admin role (verified server-side by the Cloudflare Worker in B2/B3)
     * - Active HTTPS Cloudflare Worker endpoint (MEDIA_SIGNER_URL)
     */
    fun isVideoUploadSecurelyEnabled(
        isAdmin: Boolean,
        workerUrl: String = BuildConfig.MEDIA_SIGNER_URL
    ): Boolean {
        return isAdmin && isWorkerConfigured(workerUrl)
    }

    fun canUserPerformUpload(
        action: UploadAction,
        isAdmin: Boolean,
        workerUrl: String = BuildConfig.MEDIA_SIGNER_URL
    ): Result<Unit> {
        return when (action) {
            UploadAction.PRODUCT_IMAGE,
            UploadAction.PRODUCT_THUMBNAIL,
            UploadAction.USER_AVATAR,
            UploadAction.BUSINESS_LOGO -> Result.success(Unit)
            UploadAction.SPONSORED_AD_IMAGE -> {
                if (isAdmin) Result.success(Unit)
                else Result.failure(SecurityException("Only verified admins can upload sponsored ad images."))
            }
            UploadAction.SPONSORED_AD_VIDEO -> {
                if (!isAdmin) {
                    Result.failure(SecurityException("Only verified admins can upload sponsored ad videos."))
                } else if (!isVideoUploadSecurelyEnabled(isAdmin = true, workerUrl = workerUrl)) {
                    Result.failure(
                        IllegalStateException(
                            "Video upload is locked until the Cloudflare R2 Worker (MEDIA_SIGNER_URL) is configured."
                        )
                    )
                } else {
                    Result.success(Unit)
                }
            }
        }
    }
}

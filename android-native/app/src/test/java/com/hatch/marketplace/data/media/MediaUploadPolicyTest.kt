package com.hatch.marketplace.data.media

import com.hatch.marketplace.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaUploadPolicyTest {

    @Test
    fun r2IsConfiguredAsTheSoleStorageProvider() {
        assertEquals("cloudflare_r2", MediaUploadPolicy.ACTIVE_STORAGE_PROVIDER)
        assertEquals("cloudflare_r2", BuildConfig.MEDIA_STORAGE_PROVIDER)
        assertEquals("https://hatch-media-worker.batydaishab.workers.dev", BuildConfig.MEDIA_SIGNER_URL)
        assertTrue(MediaUploadPolicy.isWorkerConfigured())
    }

    @Test
    fun supportedR2ActionsReflectOnlyActiveAppFeatures() {
        val expectedActions = setOf(
            MediaUploadPolicy.UploadAction.PRODUCT_IMAGE,
            MediaUploadPolicy.UploadAction.PRODUCT_THUMBNAIL,
            MediaUploadPolicy.UploadAction.USER_AVATAR,
            MediaUploadPolicy.UploadAction.BUSINESS_LOGO,
            MediaUploadPolicy.UploadAction.SPONSORED_AD_IMAGE,
            MediaUploadPolicy.UploadAction.SPONSORED_AD_VIDEO
        )
        assertEquals(expectedActions, MediaUploadPolicy.UploadAction.entries.toSet())
        assertFalse(MediaUploadPolicy.UploadAction.entries.any { it.name == "CHAT_IMAGE" || it.name == "AUDIO" })
    }

    @Test
    fun regularUserCanUploadMarketplaceAndProfileImagesOnly() {
        val allowedActions = listOf(
            MediaUploadPolicy.UploadAction.PRODUCT_IMAGE,
            MediaUploadPolicy.UploadAction.PRODUCT_THUMBNAIL,
            MediaUploadPolicy.UploadAction.USER_AVATAR,
            MediaUploadPolicy.UploadAction.BUSINESS_LOGO
        )
        allowedActions.forEach { action ->
            assertTrue(
                "Expected regular user to be allowed for $action",
                MediaUploadPolicy.canUserPerformUpload(
                    action = action,
                    isAdmin = false
                ).isSuccess
            )
        }
    }

    @Test
    fun verificationDocumentsStayPrivateAndNeverServedViaPublicCdn() {
        val verificationVisibility = MediaUploadPolicy.visibilityForVerificationDocument()
        assertEquals(MediaVisibility.PRIVATE_AUTHENTICATED, verificationVisibility)
        assertFalse(MediaUploadPolicy.isPublicCdnAllowed(verificationVisibility))

        assertEquals(
            MediaVisibility.PUBLIC_CDN,
            MediaUploadPolicy.visibilityFor(MediaUploadPolicy.UploadAction.PRODUCT_IMAGE)
        )
        assertTrue(
            MediaUploadPolicy.isPublicCdnAllowed(
                MediaUploadPolicy.visibilityFor(MediaUploadPolicy.UploadAction.PRODUCT_IMAGE)
            )
        )
    }

    @Test
    fun regularUserIsBlockedFromSponsoredAdImagesAndVideos() {
        val adImageResult = MediaUploadPolicy.canUserPerformUpload(
            action = MediaUploadPolicy.UploadAction.SPONSORED_AD_IMAGE,
            isAdmin = false,
            workerUrl = "https://worker.example.com"
        )
        assertTrue(adImageResult.isFailure)
        assertTrue(adImageResult.exceptionOrNull() is SecurityException)

        val adVideoResult = MediaUploadPolicy.canUserPerformUpload(
            action = MediaUploadPolicy.UploadAction.SPONSORED_AD_VIDEO,
            isAdmin = false,
            workerUrl = "https://worker.example.com"
        )
        assertTrue(adVideoResult.isFailure)
        assertTrue(adVideoResult.exceptionOrNull() is SecurityException)
    }

    @Test
    fun videoUploadRemainsFailClosedWithoutHttpsWorker() {
        assertFalse(MediaUploadPolicy.isWorkerConfigured(""))
        assertFalse(MediaUploadPolicy.isWorkerConfigured("http://insecure-worker.example.com"))
        assertTrue(MediaUploadPolicy.isWorkerConfigured("https://hatch-media-worker.batydaishab.workers.dev"))

        assertFalse(MediaUploadPolicy.isVideoUploadSecurelyEnabled(isAdmin = false))
        assertFalse(MediaUploadPolicy.isVideoUploadSecurelyEnabled(isAdmin = false, workerUrl = ""))
        assertFalse(MediaUploadPolicy.isVideoUploadSecurelyEnabled(isAdmin = true, workerUrl = ""))
        assertTrue(
            MediaUploadPolicy.canUserPerformUpload(
                action = MediaUploadPolicy.UploadAction.SPONSORED_AD_VIDEO,
                isAdmin = true,
                workerUrl = ""
            ).isFailure
        )
        assertTrue(
            MediaUploadPolicy.isVideoUploadSecurelyEnabled(
                isAdmin = true,
                workerUrl = "https://hatch-media-worker.batydaishab.workers.dev"
            )
        )
        assertTrue(MediaUploadPolicy.isVideoUploadSecurelyEnabled(isAdmin = true))
        assertTrue(
            MediaUploadPolicy.canUserPerformUpload(
                action = MediaUploadPolicy.UploadAction.SPONSORED_AD_VIDEO,
                isAdmin = true
            ).isSuccess
        )
    }
}

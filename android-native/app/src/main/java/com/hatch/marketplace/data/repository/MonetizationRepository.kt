package com.hatch.marketplace.data.repository

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.firebase.firestore.FieldValue
import com.hatch.marketplace.data.media.ImageWebPCompressor
import com.hatch.marketplace.data.media.MediaStorageService
import com.hatch.marketplace.data.media.MediaStorageStatus
import com.hatch.marketplace.data.media.MediaUploadPolicy
import com.hatch.marketplace.data.media.MediaUploadResult
import com.hatch.marketplace.data.model.AdMobConfig
import com.hatch.marketplace.data.model.HatchFormatters
import com.hatch.marketplace.data.model.MarketplaceLogic
import com.hatch.marketplace.data.model.ProductStatus
import com.hatch.marketplace.data.model.SponsoredAdItem
import com.hatch.marketplace.data.model.UserStatus
import com.hatch.marketplace.data.remote.FirebaseClientsHolder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MonetizationRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clients: FirebaseClientsHolder,
    private val mediaStorage: MediaStorageService
) {
    fun observeSponsoredAds(hasAdminClaim: Boolean): Flow<List<SponsoredAdItem>> = callbackFlow {
        val db = clients.firestore
        if (db == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        val query = if (hasAdminClaim) {
            db.collection("sponsored_ads")
        } else {
            db.collection("sponsored_ads").whereEqualTo("isActive", true)
        }
        val reg = query.addSnapshotListener { snap, err ->
            if (err != null) {
                Log.w("HatchMonetization", "sponsored_ads listener error: code=${err.code}")
                trySend(emptyList())
                return@addSnapshotListener
            }
            val list = snap?.documents?.mapNotNull { doc ->
                doc.toObject(SponsoredAdItem::class.java)?.copy(id = doc.id)
            }.orEmpty().sortedByDescending { it.createdAt?.seconds ?: 0L }
            trySend(list)
        }
        awaitClose { reg.remove() }
    }

    fun observeAdConfig(isSignedIn: Boolean): Flow<AdMobConfig> = callbackFlow {
        val db = clients.firestore
        if (db == null || !isSignedIn) {
            trySend(AdMobConfig())
            awaitClose {}
            return@callbackFlow
        }
        val reg = db.collection("ad_config").document("default")
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    Log.w("HatchMonetization", "ad_config listener error: code=${err.code}")
                    return@addSnapshotListener
                }
                val cfg = snap?.toObject(AdMobConfig::class.java) ?: AdMobConfig()
                trySend(cfg)
            }
        awaitClose { reg.remove() }
    }

    suspend fun recordImpression(adId: String) {
        val db = clients.firestore ?: return
        clients.auth?.currentUser ?: return
        runCatching {
            val ref = db.collection("sponsored_ads").document(adId)
            db.runTransaction { tx ->
                val snap = tx.get(ref)
                if (snap.exists() && snap.getBoolean("isActive") == true) {
                    val count = (snap.getLong("impressionsCount") ?: 0L).toInt()
                    tx.update(
                        ref,
                        mapOf(
                            "impressionsCount" to (count + 1),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
        }
    }

    suspend fun recordClick(adId: String) {
        val db = clients.firestore ?: return
        clients.auth?.currentUser ?: return
        runCatching {
            val ref = db.collection("sponsored_ads").document(adId)
            db.runTransaction { tx ->
                val snap = tx.get(ref)
                if (snap.exists() && snap.getBoolean("isActive") == true) {
                    val count = (snap.getLong("clicksCount") ?: 0L).toInt()
                    tx.update(
                        ref,
                        mapOf(
                            "clicksCount" to (count + 1),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
        }
    }

    suspend fun createSponsoredAd(ad: SponsoredAdItem): Result<String> = runCatching {
        val db = clients.firestore ?: error("Firestore unavailable")
        val id = HatchFormatters.sanitizeFirestoreId("ad_${UUID.randomUUID().toString().replace("-", "").take(14)}")
        val payload = hashMapOf<String, Any>(
            "id" to id,
            "titleAr" to ad.titleAr.trim(),
            "titleEn" to ad.titleEn.trim().ifBlank { ad.titleAr.trim() },
            "advertiser" to ad.advertiser.trim(),
            "descriptionAr" to ad.descriptionAr.trim(),
            "descriptionEn" to ad.descriptionEn.trim(),
            "imageUrl" to ad.imageUrl.trim(),
            "logoUrl" to ad.logoUrl.orEmpty().trim(),
            "mediaType" to ad.mediaType,
            "ctaTextAr" to ad.ctaTextAr.trim(),
            "ctaTextEn" to ad.ctaTextEn.trim(),
            "targetUrl" to ad.targetUrl.trim(),
            "category" to ad.category.trim(),
            "badgeAr" to ad.badgeAr.trim(),
            "badgeEn" to ad.badgeEn.trim(),
            "format" to ad.format,
            "isActive" to ad.isActive,
            "durationSeconds" to ad.durationSeconds.coerceIn(1, 300),
            "clicksCount" to 0,
            "impressionsCount" to 0,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (!ad.videoUrl.isNullOrBlank()) payload["videoUrl"] = ad.videoUrl.trim()
        db.collection("sponsored_ads").document(id).set(payload).await()
        id
    }

    suspend fun toggleAdActive(adId: String, active: Boolean): Result<Unit> = runCatching {
        val db = clients.firestore ?: error("Firestore unavailable")
        db.collection("sponsored_ads").document(adId).update(
            mapOf(
                "isActive" to active,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun updateAdDuration(adId: String, durationSeconds: Int): Result<Unit> = runCatching {
        val db = clients.firestore ?: error("Firestore unavailable")
        db.collection("sponsored_ads").document(adId).update(
            mapOf(
                "durationSeconds" to durationSeconds.coerceIn(1, 300),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun deleteAd(adId: String): Result<Unit> = runCatching {
        val db = clients.firestore ?: error("Firestore unavailable")
        db.collection("sponsored_ads").document(adId).delete().await()
    }

    suspend fun updateAdConfig(config: AdMobConfig): Result<Unit> = runCatching {
        val db = clients.firestore ?: error("Firestore unavailable")
        db.collection("ad_config").document("default").set(
            hashMapOf<String, Any>(
                "isEnabled" to config.isEnabled,
                "isTestMode" to config.isTestMode,
                "admobAppId" to config.admobAppId.trim(),
                "bannerUnitId" to config.bannerUnitId.trim(),
                "interstitialUnitId" to config.interstitialUnitId.trim(),
                "rewardedUnitId" to config.rewardedUnitId.trim(),
                "nativeUnitId" to config.nativeUnitId.trim(),
                "ecpmRate" to config.ecpmRate.coerceAtLeast(0.0),
                "cpcRate" to config.cpcRate.coerceAtLeast(0.0),
                "sdgRate" to config.sdgRate.coerceAtLeast(1.0),
                "bannerRotationSeconds" to config.bannerRotationSeconds.coerceIn(3, 120),
                "interstitialCountdownSeconds" to config.interstitialCountdownSeconds.coerceIn(1, 60),
                "rewardedDurationSeconds" to config.rewardedDurationSeconds.coerceIn(5, 120),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun resetAllAdStats(ads: List<SponsoredAdItem>): Result<Unit> = runCatching {
        val db = clients.firestore ?: error("Firestore unavailable")
        val batch = db.batch()
        ads.forEach { ad ->
            val ref = db.collection("sponsored_ads").document(ad.id)
            batch.update(
                ref,
                mapOf(
                    "clicksCount" to 0,
                    "impressionsCount" to 0,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
        batch.commit().await()
    }

    suspend fun sendBroadcastNotification(
        type: String,
        titleAr: String,
        titleEn: String,
        bodyAr: String,
        bodyEn: String,
        relatedProductId: String?
    ): Result<Unit> = runCatching {
        val db = clients.firestore ?: error("Firestore unavailable")
        val id = HatchFormatters.sanitizeFirestoreId("bcast_${UUID.randomUUID().toString().replace("-", "").take(14)}")
        val payload = hashMapOf<String, Any>(
            "id" to id,
            "type" to type,
            "titleAr" to titleAr.trim().take(160),
            "titleEn" to titleEn.trim().ifBlank { titleAr.trim() }.take(160),
            "bodyAr" to bodyAr.trim().take(1000),
            "bodyEn" to bodyEn.trim().ifBlank { bodyAr.trim() }.take(1000),
            "read" to false,
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (!relatedProductId.isNullOrBlank()) payload["relatedProductId"] = relatedProductId
        db.collection("broadcast_notifications").document(id).set(payload).await()
    }

    suspend fun suspendUser(uid: String, days: Int, reason: String): Result<Unit> = runCatching {
        val db = clients.firestore ?: error("Firestore unavailable")
        val adminUid = clients.auth?.currentUser?.uid ?: error("Authentication required")
        require(uid.isNotBlank()) { "Target UID is required." }
        require(uid != adminUid) { "Admins cannot suspend their own active session." }

        val safeDays = days.coerceIn(1, 3650)
        val nowMillis = System.currentTimeMillis()
        val untilIso = MarketplaceLogic.buildSuspensionEndIso(safeDays, nowMillis)
        val untilTs = MarketplaceLogic.buildSuspensionEndTimestamp(safeDays, nowMillis)
        val cleanReason = reason.trim().take(500)

        val publicRef = db.collection("users_public").document(uid)
        val publicSnap = publicRef.get().await()
        require(publicSnap.exists()) { "User public profile not found." }

        val commercialRef = db.collection("commercial_profiles").document(uid)
        val commercialSnap = commercialRef.get().await()

        val activeProductDocs = db.collection("products")
            .whereEqualTo("sellerId", uid)
            .whereEqualTo("status", ProductStatus.ACTIVE.wireValue)
            .get()
            .await()
            .documents

        // Firestore WriteBatch allows max 500 operations total. Never split across non-atomic
        // batches or exceed the 500-op ceiling; bulk sellers (>450 active listings) require
        // a server-side Cloud Function using Firebase Admin SDK / BulkWriter.
        check(MarketplaceLogic.canSuspendProductsAtomically(activeProductDocs.size)) {
            "User has ${activeProductDocs.size} active listings, which exceeds the atomic 500-operation Firestore batch limit. Bulk suspension requires a Cloud Function (Admin SDK)."
        }

        val notifId = HatchFormatters.sanitizeFirestoreId("susp_${UUID.randomUUID().toString().replace("-", "").take(12)}")
        val notifRef = db.collection("users_private").document(uid)
            .collection("notifications").document(notifId)

        val batch = db.batch()
        batch.update(
            publicRef,
            mapOf(
                "status" to UserStatus.SUSPENDED.wireValue,
                "suspensionDays" to safeDays,
                "suspendedUntil" to untilIso,
                "suspendedUntilTs" to untilTs,
                "suspensionReason" to cleanReason,
                "verifiedIdentity" to false,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        if (commercialSnap.exists()) {
            batch.update(
                commercialRef,
                mapOf(
                    "status" to UserStatus.SUSPENDED.wireValue,
                    "verifiedIdentity" to false,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
        // Hide all active listings from buyers/guests (`flagged` is excluded from buyer/guest list queries
        // and regular users cannot re-activate non-active listings per firestore.rules).
        activeProductDocs.forEach { prodDoc ->
            batch.update(
                prodDoc.reference,
                mapOf(
                    "status" to ProductStatus.FLAGGED.wireValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
        batch.set(
            notifRef,
            hashMapOf<String, Any>(
                "id" to notifId,
                "type" to "alert",
                "titleAr" to "تم إيقاف حسابك مؤقتاً لمدة $safeDays يوم",
                "titleEn" to "Account suspended for $safeDays days",
                "bodyAr" to "السبب: $cleanReason",
                "bodyEn" to "Reason: $cleanReason",
                "read" to false,
                "createdAt" to FieldValue.serverTimestamp()
            )
        )
        batch.commit().await()
    }

    suspend fun unsuspendUser(uid: String): Result<Unit> = runCatching {
        val db = clients.firestore ?: error("Firestore unavailable")
        clients.auth?.currentUser ?: error("Authentication required")
        val publicRef = db.collection("users_public").document(uid)
        val publicSnap = publicRef.get().await()
        require(publicSnap.exists()) { "User public profile not found." }

        val commercialRef = db.collection("commercial_profiles").document(uid)
        val commercialSnap = commercialRef.get().await()

        val notifId = HatchFormatters.sanitizeFirestoreId("unsusp_${UUID.randomUUID().toString().replace("-", "").take(12)}")
        val notifRef = db.collection("users_private").document(uid)
            .collection("notifications").document(notifId)

        val batch = db.batch()
        batch.update(
            publicRef,
            mapOf(
                "status" to UserStatus.ACTIVE.wireValue,
                "suspensionDays" to FieldValue.delete(),
                "suspendedUntil" to FieldValue.delete(),
                "suspendedUntilTs" to FieldValue.delete(),
                "suspensionReason" to FieldValue.delete(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        )
        if (commercialSnap.exists()) {
            batch.update(
                commercialRef,
                mapOf(
                    "status" to UserStatus.ACTIVE.wireValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
        batch.set(
            notifRef,
            hashMapOf<String, Any>(
                "id" to notifId,
                "type" to "system",
                "titleAr" to "تم رفع الإيقاف عن حسابك ✅",
                "titleEn" to "Your account suspension has been lifted ✅",
                "bodyAr" to "يمكنك الآن استئناف النشر والتفاوض على سوق هتش مع الالتزام بقوانين الاستخدام.",
                "bodyEn" to "You can now resume listing and negotiating on HATCH Marketplace.",
                "read" to false,
                "createdAt" to FieldValue.serverTimestamp()
            )
        )
        batch.commit().await()
    }

    /**
     * Full administrative user deletion CANNOT be performed safely from the Android client:
     * 1. Client SDKs cannot delete another user's Firebase Authentication record (`admin.auth().deleteUser`),
     *    so the user could immediately sign back in.
     * 2. Deleting `users_private/{uid}` or `conversations/{id}` leaves orphaned subcollections
     *    (`swipes`, `favorites`, `messages`), and `swipes`/`favorites`/`credit_transactions`
     *    cannot be deleted by an admin under `firestore.rules`.
     * 3. Remote R2 media cleanup requires a server-side Cloudflare Worker / Admin SDK.
     * Fail-closed until a Cloud Function (Firebase Admin SDK) handles complete cascade deletion.
     */
    suspend fun deleteUserAsAdmin(@Suppress("UNUSED_PARAMETER") uid: String): Result<Unit> =
        Result.failure(
            UnsupportedOperationException(
                "Full account deletion requires a Cloud Function (Firebase Admin SDK) to delete Firebase Auth, listings, conversations, subcollections, and R2 media assets without leaving orphaned data."
            )
        )

    suspend fun updateReportStatus(reportId: String, newStatus: String): Result<Unit> = runCatching {
        val db = clients.firestore ?: error("Firestore unavailable")
        db.collection("reports").document(reportId).update(
            mapOf(
                "status" to newStatus,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun approveFlaggedProduct(productId: String): Result<Unit> = runCatching {
        val db = clients.firestore ?: error("Firestore unavailable")
        db.collection("products").document(productId).update(
            mapOf(
                "status" to ProductStatus.ACTIVE.wireValue,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
    }

    suspend fun uploadSponsoredAdImage(
        uri: Uri,
        isAdmin: Boolean,
        adId: String? = null
    ): Result<MediaUploadResult> = runCatching {
        MediaUploadPolicy.canUserPerformUpload(
            action = MediaUploadPolicy.UploadAction.SPONSORED_AD_IMAGE,
            isAdmin = isAdmin
        ).getOrThrow()
        val bytes = ImageWebPCompressor.compressSingleImageToWebP(
            context = context,
            uri = uri,
            maxBytes = MediaUploadPolicy.MAX_AD_IMAGE_BYTES
        ).getOrThrow()
        mediaStorage.uploadSponsoredAdImage(
            bytes = bytes,
            mimeType = "image/webp",
            isAdmin = isAdmin,
            adId = adId
        ).getOrThrow()
    }

    suspend fun uploadSponsoredAdVideo(
        uri: Uri,
        isAdmin: Boolean,
        adId: String? = null
    ): Result<MediaUploadResult> = runCatching {
        MediaUploadPolicy.canUserPerformUpload(
            action = MediaUploadPolicy.UploadAction.SPONSORED_AD_VIDEO,
            isAdmin = isAdmin
        ).getOrThrow()
        val validated = ImageWebPCompressor.validateAdminVideo(context, uri).getOrThrow()
        mediaStorage.uploadSponsoredAdVideo(
            validatedVideo = validated,
            isAdmin = isAdmin,
            adId = adId
        ).getOrThrow()
    }

    suspend fun fetchMediaStorageStatus(isAdmin: Boolean): Result<MediaStorageStatus> {
        return mediaStorage.fetchStorageStatus(isAdmin)
    }
}

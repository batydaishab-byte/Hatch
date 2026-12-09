package com.hatch.marketplace.data.media

import com.hatch.marketplace.data.repository.ListingPublishValidator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class R2MediaServiceTest {

    private class FakeTokenProvider(
        private val tokenForRefresh: (Boolean) -> String? = { "firebase-jwt-token-123" }
    ) : FirebaseIdTokenProvider {
        val calls = mutableListOf<Boolean>()
        override suspend fun getIdToken(forceRefresh: Boolean): String? {
            calls.add(forceRefresh)
            return tokenForRefresh(forceRefresh)
        }
    }

    private class FakeR2HttpClient(
        private val onGet: (url: String) -> R2HttpResponse = { _ ->
            R2HttpResponse(
                code = 200,
                body = """{"status":"ok","provider":"cloudflare_r2","projectId":"rare-lambda-l7cdj"}"""
            )
        },
        private val onPost: (url: String, bearer: String, jsonBody: String) -> R2HttpResponse = { _, _, _ ->
            R2HttpResponse(
                code = 200,
                body = """
                    {
                      "provider": "cloudflare_r2",
                      "uploadUrl": "https://r2-presigned.example.com/upload?sig=abc",
                      "publicUrl": "https://media.hatch-market.example/products/u1/item.webp",
                      "objectKey": "products/u1/item.webp",
                      "contentType": "image/webp"
                    }
                """.trimIndent()
            )
        },
        private val onPut: (url: String, bytes: ByteArray, contentType: String, headers: Map<String, String>) -> R2HttpResponse = { _, _, _, _ ->
            R2HttpResponse(code = 200, body = "")
        }
    ) : R2HttpClient {
        data class PostCall(val url: String, val bearer: String, val jsonBody: String)
        data class PutCall(val url: String, val bytes: ByteArray, val contentType: String, val headers: Map<String, String>)

        val getCalls = mutableListOf<String>()
        val postCalls = mutableListOf<PostCall>()
        val putCalls = mutableListOf<PutCall>()

        override suspend fun getJson(url: String): R2HttpResponse {
            getCalls.add(url)
            return onGet(url)
        }

        override suspend fun postJson(url: String, bearerToken: String, jsonBody: String): R2HttpResponse {
            postCalls.add(PostCall(url, bearerToken, jsonBody))
            return onPost(url, bearerToken, jsonBody)
        }

        override suspend fun putBytes(
            url: String,
            bytes: ByteArray,
            contentType: String,
            extraHeaders: Map<String, String>
        ): R2HttpResponse {
            putCalls.add(PutCall(url, bytes, contentType, extraHeaders))
            return onPut(url, bytes, contentType, extraHeaders)
        }
    }

    private fun sampleImageRequest(
        action: MediaUploadPolicy.UploadAction = MediaUploadPolicy.UploadAction.PRODUCT_IMAGE,
        isAdmin: Boolean = false
    ) = MediaUploadRequest(
        action = action,
        bytes = byteArrayOf(1, 2, 3, 4),
        mimeType = "image/webp",
        fileName = "sample.webp",
        contextId = "ctx_1",
        isAdmin = isAdmin
    )

    @Test
    fun r2IsTheSoleStorageProviderImplementation() = runTest {
        val http = FakeR2HttpClient()
        val service: MediaStorageService = R2MediaService(
            tokenProvider = FakeTokenProvider(),
            httpClient = http,
            workerBaseUrl = "https://worker.hatch.example"
        )
        assertEquals(MediaStorageProvider.CLOUDFLARE_R2, service.provider)
        assertTrue(service.isConfigured())

        val status = service.fetchStorageStatus(isAdmin = true).getOrThrow()
        assertEquals(R2ConnectionState.CONNECTED, status.connectionState)
        assertEquals(listOf("https://worker.hatch.example/health"), http.getCalls)
        assertTrue(status.workerConfigured)
        assertTrue(status.videoUploadsEnabled)
    }

    @Test
    fun fetchStorageStatusVerifiesHealthEndpointAndPreservesAdminVideoGate() = runTest {
        val http = FakeR2HttpClient(
            onGet = {
                R2HttpResponse(
                    code = 200,
                    body = """{"status":"ok","provider":"cloudflare_r2","projectId":"rare-lambda-l7cdj"}"""
                )
            }
        )
        val service = R2MediaService(
            tokenProvider = FakeTokenProvider(),
            httpClient = http,
            workerBaseUrl = "https://worker.hatch.example/"
        )

        val nonAdminStatus = service.fetchStorageStatus(isAdmin = false).getOrThrow()
        assertEquals(R2ConnectionState.CONNECTED, nonAdminStatus.connectionState)
        assertTrue(nonAdminStatus.workerConfigured)
        assertFalse(nonAdminStatus.videoUploadsEnabled)

        val adminStatus = service.fetchStorageStatus(isAdmin = true).getOrThrow()
        assertEquals(R2ConnectionState.CONNECTED, adminStatus.connectionState)
        assertTrue(adminStatus.workerConfigured)
        assertTrue(adminStatus.videoUploadsEnabled)
        assertEquals(
            listOf("https://worker.hatch.example/health", "https://worker.hatch.example/health"),
            http.getCalls
        )
    }

    @Test
    fun fetchStorageStatusReturnsConfiguredNotVerifiedWhenHealthFailsOrIsInvalid() = runTest {
        val failingClients = listOf(
            FakeR2HttpClient(onGet = { throw IOException("Network unreachable") }),
            FakeR2HttpClient(onGet = { R2HttpResponse(code = 503, body = """{"status":"ok","provider":"cloudflare_r2"}""") }),
            FakeR2HttpClient(onGet = { R2HttpResponse(code = 201, body = """{"status":"ok","provider":"cloudflare_r2"}""") }),
            FakeR2HttpClient(onGet = { R2HttpResponse(code = 200, body = "not-json") }),
            FakeR2HttpClient(onGet = { R2HttpResponse(code = 200, body = """{"status":"degraded","provider":"cloudflare_r2"}""") }),
            FakeR2HttpClient(onGet = { R2HttpResponse(code = 200, body = """{"status":"ok","provider":"cloudinary"}""") })
        )

        failingClients.forEach { http ->
            val service = R2MediaService(
                tokenProvider = FakeTokenProvider(),
                httpClient = http,
                workerBaseUrl = "https://worker.hatch.example"
            )
            val status = service.fetchStorageStatus(isAdmin = true).getOrThrow()
            assertEquals(R2ConnectionState.CONFIGURED_NOT_VERIFIED, status.connectionState)
            assertTrue(status.workerConfigured)
            assertTrue(status.videoUploadsEnabled)
            assertEquals(listOf("https://worker.hatch.example/health"), http.getCalls)
        }
    }

    @Test
    fun rejectsUploadAndReportsNotConfiguredWhenWorkerUrlIsEmptyOrInvalid() = runTest {
        val http = FakeR2HttpClient()
        val token = FakeTokenProvider()

        val emptyUrlService = R2MediaService(token, http, workerBaseUrl = "")
        assertFalse(emptyUrlService.isConfigured())
        val emptyStatus = emptyUrlService.fetchStorageStatus(isAdmin = true).getOrThrow()
        assertEquals(R2ConnectionState.NOT_CONFIGURED, emptyStatus.connectionState)
        assertFalse(emptyStatus.workerConfigured)
        assertFalse(emptyStatus.videoUploadsEnabled)
        assertTrue(http.getCalls.isEmpty())

        val emptyResult = emptyUrlService.uploadMedia(sampleImageRequest())
        assertTrue(emptyResult.isFailure)
        assertTrue(emptyResult.exceptionOrNull()?.message.orEmpty().contains("MEDIA_SIGNER_URL"))
        assertTrue(http.postCalls.isEmpty())
        assertTrue(http.putCalls.isEmpty())

        val httpUrlService = R2MediaService(token, http, workerBaseUrl = "http://worker.hatch.example")
        assertFalse(httpUrlService.isConfigured())
        assertEquals(
            R2ConnectionState.NOT_CONFIGURED,
            httpUrlService.fetchStorageStatus(isAdmin = false).getOrThrow().connectionState
        )
        assertTrue(http.getCalls.isEmpty())
        val httpResult = httpUrlService.uploadMedia(sampleImageRequest())
        assertTrue(httpResult.isFailure)
        assertTrue(http.postCalls.isEmpty())

        val malformedWorkerUrl = R2MediaService(token, http, workerBaseUrl = "https://user@worker.hatch.example?x=1")
        assertFalse(malformedWorkerUrl.isConfigured())
    }

    @Test
    fun rejectsUploadWhenFirebaseIdTokenIsMissing() = runTest {
        val http = FakeR2HttpClient()
        val missingToken = FakeTokenProvider { null }
        val service = R2MediaService(missingToken, http, workerBaseUrl = "https://worker.hatch.example")

        val result = service.uploadMedia(sampleImageRequest())

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("Firebase ID token"))
        assertTrue(http.postCalls.isEmpty())
        assertTrue(http.putCalls.isEmpty())
    }

    @Test
    fun sendsAuthorizationBearerTokenAndPresignedPutAndReturnsPublicUrlAndObjectKey() = runTest {
        val http = FakeR2HttpClient()
        val token = FakeTokenProvider { "jwt-abc-999" }
        val service = R2MediaService(token, http, workerBaseUrl = "https://worker.hatch.example/")

        val result = service.uploadMedia(sampleImageRequest())

        assertTrue(result.isSuccess)
        val uploaded = result.getOrThrow()
        assertEquals("cloudflare_r2", uploaded.provider)
        assertEquals("https://media.hatch-market.example/products/u1/item.webp", uploaded.publicUrl)
        assertEquals("products/u1/item.webp", uploaded.objectKey)
        assertEquals("image/webp", uploaded.mediaType)
        assertEquals(MediaVisibility.PUBLIC_CDN, uploaded.visibility)

        assertEquals(1, http.postCalls.size)
        assertEquals("https://worker.hatch.example/media/presign-upload", http.postCalls[0].url)
        assertEquals("jwt-abc-999", http.postCalls[0].bearer)
        assertTrue(http.postCalls[0].jsonBody.contains("\"provider\":\"cloudflare_r2\""))
        assertTrue(http.postCalls[0].jsonBody.contains("\"action\":\"PRODUCT_IMAGE\""))

        assertEquals(1, http.putCalls.size)
        assertEquals("https://r2-presigned.example.com/upload?sig=abc", http.putCalls[0].url)
        assertEquals("image/webp", http.putCalls[0].contentType)
    }

    @Test
    fun retriesWithRefreshedFirebaseIdTokenWhenWorkerReturns401() = runTest {
        val token = FakeTokenProvider { refresh -> if (refresh) "fresh-jwt-2" else "stale-jwt-1" }
        var attempts = 0
        val http = FakeR2HttpClient(
            onPost = { _, _, _ ->
                attempts++
                if (attempts == 1) {
                    R2HttpResponse(401, "Expired token")
                } else {
                    R2HttpResponse(
                        200,
                        """{"provider":"cloudflare_r2","uploadUrl":"https://r2.example/put","publicUrl":"https://media.hatch.example/a.webp","objectKey":"products/u1/a.webp"}"""
                    )
                }
            }
        )
        val service = R2MediaService(token, http, "https://worker.hatch.example")

        val result = service.uploadMedia(sampleImageRequest())

        assertTrue(result.isSuccess)
        assertEquals(listOf(false, true), token.calls)
        assertEquals(listOf("stale-jwt-1", "fresh-jwt-2"), http.postCalls.map { it.bearer })
    }

    @Test
    fun privateVisibilityFlagIsPreservedAndExcludedFromPublicCdnPolicy() = runTest {
        val http = FakeR2HttpClient(
            onPost = { _, _, _ ->
                R2HttpResponse(
                    code = 200,
                    body = """
                        {
                          "provider": "cloudflare_r2",
                          "uploadUrl": "https://r2-presigned.example.com/private-put",
                          "publicUrl": "https://worker.hatch.example/media/private/verification/u1/doc.webp",
                          "objectKey": "private/verification/u1/doc.webp"
                        }
                    """.trimIndent()
                )
            }
        )
        val service = R2MediaService(FakeTokenProvider(), http, "https://worker.hatch.example")

        val privateVisibility = MediaUploadPolicy.visibilityForVerificationDocument()
        assertEquals(MediaVisibility.PRIVATE_AUTHENTICATED, privateVisibility)
        assertFalse(MediaUploadPolicy.isPublicCdnAllowed(privateVisibility))

        val result = service.uploadMedia(
            sampleImageRequest().copy(visibility = privateVisibility)
        )

        assertTrue(result.isSuccess)
        val uploaded = result.getOrThrow()
        assertEquals(MediaVisibility.PRIVATE_AUTHENTICATED, uploaded.visibility)
        assertTrue(http.postCalls[0].jsonBody.contains("\"visibility\":\"private_authenticated\""))
    }

    @Test
    fun handlesPresignAuthorizationFailureWithoutCallingPut() = runTest {
        val http = FakeR2HttpClient(
            onPost = { _, _, _ -> R2HttpResponse(code = 403, body = "Forbidden: account suspended") }
        )
        val service = R2MediaService(FakeTokenProvider(), http, "https://worker.hatch.example")

        val result = service.uploadMedia(sampleImageRequest())

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("403"))
        assertTrue(http.putCalls.isEmpty())
    }

    @Test
    fun handlesHttpPutFailureAndNeverReportsFakeSuccess() = runTest {
        val http = FakeR2HttpClient(
            onPut = { _, _, _, _ -> R2HttpResponse(code = 500, body = "R2 internal error") }
        )
        val service = R2MediaService(FakeTokenProvider(), http, "https://worker.hatch.example")

        val result = service.uploadMedia(sampleImageRequest())

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("500"))
        assertEquals(1, http.postCalls.size)
        assertEquals(1, http.putCalls.size)

        val ioFailHttp = FakeR2HttpClient(
            onPut = { _, _, _, _ -> throw IOException("Socket closed") }
        )
        val ioService = R2MediaService(FakeTokenProvider(), ioFailHttp, "https://worker.hatch.example")
        val ioResult = ioService.uploadMedia(sampleImageRequest())
        assertTrue(ioResult.isFailure)
    }

    @Test
    fun rejectsIncompleteOrMismatchedWorkerResponses() = runTest {
        val incompleteBodies = listOf(
            """{"provider":"cloudflare_r2","uploadUrl":"","publicUrl":"https://media.example/a.webp","objectKey":"a.webp"}""",
            """{"provider":"cloudflare_r2","uploadUrl":"http://insecure.example/put","publicUrl":"https://media.example/a.webp","objectKey":"a.webp"}""",
            """{"provider":"cloudflare_r2","uploadUrl":"https://r2.example/put","publicUrl":"","objectKey":"a.webp"}""",
            """{"provider":"cloudflare_r2","uploadUrl":"https://r2.example/put","publicUrl":"https://media.example/a.webp","objectKey":""}""",
            """{"provider":"cloudflare_r2","uploadUrl":"https://r2.example/put","publicUrl":"https://media.example/a.webp","objectKey":"../secret.webp"}""",
            """{"provider":"cloudinary","uploadUrl":"https://r2.example/put","publicUrl":"https://media.example/a.webp","objectKey":"a.webp"}"""
        )

        incompleteBodies.forEach { badJson ->
            val http = FakeR2HttpClient(onPost = { _, _, _ -> R2HttpResponse(200, badJson) })
            val service = R2MediaService(FakeTokenProvider(), http, "https://worker.hatch.example")
            val result = service.uploadMedia(sampleImageRequest())
            assertTrue("Expected failure for incomplete/invalid worker payload: $badJson", result.isFailure)
            assertTrue("HTTP PUT must not run for invalid ticket: $badJson", http.putCalls.isEmpty())
        }
    }

    @Test
    fun uploadsProductFullImageAndThumbnailTogetherWithObjectKeys() = runTest {
        var counter = 0
        val http = FakeR2HttpClient(
            onPost = { _, _, _ ->
                counter++
                if (counter == 1) {
                    R2HttpResponse(
                        200,
                        """{"provider":"cloudflare_r2","uploadUrl":"https://r2.example/put-full","publicUrl":"https://media.hatch.example/products/u1/full.webp","objectKey":"products/u1/full.webp"}"""
                    )
                } else {
                    R2HttpResponse(
                        200,
                        """{"provider":"cloudflare_r2","uploadUrl":"https://r2.example/put-thumb","publicUrl":"https://media.hatch.example/products/u1/thumb.webp","objectKey":"products/u1/thumb.webp"}"""
                    )
                }
            }
        )
        val service = R2MediaService(FakeTokenProvider(), http, "https://worker.hatch.example")
        val media = CompressedProductMedia(
            fullWebpBytes = byteArrayOf(1, 2, 3),
            thumbnailWebpBytes = byteArrayOf(4, 5),
            fullWidth = 1000,
            fullHeight = 800
        )

        val result = service.uploadProductImageWithThumbnail(media, contextId = "u1")

        assertTrue(result.isSuccess)
        val uploaded = result.getOrThrow()
        assertEquals("cloudflare_r2", uploaded.provider)
        assertEquals("https://media.hatch.example/products/u1/full.webp", uploaded.publicUrl)
        assertEquals("products/u1/full.webp", uploaded.objectKey)
        assertEquals("https://media.hatch.example/products/u1/thumb.webp", uploaded.thumbnailUrl)
        assertEquals("products/u1/thumb.webp", uploaded.thumbnailObjectKey)
        assertEquals(2, http.postCalls.size)
        assertEquals(2, http.putCalls.size)
    }

    @Test
    fun blocksRegularUserFromUploadingSponsoredAdVideo() = runTest {
        val http = FakeR2HttpClient()
        val service = R2MediaService(FakeTokenProvider(), http, "https://worker.hatch.example")
        val video = ValidatedAdVideo(
            videoBytes = byteArrayOf(1, 2, 3, 4),
            durationMs = 5_000L,
            mimeType = "video/mp4"
        )

        val result = service.uploadSponsoredAdVideo(video, isAdmin = false, adId = "ad_1")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is SecurityException)
        assertTrue(http.postCalls.isEmpty())
        assertTrue(http.putCalls.isEmpty())
    }

    @Test
    fun preservesLegacyExternalHttpsImageUrlsWithoutCloudinaryOrWorker() {
        val externalUrl = "https://images.unsplash.com/photo-1511707171634-5f897ff02aa9?auto=format&fit=crop&w=800&q=80"
        assertTrue(ListingPublishValidator.isValidHttpsImageUrl(externalUrl))

        val draftResult = ListingPublishValidator.validateDraft(
            title = "هاتف سامسونج نظيف",
            description = "جهاز بحالة ممتازة مع الكرتونة",
            priceText = "250000",
            originalPriceText = "",
            city = "الخرطوم (ولاية الخرطوم)",
            localImageCount = 0,
            remoteUrls = listOf(externalUrl),
            pendingUrlInput = "",
            paymentMethods = listOf("bankak"),
            signerReady = false,
            isArabic = true
        )
        assertTrue(draftResult.isValid)
        assertEquals(listOf(externalUrl), draftResult.resolvedRemoteUrls)
    }
}

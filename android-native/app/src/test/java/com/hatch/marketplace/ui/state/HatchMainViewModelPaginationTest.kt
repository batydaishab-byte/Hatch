package com.hatch.marketplace.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.google.firebase.Timestamp
import com.hatch.marketplace.data.model.AccountType
import com.hatch.marketplace.data.model.AppLanguage
import com.hatch.marketplace.data.model.Product
import com.hatch.marketplace.data.model.PublicUser
import com.hatch.marketplace.data.model.UserStatus
import com.hatch.marketplace.data.remote.FirebaseClientsHolder
import com.hatch.marketplace.data.repository.AuthRepository
import com.hatch.marketplace.data.repository.FakeAuthSessionGateway
import com.hatch.marketplace.data.repository.NoOpAuthSessionLogger
import com.hatch.marketplace.data.repository.ProductPageResult
import com.hatch.marketplace.data.repository.ProductRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HatchMainViewModelPaginationTest {

    private val mainDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleProduct(index: Int, titleAr: String = "منتج رقم $index"): Product = Product(
        id = "prod_$index",
        titleAr = titleAr,
        titleEn = "Item $index",
        descriptionAr = "وصف تفصيلي للمنتج رقم $index",
        price = 100_000.0 + index * 1_000.0,
        category = "phones",
        condition = "good",
        city = "الخرطوم (ولاية الخرطوم)",
        sellerId = "seller_${index % 3}",
        sellerName = "بائع $index",
        status = "active",
        createdAt = Timestamp(1_700_000_000L - index * 60L, 0)
    )

    private fun createViewModel(
        scope: kotlinx.coroutines.CoroutineScope,
        observeCommercialProfiles: (Boolean) -> kotlinx.coroutines.flow.Flow<List<PublicUser>> = { flowOf(emptyList()) },
        observeProductsPage: (String?, Boolean, Int) -> kotlinx.coroutines.flow.Flow<ProductPageResult>
    ): Pair<ViewModelStore, HatchMainViewModel> {
        val gateway = FakeAuthSessionGateway()
        val authRepo = AuthRepository(
            clients = FirebaseClientsHolder(app = null, auth = null, firestore = null),
            gateway = gateway,
            sessionScope = scope,
            logger = NoOpAuthSessionLogger,
            stopTimeoutMillis = 0L
        )
        val streams = HatchViewModelStreams(
            observeProductsPage = observeProductsPage,
            observeCommercialProfiles = observeCommercialProfiles,
            languageOverrideFlow = flowOf(AppLanguage.AR)
        )
        val store = ViewModelStore()
        val vm = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = HatchMainViewModel(
                    authRepo = authRepo,
                    productRepo = null,
                    interactionRepo = null,
                    chatRepo = null,
                    monetizationRepo = null,
                    prefs = null,
                    streams = streams
                ) as T
            }
        )[HatchMainViewModel::class.java]
        return store to vm
    }

    @Test
    fun loadMoreProductsExpandsLimitBy20DeduplicatesInFlightCallsAndStopsWhenHasMoreFalse() = runTest(mainDispatcher) {
        val observedLimits = mutableListOf<Int>()
        val page40Deferred = CompletableDeferred<ProductPageResult>()
        val first20 = (1..20).map { sampleProduct(it) }
        val total35 = (1..35).map { sampleProduct(it) }

        val (store, vm) = createViewModel(backgroundScope) { _, _, limit ->
            observedLimits.add(limit)
            flow {
                when (limit) {
                    20 -> emit(ProductPageResult(products = first20, hasMore = true, requestedLimit = 20))
                    40 -> emit(page40Deferred.await())
                    else -> emit(ProductPageResult(products = total35, hasMore = false, requestedLimit = limit))
                }
            }
        }
        val uiJob = launch { vm.uiState.collect {} }
        try {
            runCurrent()
            assertEquals(listOf(ProductRepository.PAGE_SIZE), observedLimits)
            assertEquals(20, vm.uiState.value.products.size)
            assertEquals(20, vm.uiState.value.productsLimit)
            assertTrue(vm.uiState.value.hasMoreProducts)
            assertFalse(vm.uiState.value.isLoadingMore)

            // First loadMore expands limit from 20 to 40
            vm.loadMoreProducts()
            runCurrent()
            assertEquals(listOf(20, 40), observedLimits)
            assertTrue(vm.uiState.value.isLoadingMore)

            // Duplicate call while isLoadingMore == true must be ignored
            vm.loadMoreProducts()
            runCurrent()
            assertEquals(listOf(20, 40), observedLimits)

            // Complete 40-limit page with 35 total items -> hasMore becomes false
            page40Deferred.complete(ProductPageResult(products = total35, hasMore = false, requestedLimit = 40))
            runCurrent()
            advanceUntilIdle()

            assertEquals(35, vm.uiState.value.products.size)
            assertEquals(40, vm.uiState.value.productsLimit)
            assertFalse(vm.uiState.value.isLoadingMore)
            assertFalse(vm.uiState.value.hasMoreProducts)

            // Subsequent loadMore when hasMore == false must be ignored
            vm.loadMoreProducts()
            runCurrent()
            assertEquals(listOf(20, 40), observedLimits)
        } finally {
            uiJob.cancel()
            store.clear()
        }
    }

    @Test
    fun updateSearchQueryAppliesDebounceWithoutExtraReadsAndFiltersInMemory() = runTest(mainDispatcher) {
        val observedLimits = mutableListOf<Int>()
        val catalog = (1..20).map { idx ->
            val title = if (idx <= 3) "آيفون 15 برو رقم $idx" else "جهاز لابتوب ديل رقم $idx"
            sampleProduct(idx, titleAr = title)
        }

        val (store, vm) = createViewModel(backgroundScope) { _, _, limit ->
            observedLimits.add(limit)
            flowOf(ProductPageResult(products = catalog, hasMore = true, requestedLimit = limit))
        }
        val uiJob = launch { vm.uiState.collect {} }
        try {
            runCurrent()
            assertEquals(20, vm.uiState.value.filteredMarketProducts.size)
            assertEquals(listOf(20), observedLimits)

            // Rapid typing resets debounce timer and triggers zero extra queries
            vm.updateSearchQuery("آي")
            advanceTimeBy(250L)
            runCurrent()
            assertEquals("", vm.uiState.value.filter.searchQuery)
            assertEquals(20, vm.uiState.value.filteredMarketProducts.size)

            vm.updateSearchQuery("آيفون")
            advanceTimeBy(300L)
            runCurrent()
            assertEquals("", vm.uiState.value.filter.searchQuery)

            // Once 450ms elapses after final keystroke, filter applies in memory
            advanceTimeBy(200L)
            runCurrent()
            assertEquals("آيفون", vm.uiState.value.filter.searchQuery)
            assertEquals(3, vm.uiState.value.filteredMarketProducts.size)
            assertEquals(listOf(20), observedLimits)

            // Immediate clear applies synchronously without debounce delay
            vm.updateSearchQuery("", immediate = true)
            runCurrent()
            assertEquals("", vm.uiState.value.filter.searchQuery)
            assertEquals(20, vm.uiState.value.filteredMarketProducts.size)
            assertEquals(listOf(20), observedLimits)
        } finally {
            uiJob.cancel()
            store.clear()
        }
    }

    @Test
    fun swipeDeckPrefetchLoadsNextBatchAndKeepsPassedCardsExcluded() = runTest(mainDispatcher) {
        val first20 = (1..20).map { sampleProduct(it) }
        val nextBatch = (1..30).map { sampleProduct(it) }

        val (store, vm) = createViewModel(backgroundScope) { _, _, limit ->
            if (limit <= 20) {
                flowOf(ProductPageResult(products = first20, hasMore = true, requestedLimit = 20))
            } else {
                flowOf(ProductPageResult(products = nextBatch, hasMore = false, requestedLimit = limit))
            }
        }
        val uiJob = launch { vm.uiState.collect {} }
        try {
            runCurrent()
            assertEquals(20, vm.uiState.value.swipeDeckProducts.size)

            // Swipe first 17 cards until 3 remain
            first20.take(17).forEach { vm.browseNextSwipeCard(it) }
            runCurrent()
            assertEquals(3, vm.uiState.value.swipeDeckProducts.size)
            assertTrue(vm.uiState.value.hasMoreProducts)

            // Low-card prefetch triggers next 20 batch while preserving passedProductIds
            vm.loadMoreProducts()
            runCurrent()
            advanceUntilIdle()

            assertEquals(13, vm.uiState.value.swipeDeckProducts.size)
            assertFalse(vm.uiState.value.hasMoreProducts)
            assertFalse(vm.uiState.value.isLoadingMore)
            assertTrue(vm.uiState.value.swipeDeckProducts.none { it.id == "prod_1" })
        } finally {
            uiJob.cancel()
            store.clear()
        }
    }

    @Test
    fun searchMatchesCommercialStoresAndCompaniesLocallyWhilePreserving20ProductPagination() = runTest(mainDispatcher) {
        val observedProductLimits = mutableListOf<Int>()
        var commercialObserverCalls = 0

        val storeUser = PublicUser(
            uid = "store_nile",
            name = "متجر النيل",
            city = "الخرطوم",
            accountType = AccountType.STORE.wireValue,
            businessLogo = "https://example.com/nile.png",
            status = UserStatus.ACTIVE.wireValue
        )
        val companyUser = PublicUser(
            uid = "comp_solar",
            name = "شركة النور للطاقة",
            city = "بورتسودان",
            accountType = AccountType.COMPANY.wireValue,
            businessLogo = "https://example.com/solar.png",
            status = UserStatus.ACTIVE.wireValue
        )
        val catalog20 = (1..20).map { idx ->
            when (idx) {
                1 -> sampleProduct(idx, titleAr = "آيفون 15 برو").copy(sellerId = "store_nile", sellerName = "متجر النيل")
                2 -> sampleProduct(idx, titleAr = "سماعة بلوتوث").copy(sellerId = "store_nile", sellerName = "متجر النيل")
                else -> sampleProduct(idx, titleAr = "جهاز منزلي رقم $idx")
            }
        }

        val (store, vm) = createViewModel(
            scope = backgroundScope,
            observeCommercialProfiles = {
                commercialObserverCalls++
                flowOf(listOf(storeUser, companyUser))
            }
        ) { _, _, limit ->
            observedProductLimits.add(limit)
            flowOf(ProductPageResult(products = catalog20, hasMore = true, requestedLimit = limit))
        }
        val uiJob = launch { vm.uiState.collect {} }
        try {
            runCurrent()
            // Initial state keeps exact 20-product limit and hides commercial section when search is blank
            assertEquals(listOf(20), observedProductLimits)
            assertEquals(1, commercialObserverCalls)
            assertEquals(20, vm.uiState.value.products.size)
            assertEquals(20, vm.uiState.value.filteredMarketProducts.size)
            assertEquals(20, vm.uiState.value.productsLimit)
            assertTrue(vm.uiState.value.matchingCommercialAccounts.isEmpty())

            // 1 & 4. Matching store name with products -> store + products both appear; tapping opens BusinessProfile
            vm.updateSearchQuery("متجر النيل", immediate = true)
            runCurrent()
            assertEquals(listOf("store_nile"), vm.uiState.value.matchingCommercialAccounts.map { it.uid })
            assertEquals(listOf("prod_1", "prod_2"), vm.uiState.value.filteredMarketProducts.map { it.id })
            vm.openBusinessProfile(vm.uiState.value.matchingCommercialAccounts.first().uid)
            runCurrent()
            assertEquals("store_nile", vm.uiState.value.selectedBusinessSellerId)
            vm.closeBusinessProfile()

            // 2. Matching company name -> company appears
            vm.updateSearchQuery("النور", immediate = true)
            runCurrent()
            assertEquals(listOf("comp_solar"), vm.uiState.value.matchingCommercialAccounts.map { it.uid })

            // 3. Non-matching search -> commercial section stays empty
            vm.updateSearchQuery("اسم غير موجود إطلاقاً", immediate = true)
            runCurrent()
            assertTrue(vm.uiState.value.matchingCommercialAccounts.isEmpty())

            // 5. Product-only search -> only products appear, no commercial cards
            vm.updateSearchQuery("آيفون", immediate = true)
            runCurrent()
            assertTrue(vm.uiState.value.matchingCommercialAccounts.isEmpty())
            assertEquals(listOf("prod_1"), vm.uiState.value.filteredMarketProducts.map { it.id })

            // 6. Clearing search restores full 20-product catalog with zero extra product or commercial queries
            vm.updateSearchQuery("", immediate = true)
            runCurrent()
            assertEquals(20, vm.uiState.value.filteredMarketProducts.size)
            assertEquals(listOf(20), observedProductLimits)
            assertEquals(1, commercialObserverCalls)
        } finally {
            uiJob.cancel()
            store.clear()
        }
    }

    @Test
    fun instantSearchSuggestionsUpdatePerCharacterExcludeStoresAndPreservePaginationAndSearch() = runTest(mainDispatcher) {
        val observedProductLimits = mutableListOf<Int>()
        var commercialObserverCalls = 0
        val secondPageDeferred = CompletableDeferred<ProductPageResult>()

        val storeUser = PublicUser(
            uid = "store_iphone",
            name = "متجر آيفون السودان",
            city = "الخرطوم",
            accountType = AccountType.STORE.wireValue,
            businessLogo = "https://example.com/store-logo.png",
            status = UserStatus.ACTIVE.wireValue
        )
        val companyUser = PublicUser(
            uid = "comp_iphone",
            name = "شركة النخبة للهواتف",
            city = "بحري",
            accountType = AccountType.COMPANY.wireValue,
            businessLogo = "https://example.com/company-logo.png",
            status = UserStatus.ACTIVE.wireValue
        )

        val first20 = (1..20).map { idx ->
            when (idx) {
                1 -> sampleProduct(idx, titleAr = "آيفون 15 برو").copy(
                    images = listOf("https://example.com/p1.webp"),
                    price = 4_500_000.0
                )
                2 -> sampleProduct(idx, titleAr = "آيفون 14").copy(
                    images = listOf("https://example.com/p2.webp"),
                    price = 3_100_000.0
                )
                3 -> sampleProduct(idx, titleAr = "آيفون 14").copy( // duplicate title to verify deduplication
                    images = listOf("https://example.com/p3.webp"),
                    price = 3_200_000.0
                )
                4 -> sampleProduct(idx, titleAr = "هاتف سامسونج S24").copy(
                    descriptionAr = "مقارنة مع آيفون في البطارية",
                    sellerId = "store_iphone",
                    sellerName = "متجر آيفون السودان"
                )
                else -> sampleProduct(idx, titleAr = "جهاز منزلي رقم $idx")
            }
        }
        val next30 = first20 + (21..30).map { sampleProduct(it, titleAr = "منتج إضافي $it") }

        val (store, vm) = createViewModel(
            scope = backgroundScope,
            observeCommercialProfiles = {
                commercialObserverCalls++
                flowOf(listOf(storeUser, companyUser))
            }
        ) { _, _, limit ->
            observedProductLimits.add(limit)
            flow {
                if (limit <= 20) {
                    emit(ProductPageResult(products = first20, hasMore = true, requestedLimit = 20))
                } else {
                    emit(secondPageDeferred.await())
                }
            }
        }
        val uiJob = launch { vm.uiState.collect {} }
        try {
            runCurrent()
            // 9. Initial 20-product batch preserved & suggestions closed initially
            assertEquals(listOf(20), observedProductLimits)
            assertEquals(1, commercialObserverCalls)
            assertEquals(20, vm.uiState.value.products.size)
            assertEquals(20, vm.uiState.value.productsLimit)
            assertFalse(vm.uiState.value.isSearchSuggestionsVisible)
            assertTrue(vm.uiState.value.searchSuggestions.isEmpty())

            // 1, 2, 3, 8. Typing updates plain-text product suggestions per character immediately,
            // prevents stale older-query suggestions, deduplicates names, and excludes stores/companies.
            vm.updateSearchQuery("آي")
            runCurrent()
            assertTrue(vm.uiState.value.isSearchSuggestionsVisible)
            assertEquals(listOf("آيفون 14", "آيفون 15 برو"), vm.uiState.value.searchSuggestions)
            assertTrue(vm.uiState.value.searchSuggestions.none { it.contains("متجر") || it.contains("شركة") })
            assertTrue(vm.uiState.value.searchSuggestions.none { it.contains("http") || it.contains("ج.س") })

            // Continuing to type narrows suggestions immediately with zero stale results and zero extra queries
            vm.updateSearchQuery("آيفون 15")
            runCurrent()
            assertTrue(vm.uiState.value.isSearchSuggestionsVisible)
            assertEquals(listOf("آيفون 15 برو"), vm.uiState.value.searchSuggestions)
            assertEquals(listOf(20), observedProductLimits)
            assertEquals(1, commercialObserverCalls)

            // 4. Non-matching query returns empty suggestions cleanly
            vm.updateSearchQuery("كلمة لا تطابق شيئاً")
            runCurrent()
            assertTrue(vm.uiState.value.isSearchSuggestionsVisible)
            assertTrue(vm.uiState.value.searchSuggestions.isEmpty())

            // 5. Selecting a suggestion hides suggestions immediately, sets search text, and filters product cards
            vm.updateSearchQuery("آيفون")
            runCurrent()
            assertEquals(listOf("آيفون 14", "آيفون 15 برو"), vm.uiState.value.searchSuggestions)
            vm.selectSearchSuggestion("آيفون 15 برو")
            runCurrent()
            assertFalse(vm.uiState.value.isSearchSuggestionsVisible)
            assertTrue(vm.uiState.value.searchSuggestions.isEmpty())
            assertEquals("آيفون 15 برو", vm.uiState.value.filter.searchQuery)
            assertEquals(listOf("prod_1"), vm.uiState.value.filteredMarketProducts.map { it.id })

            // 6 & 7. Submitting search hides suggestions immediately, executes full search (description + seller + title),
            // and displays matching stores/companies in matchingCommercialAccounts above results
            vm.updateSearchQuery("آيفون")
            runCurrent()
            assertTrue(vm.uiState.value.isSearchSuggestionsVisible)
            vm.submitSearchQuery("آيفون")
            runCurrent()
            assertFalse(vm.uiState.value.isSearchSuggestionsVisible)
            assertTrue(vm.uiState.value.searchSuggestions.isEmpty())
            assertEquals("آيفون", vm.uiState.value.filter.searchQuery)
            // prod_1, prod_2, prod_3 (title match) AND prod_4 (description + sellerName match) all appear
            assertEquals(setOf("prod_1", "prod_2", "prod_3", "prod_4"), vm.uiState.value.filteredMarketProducts.map { it.id }.toSet())
            assertEquals(listOf("store_iphone"), vm.uiState.value.matchingCommercialAccounts.map { it.uid })

            // Also verify company matching on submit without polluting suggestions during typing
            vm.updateSearchQuery("النخبة")
            runCurrent()
            assertTrue(vm.uiState.value.isSearchSuggestionsVisible)
            assertTrue(vm.uiState.value.searchSuggestions.isEmpty()) // company must NOT appear in suggestions
            vm.submitSearchQuery("النخبة")
            runCurrent()
            assertFalse(vm.uiState.value.isSearchSuggestionsVisible)
            assertEquals(listOf("comp_iphone"), vm.uiState.value.matchingCommercialAccounts.map { it.uid })

            // Clearing text hides suggestions immediately and restores 20-product catalog
            vm.updateSearchQuery("آيف")
            runCurrent()
            assertTrue(vm.uiState.value.isSearchSuggestionsVisible)
            vm.updateSearchQuery("", immediate = true)
            runCurrent()
            assertFalse(vm.uiState.value.isSearchSuggestionsVisible)
            assertTrue(vm.uiState.value.searchSuggestions.isEmpty())
            assertEquals(20, vm.uiState.value.filteredMarketProducts.size)
            assertTrue(vm.uiState.value.matchingCommercialAccounts.isEmpty())

            // 10 & 11. Zero extra Firestore queries during all suggestion/search steps; pagination still advances 20 -> 40
            assertEquals(listOf(20), observedProductLimits)
            assertEquals(1, commercialObserverCalls)

            vm.loadMoreProducts()
            runCurrent()
            assertEquals(listOf(20, 40), observedProductLimits)
            secondPageDeferred.complete(ProductPageResult(products = next30, hasMore = false, requestedLimit = 40))
            runCurrent()
            advanceUntilIdle()
            assertEquals(30, vm.uiState.value.products.size)
            assertEquals(40, vm.uiState.value.productsLimit)
            assertFalse(vm.uiState.value.hasMoreProducts)
        } finally {
            uiJob.cancel()
            store.clear()
        }
    }
}

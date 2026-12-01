package com.hatch.marketplace.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Business
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.hatch.marketplace.data.model.AccountType
import com.hatch.marketplace.data.model.AdMobConfig
import com.hatch.marketplace.data.model.AppLanguage
import com.hatch.marketplace.data.model.CategoryId
import com.hatch.marketplace.data.model.HatchFormatters
import com.hatch.marketplace.data.model.MarketFilterState
import com.hatch.marketplace.data.model.Product
import com.hatch.marketplace.data.model.ProductCondition
import com.hatch.marketplace.data.model.PublicUser
import com.hatch.marketplace.data.model.SponsoredAdItem
import com.hatch.marketplace.data.model.SudaneseCities
import com.hatch.marketplace.data.model.displayLogoOrAvatar
import com.hatch.marketplace.data.model.resolvedAccountType
import com.hatch.marketplace.ui.components.AdMobNativeCard
import com.hatch.marketplace.ui.components.HatchCategoryIcons
import com.hatch.marketplace.ui.components.ProductCard
import com.hatch.marketplace.ui.i18n.HatchStrings
import com.hatch.marketplace.ui.theme.HatchAmber400
import com.hatch.marketplace.ui.theme.HatchAmber500
import com.hatch.marketplace.ui.theme.HatchBgDark
import com.hatch.marketplace.ui.theme.HatchBorderDark
import com.hatch.marketplace.ui.theme.HatchBorderSubtle
import com.hatch.marketplace.ui.theme.HatchCardElevated
import com.hatch.marketplace.ui.theme.HatchEmerald400
import com.hatch.marketplace.ui.theme.HatchRose500
import com.hatch.marketplace.ui.theme.HatchSurfaceDark
import com.hatch.marketplace.ui.theme.HatchTextMuted
import com.hatch.marketplace.ui.theme.HatchTextPrimary
import com.hatch.marketplace.ui.theme.HatchTextSecondary
import com.hatch.marketplace.ui.theme.HatchTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketBrowseScreen(
    products: List<Product>,
    matchingCommercialAccounts: List<PublicUser> = emptyList(),
    searchSuggestions: List<String> = emptyList(),
    isSearchSuggestionsVisible: Boolean = false,
    favoriteIds: Set<String>,
    filter: MarketFilterState,
    searchHistory: List<String>,
    sponsoredAds: List<SponsoredAdItem>,
    adConfig: AdMobConfig,
    isSignedIn: Boolean,
    isRefreshing: Boolean,
    isLoadingMore: Boolean = false,
    hasMore: Boolean = false,
    language: AppLanguage,
    strings: HatchStrings,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit = {},
    onUpdateFilter: ((MarketFilterState) -> MarketFilterState) -> Unit,
    onSearchQueryChange: ((String, Boolean) -> Unit)? = null,
    onSelectSearchSuggestion: ((String) -> Unit)? = null,
    onSubmitSearch: ((String) -> Unit)? = null,
    onSelectCity: (String) -> Unit,
    onCommitSearch: (String) -> Unit,
    onRemoveSearchHistory: (String) -> Unit,
    onClearSearchHistory: () -> Unit,
    onOpenProduct: (Product) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onOpenAuth: () -> Unit,
    onAdImpression: (String) -> Unit,
    onAdClick: (SponsoredAdItem) -> Unit,
    onOpenStoresDirectory: () -> Unit = {},
    onOpenCompaniesDirectory: () -> Unit = {},
    onOpenBusinessProfile: (String) -> Unit = {}
) {
    var showFilterSheet by remember { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }
    var searchInputFocused by remember { mutableStateOf(false) }
    var searchInput by rememberSaveable { mutableStateOf(filter.searchQuery) }
    val gridState = rememberLazyGridState()
    val focusManager = LocalFocusManager.current

    val latestHasMore by rememberUpdatedState(hasMore)
    val latestIsLoadingMore by rememberUpdatedState(isLoadingMore)
    val latestOnLoadMore by rememberUpdatedState(onLoadMore)
    val latestSearchQuery by rememberUpdatedState(filter.searchQuery)

    LaunchedEffect(filter.searchQuery) {
        if (searchInput != filter.searchQuery) {
            searchInput = filter.searchQuery
        }
    }

    LaunchedEffect(searchInput, onSearchQueryChange) {
        if (onSearchQueryChange == null && searchInput != filter.searchQuery) {
            delay(450L)
            onUpdateFilter { it.copy(searchQuery = searchInput) }
        }
    }

    LaunchedEffect(gridState) {
        snapshotFlow {
            val info = gridState.layoutInfo
            val total = info.totalItemsCount
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            Triple(lastVisible, total, latestSearchQuery.trim())
        }
            .distinctUntilChanged()
            .collect { (lastVisible, total, _) ->
                val prefetchThreshold = 4
                if (
                    total > 0 &&
                    lastVisible >= (total - 1 - prefetchThreshold).coerceAtLeast(0) &&
                    latestHasMore &&
                    !latestIsLoadingMore
                ) {
                    latestOnLoadMore()
                }
            }
    }

    val nativeAds = remember(sponsoredAds) {
        sponsoredAds.filter { it.isActive && (it.format == "native" || it.format == "all") }
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (!isSignedIn) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(HatchAmber500.copy(alpha = 0.12f))
                        .clickable { onOpenAuth() }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(strings.guestBrowseBanner, color = HatchAmber400, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(
                        text = strings.signInGoogle,
                        color = HatchBgDark,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(HatchAmber500)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val searchBorderColor = if (searchInputFocused) {
                    HatchAmber500.copy(alpha = 0.8f)
                } else {
                    HatchBorderDark
                }
                BasicTextField(
                    value = searchInput,
                    onValueChange = { q ->
                        searchInput = q
                        searchFocused = true
                        onSearchQueryChange?.invoke(q, q.isEmpty())
                    },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = HatchTextPrimary,
                        fontSize = 14.sp
                    ),
                    cursorBrush = SolidColor(HatchAmber500),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        if (onSubmitSearch != null) {
                            onSubmitSearch(searchInput)
                        } else if (onSearchQueryChange != null) {
                            onSearchQueryChange(searchInput, true)
                            onCommitSearch(searchInput)
                        } else {
                            onUpdateFilter { it.copy(searchQuery = searchInput) }
                            onCommitSearch(searchInput)
                        }
                        searchFocused = false
                        focusManager.clearFocus()
                    }),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(HatchSurfaceDark)
                        .border(1.dp, searchBorderColor, RoundedCornerShape(16.dp))
                        .onFocusChanged { focusState ->
                            searchInputFocused = focusState.isFocused
                            if (focusState.isFocused) {
                                searchFocused = true
                            }
                        },
                    decorationBox = { innerTextField ->
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = HatchTextMuted,
                                modifier = Modifier.size(16.dp)
                            )
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (searchInput.isEmpty()) {
                                    Text(
                                        text = strings.searchPlaceholder,
                                        color = Color(0xFF737373),
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                innerTextField()
                            }
                            if (searchInput.isNotEmpty()) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear",
                                    tint = HatchTextMuted,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable {
                                            searchInput = ""
                                            if (onSearchQueryChange != null) {
                                                onSearchQueryChange("", true)
                                            } else {
                                                onUpdateFilter { it.copy(searchQuery = "") }
                                            }
                                        }
                                )
                            }
                        }
                    }
                )

                Box {
                    IconButton(
                        onClick = { showFilterSheet = true },
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (filter.activeFilterCount > 0) HatchAmber500 else HatchSurfaceDark)
                            .border(1.dp, HatchBorderDark, RoundedCornerShape(14.dp))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = strings.filters,
                            tint = if (filter.activeFilterCount > 0) HatchBgDark else HatchAmber400
                        )
                    }
                    if (filter.activeFilterCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(HatchEmerald400),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(filter.activeFilterCount.toString(), color = HatchBgDark, fontSize = 10.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }

            if (isSearchSuggestionsVisible) {
                if (searchSuggestions.isNotEmpty()) {
                    ProductSearchSuggestionsList(
                        suggestions = searchSuggestions,
                        onSelectSuggestion = { suggestion ->
                            searchInput = suggestion
                            searchFocused = false
                            focusManager.clearFocus()
                            if (onSelectSearchSuggestion != null) {
                                onSelectSearchSuggestion(suggestion)
                            } else if (onSearchQueryChange != null) {
                                onSearchQueryChange(suggestion, true)
                                onCommitSearch(suggestion)
                            } else {
                                onUpdateFilter { it.copy(searchQuery = suggestion) }
                                onCommitSearch(suggestion)
                            }
                        },
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            } else {
                if (searchFocused && searchHistory.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(HatchSurfaceDark)
                            .border(1.dp, HatchBorderDark, RoundedCornerShape(12.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(strings.recentSearches, color = HatchTextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = strings.clearAll,
                                color = HatchAmber400,
                                fontSize = 11.sp,
                                modifier = Modifier.clickable {
                                    onClearSearchHistory()
                                    searchFocused = false
                                }
                            )
                        }
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            searchHistory.forEach { term ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(HatchCardElevated)
                                        .clickable {
                                            searchInput = term
                                            if (onSubmitSearch != null) {
                                                onSubmitSearch(term)
                                            } else if (onSearchQueryChange != null) {
                                                onSearchQueryChange(term, true)
                                            } else {
                                                onUpdateFilter { it.copy(searchQuery = term) }
                                            }
                                            searchFocused = false
                                            focusManager.clearFocus()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Icon(Icons.Rounded.History, contentDescription = null, tint = HatchTextMuted, modifier = Modifier.size(13.dp))
                                    Text(term, color = HatchTextPrimary, fontSize = 11.sp)
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = null,
                                        tint = HatchTextMuted,
                                        modifier = Modifier.size(13.dp).clickable { onRemoveSearchHistory(term) }
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CategoryChip(
                    label = strings.allCategories,
                    selected = filter.selectedCategory == "all",
                    icon = HatchCategoryIcons.All
                ) {
                    onUpdateFilter { it.copy(selectedCategory = "all") }
                }
                CategoryId.entries.forEach { cat ->
                    CategoryChip(
                        label = strings.categoryLabel(cat.wireValue),
                        selected = filter.selectedCategory == cat.wireValue,
                        icon = HatchCategoryIcons.forCategory(cat)
                    ) {
                        onUpdateFilter { it.copy(selectedCategory = cat.wireValue) }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CommercialDirectoryButton(
                    label = strings.storesButtonLabel,
                    icon = Icons.Rounded.Storefront,
                    onClick = onOpenStoresDirectory
                )
                CommercialDirectoryButton(
                    label = strings.companiesButtonLabel,
                    icon = Icons.Rounded.Business,
                    onClick = onOpenCompaniesDirectory
                )
            }

            if (matchingCommercialAccounts.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(matchingCommercialAccounts, key = { "search_comm_${it.uid}" }) { account ->
                        CommercialSearchMatchCard(
                            account = account,
                            onClick = { onOpenBusinessProfile(account.uid) }
                        )
                    }
                }
            }

            if (products.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (language == AppLanguage.AR) "لا توجد منتجات مطابقة للفلاتر الحالية" else "No listings match your filters",
                            color = HatchTextSecondary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        if (isLoadingMore) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = HatchAmber400,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(strings.loadingMoreListings, color = HatchTextMuted, fontSize = 12.sp)
                            }
                        } else if (hasMore) {
                            Button(
                                onClick = onLoadMore,
                                colors = ButtonDefaults.buttonColors(containerColor = HatchAmber500, contentColor = HatchBgDark),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(strings.loadOlderListings, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                        OutlinedButton(onClick = {
                            searchInput = ""
                            onSelectCity("all")
                            onUpdateFilter { MarketFilterState() }
                        }) {
                            Text(strings.resetFilters, color = HatchAmber400)
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    products.forEachIndexed { idx, product ->
                        item(key = "prod_${product.id}") {
                            ProductCard(
                                product = product,
                                isFavorite = favoriteIds.contains(product.id),
                                language = language,
                                strings = strings,
                                onClick = { onOpenProduct(product) },
                                onToggleFavorite = { onToggleFavorite(product.id) }
                            )
                        }
                        if (adConfig.isEnabled && (idx == 1 || idx == 6) && nativeAds.isNotEmpty()) {
                            val ad = nativeAds[(idx / 5) % nativeAds.size]
                            item(key = "native_ad_${idx}_${ad.id}", span = { GridItemSpan(2) }) {
                                AdMobNativeCard(ad, language, strings, onAdImpression, onAdClick)
                            }
                        }
                    }

                    if (isLoadingMore) {
                        item(key = "pagination_loading", span = { GridItemSpan(2) }) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 14.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    color = HatchAmber400,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = strings.loadingMoreListings,
                                    color = HatchTextMuted,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    } else if (!hasMore) {
                        item(key = "pagination_end", span = { GridItemSpan(2) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = strings.noMoreListings,
                                    color = HatchTextMuted,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }

    if (showFilterSheet) {
        ModalBottomSheet(onDismissRequest = { showFilterSheet = false }, containerColor = HatchSurfaceDark) {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(strings.filters, color = HatchTextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Black)
                    Text(
                        text = strings.resetFilters,
                        color = HatchAmber400,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            onSelectCity("all")
                            onUpdateFilter { MarketFilterState(searchQuery = it.searchQuery, selectedCategory = it.selectedCategory) }
                        }
                    )
                }

                Text(strings.allCities, color = HatchTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CategoryChip(strings.allCities, filter.selectedCity == "all") { onSelectCity("all") }
                    SudaneseCities.ALL.forEach { city ->
                        CategoryChip(city.substringBefore(" ("), filter.selectedCity == city) { onSelectCity(city) }
                    }
                }

                Text(strings.conditionLabel, color = HatchTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CategoryChip(strings.allConditions, filter.selectedCondition == "all") {
                        onUpdateFilter { it.copy(selectedCondition = "all") }
                    }
                    ProductCondition.entries.forEach { cond ->
                        CategoryChip(strings.conditionLabel(cond.wireValue), filter.selectedCondition == cond.wireValue) {
                            onUpdateFilter { it.copy(selectedCondition = cond.wireValue) }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(strings.priceRange, color = HatchTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(strings.unlimitedPrice, color = HatchTextMuted, fontSize = 11.sp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Switch(
                            checked = filter.unlimitedPrice,
                            onCheckedChange = { checked -> onUpdateFilter { it.copy(unlimitedPrice = checked) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = HatchBgDark, checkedTrackColor = HatchAmber500)
                        )
                    }
                }
                if (!filter.unlimitedPrice) {
                    Text(HatchFormatters.formatSdg(filter.maxPrice, language), color = HatchAmber400, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Slider(
                        value = filter.maxPrice.toFloat().coerceIn(50_000f, 10_000_000f),
                        onValueChange = { value -> onUpdateFilter { it.copy(maxPrice = value.toDouble()) } },
                        valueRange = 50_000f..10_000_000f,
                        colors = SliderDefaults.colors(thumbColor = HatchAmber500, activeTrackColor = HatchAmber500)
                    )
                }

                FilterCheckboxRow(
                    label = strings.onlyBankak,
                    checked = filter.onlyBankak,
                    icon = Icons.Rounded.CreditCard,
                    iconTint = HatchEmerald400,
                    labelColor = HatchEmerald400
                ) { v -> onUpdateFilter { it.copy(onlyBankak = v) } }
                FilterCheckboxRow(
                    label = strings.onlyUrgent,
                    checked = filter.onlyUrgent,
                    icon = Icons.Rounded.LocalFireDepartment,
                    iconTint = HatchRose500,
                    labelColor = HatchRose500
                ) { v -> onUpdateFilter { it.copy(onlyUrgent = v) } }
                FilterCheckboxRow(
                    label = strings.onlyNegotiable,
                    checked = filter.onlyNegotiable
                ) { v -> onUpdateFilter { it.copy(onlyNegotiable = v) } }

                Button(
                    onClick = { showFilterSheet = false },
                    colors = ButtonDefaults.buttonColors(containerColor = HatchAmber500, contentColor = HatchBgDark),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)
                ) {
                    Text(strings.applyFilters, fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

@Composable
private fun CategoryChip(
    label: String,
    selected: Boolean,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) HatchAmber500 else HatchSurfaceDark)
            .border(1.dp, if (selected) HatchAmber500 else HatchBorderSubtle, RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 13.dp, vertical = 7.dp)
    ) {
        if (icon != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (selected) HatchBgDark else HatchAmber400,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    label,
                    color = if (selected) HatchBgDark else HatchTextSecondary,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.Black else FontWeight.Medium
                )
            }
        } else {
            Text(
                label,
                color = if (selected) HatchBgDark else HatchTextSecondary,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Black else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun CommercialDirectoryButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .defaultMinSize(minWidth = 128.dp, minHeight = 42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(HatchCardElevated)
            .border(1.dp, HatchAmber500.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = HatchAmber400,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            color = HatchTextPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ProductSearchSuggestionsList(
    suggestions: List<String>,
    onSelectSuggestion: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(HatchSurfaceDark)
            .border(1.dp, HatchBorderDark, RoundedCornerShape(14.dp))
            .verticalScroll(rememberScrollState())
    ) {
        suggestions.forEachIndexed { index, title ->
            Text(
                text = title,
                color = HatchTextPrimary,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectSuggestion(title) }
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            )
            if (index < suggestions.lastIndex) {
                HorizontalDivider(color = HatchBorderSubtle, thickness = 0.5.dp)
            }
        }
    }
}

@Composable
private fun CommercialSearchMatchCard(
    account: PublicUser,
    onClick: () -> Unit
) {
    val logoUrl = account.displayLogoOrAvatar().trim()
    val fallbackIcon = if (account.resolvedAccountType() == AccountType.COMPANY) {
        Icons.Rounded.Business
    } else {
        Icons.Rounded.Storefront
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(HatchSurfaceDark)
            .border(1.dp, HatchAmber500.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(HatchCardElevated)
                .border(1.dp, HatchAmber500, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (logoUrl.isNotBlank()) {
                AsyncImage(
                    model = logoUrl,
                    contentDescription = account.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = null,
                    tint = HatchAmber400,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Text(
            text = account.name,
            color = HatchTextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 160.dp)
        )
    }
}

@Composable
private fun FilterCheckboxRow(
    label: String,
    checked: Boolean,
    icon: ImageVector? = null,
    iconTint: Color = HatchTextPrimary,
    labelColor: Color = HatchTextPrimary,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(HatchCardElevated)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(label, color = labelColor, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
        Checkbox(checked = checked, onCheckedChange = onCheckedChange, colors = CheckboxDefaults.colors(checkedColor = HatchAmber500, checkmarkColor = HatchBgDark))
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF0A0A0A, widthDp = 412, heightDp = 892)
@Composable
private fun MarketBrowseScreenPreview() {
    val strings = HatchStrings.forLanguage(AppLanguage.AR)
    val sampleProducts = listOf(
        Product(
            id = "prev_1",
            titleAr = "آيفون 15 برو ماكس",
            price = 4_500_000.0,
            category = CategoryId.PHONES.wireValue,
            city = "الخرطوم (ولاية الخرطوم)",
            sellerId = "store_1",
            sellerName = "متجر النيل للهواتف",
            sellerAccountType = AccountType.STORE.wireValue,
            sellerVerified = true
        ),
        Product(
            id = "prev_2",
            titleAr = "منظومة طاقة شمسية 5 كيلوواط",
            price = 7_200_000.0,
            category = CategoryId.SOLAR_ENERGY.wireValue,
            city = "بورتسودان (ولاية البحر الأحمر)",
            sellerId = "comp_1",
            sellerName = "شركة البحر الأحمر للطاقة",
            sellerAccountType = AccountType.COMPANY.wireValue,
            sellerVerified = true
        )
    )
    HatchTheme(language = AppLanguage.AR) {
        Surface(color = HatchBgDark, modifier = Modifier.fillMaxSize()) {
            MarketBrowseScreen(
                products = sampleProducts,
                favoriteIds = emptySet(),
                filter = MarketFilterState(),
                searchHistory = emptyList(),
                sponsoredAds = emptyList(),
                adConfig = AdMobConfig(isEnabled = false),
                isSignedIn = false,
                isRefreshing = false,
                language = AppLanguage.AR,
                strings = strings,
                onRefresh = {},
                onUpdateFilter = {},
                onSelectCity = {},
                onCommitSearch = {},
                onRemoveSearchHistory = {},
                onClearSearchHistory = {},
                onOpenProduct = {},
                onToggleFavorite = {},
                onOpenAuth = {},
                onAdImpression = {},
                onAdClick = {},
                onOpenStoresDirectory = {},
                onOpenCompaniesDirectory = {}
            )
        }
    }
}

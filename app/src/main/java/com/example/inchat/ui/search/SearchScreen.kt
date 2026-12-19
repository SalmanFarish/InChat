package com.example.inchat.ui.search

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inchat.data.model.User
import com.example.inchat.data.repository.UserRepository
import com.example.inchat.ui.components.CompactSearchField
import com.example.inchat.ui.components.InChatLoadingIndicator
import com.example.inchat.ui.profile.InChatProfileAvatar
import com.example.inchat.ui.profile.ProfilePhotoCache
import com.example.inchat.ui.theme.GoogleSansFlex
import com.example.inchat.ui.theme.InChatMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray

private const val SEARCH_HISTORY_PREFS = "inchat_search_history"
private const val SEARCH_HISTORY_KEY = "recent_user_ids"
private const val SEARCH_HISTORY_ORDERED_KEY = "recent_user_ids_ordered"
private const val MAX_RECENT_SEARCHES = 8

@Composable
fun SearchScreen(
    currentUserId: String,
    searchViewModel: SearchViewModel,
    searchFocusRequest: Int = 0,
    onUserClick: (User) -> Unit
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val userRepository = remember { UserRepository() }

    val historyPreferences by remember {
        lazy {
            context.applicationContext.getSharedPreferences(
                SEARCH_HISTORY_PREFS,
                Context.MODE_PRIVATE
            )
        }
    }

    var usernameInput by rememberSaveable { mutableStateOf("") }
    var recentUserIds by remember {
        mutableStateOf<List<String>>(emptyList())
    }
    var historyLoaded by remember { mutableStateOf(false) }
    var recentUsers by remember {
        mutableStateOf<List<User>>(emptyList())
    }

    var isLoadingRecentUsers by remember {
        mutableStateOf(false)
    }

    LaunchedEffect(currentUserId) {
        if (!historyLoaded) {
            val loadedIds = withContext(Dispatchers.IO) {
                readRecentUserIds(historyPreferences)
            }
            recentUserIds = loadedIds
            val targetIds = loadedIds.filter { it.isNotBlank() && it != currentUserId }
            val cached = targetIds.mapNotNull { uid -> userRepository.getCachedUser(uid) }
            recentUsers = cached
            isLoadingRecentUsers = targetIds.isNotEmpty() && cached.isEmpty()
            historyLoaded = true
        }
    }

    val searchState by searchViewModel.searchState.collectAsState()
    val isKeyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val centeredBottomPadding = if (isKeyboardOpen) 16.dp else 84.dp
    val listBottomPadding = if (isKeyboardOpen) 16.dp else 96.dp

    LaunchedEffect(currentUserId) {
        if (usernameInput.isBlank()) {
            if (searchState !is UserSearchState.Idle) {
                searchViewModel.clearSearch()
            }
        } else if (searchState is UserSearchState.Idle) {
            searchViewModel.searchUser(
                currentUserId = currentUserId,
                rawUsername = usernameInput,
                immediate = true
            )
        }
    }

    LaunchedEffect(recentUserIds, currentUserId) {
        val targetIds = recentUserIds.filter { it.isNotBlank() && it != currentUserId }
        if (targetIds.isEmpty()) {
            recentUsers = emptyList()
            isLoadingRecentUsers = false
            return@LaunchedEffect
        }
        val loadedUsers = withContext(Dispatchers.IO) {
            coroutineScope {
                val photoJob = async {
                    ProfilePhotoCache.prewarmCacheForIds(targetIds)
                }
                val users = targetIds
                    .map { uid ->
                        async {
                            runCatching { userRepository.getUserByIdFast(uid) }.getOrNull()
                        }
                    }
                    .awaitAll()
                    .filterNotNull()
                photoJob.await()
                users
            }
        }

        recentUsers = loadedUsers.filter {
            it.uid != currentUserId && it.username.isNotBlank()
        }
        isLoadingRecentUsers = false
    }

    LaunchedEffect(searchFocusRequest) {
        if (searchFocusRequest > 0) {
            focusRequester.requestFocus()
            delay(50)
            keyboardController?.show()
        }
    }

    fun saveRecentUser(user: User) {
        val updatedIds = listOf(user.uid) + recentUserIds.filter { it != user.uid }
        recentUserIds = updatedIds.take(MAX_RECENT_SEARCHES)
        writeRecentUserIds(historyPreferences, recentUserIds)
    }

    fun openUser(user: User) {
        saveRecentUser(user)
        recentUsers = (listOf(user) + recentUsers.filter { it.uid != user.uid })
            .take(MAX_RECENT_SEARCHES)
        keyboardController?.hide()
        onUserClick(user)
    }

    fun clearRecentSearches() {
        recentUserIds = emptyList()
        recentUsers = emptyList()

        historyPreferences.edit()
            .remove(SEARCH_HISTORY_KEY)
            .remove(SEARCH_HISTORY_ORDERED_KEY)
            .apply()
    }

    fun removeRecentUser(userId: String) {
        recentUserIds = recentUserIds.filter { it != userId }
        recentUsers = recentUsers.filter { it.uid != userId }
        writeRecentUserIds(historyPreferences, recentUserIds)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            SearchHeader()

            SearchInput(
                value = usernameInput,
                focusRequester = focusRequester,
                onValueChange = { newValue ->
                    usernameInput = newValue
                    searchViewModel.searchUser(
                        currentUserId = currentUserId,
                        rawUsername = newValue
                    )
                },
                onClear = {
                    usernameInput = ""
                    searchViewModel.clearSearch()
                    focusRequester.requestFocus()
                    keyboardController?.show()
                },
                onSearch = {
                    if (usernameInput.isNotBlank()) {
                        searchViewModel.searchUser(
                            currentUserId = currentUserId,
                            rawUsername = usernameInput,
                            immediate = true
                        )
                    }
                    keyboardController?.hide()
                }
            )

            AnimatedContent(
                targetState = searchState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .imePadding(),
                transitionSpec = {
                    fadeIn(animationSpec = InChatMotion.effects(170)) togetherWith
                        fadeOut(animationSpec = InChatMotion.effects(130))
                },
                // Keep live suggestions stable while the user types; only
                // animate when the visible search state actually changes.
                contentKey = { state -> state::class },
                label = "searchContent"
            ) { state ->
                when (state) {
                    UserSearchState.Idle -> {
                        if (isLoadingRecentUsers && recentUsers.isEmpty()) {
                            SearchLoading(bottomPadding = centeredBottomPadding)
                        } else {
                            RecentSearches(
                                users = recentUsers,
                                userRepository = userRepository,
                                centeredBottomPadding = centeredBottomPadding,
                                listBottomPadding = listBottomPadding,
                                onUserClick = ::openUser,
                                onRemoveUser = ::removeRecentUser,
                                onClearAll = ::clearRecentSearches
                            )
                        }
                    }

                    UserSearchState.Loading -> SearchLoading(
                        bottomPadding = centeredBottomPadding
                    )

                    is UserSearchState.Suggestions -> {
                        SearchResults(
                            users = state.users,
                            userRepository = userRepository,
                            listBottomPadding = listBottomPadding,
                            onUserClick = ::openUser
                        )
                    }

                    is UserSearchState.Found -> {
                        SearchResults(
                            users = listOf(state.user),
                            userRepository = userRepository,
                            listBottomPadding = listBottomPadding,
                            onUserClick = ::openUser
                        )
                    }

                    UserSearchState.NotFound -> SearchNotFound(
                        query = usernameInput,
                        bottomPadding = centeredBottomPadding,
                        onAction = {
                            usernameInput = ""
                            searchViewModel.clearSearch()
                            focusRequester.requestFocus()
                            keyboardController?.show()
                        }
                    )

                    is UserSearchState.Error -> {
                        SearchNotFound(
                            query = usernameInput,
                            message = state.message,
                            isError = true,
                            bottomPadding = centeredBottomPadding,
                            onAction = {
                                if (usernameInput.isNotBlank()) {
                                    searchViewModel.searchUser(
                                        currentUserId = currentUserId,
                                        rawUsername = usernameInput,
                                        immediate = true
                                    )
                                } else {
                                    searchViewModel.clearSearch()
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Search",
            style = MaterialTheme.typography.headlineMedium.copy(
                fontFamily = GoogleSansFlex,
                fontSize = 30.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.Bold
            ),
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}

@Composable
private fun SearchInput(
    value: String,
    focusRequester: FocusRequester,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    onSearch: () -> Unit
) {
    CompactSearchField(
        value = value,
        onValueChange = onValueChange,
        placeholder = "Search username",
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        focusRequester = focusRequester,
        onClear = onClear,
        onSearch = onSearch
    )
}

@Composable
private fun RecentSearches(
    users: List<User>,
    userRepository: UserRepository,
    centeredBottomPadding: Dp,
    listBottomPadding: Dp,
    onUserClick: (User) -> Unit,
    onRemoveUser: (String) -> Unit,
    onClearAll: () -> Unit
) {
    if (users.isEmpty()) {
        SearchWelcome(bottomPadding = centeredBottomPadding)
        return
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHeading(
            title = "Recent",
            count = users.size,
            action = {
                TextButton(
                    onClick = onClearAll,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Clear all",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                top = 2.dp,
                bottom = listBottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            itemsIndexed(items = users, key = { _, it -> it.uid }) { index, user ->
                RecentSearchRow(
                    user = user,
                    userRepository = userRepository,
                    itemShape = segmentedSearchRowShape(index, users.size),
                    onClick = { onUserClick(user) },
                    onRemove = { onRemoveUser(user.uid) },
                    itemModifier = Modifier.animateItem(
                        fadeInSpec = InChatMotion.effects(180),
                        placementSpec = InChatMotion.contentSpring(),
                        fadeOutSpec = InChatMotion.effects(140)
                    )
                )
            }
        }
    }
}

@Composable
private fun SearchResults(
    users: List<User>,
    userRepository: UserRepository,
    listBottomPadding: Dp,
    onUserClick: (User) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHeading(
            title = "People",
            count = users.size
        )

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                top = 2.dp,
                bottom = listBottomPadding
            ),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            itemsIndexed(items = users, key = { _, it -> it.uid }) { index, user ->
                SearchUserRow(
                    user = user,
                    userRepository = userRepository,
                    itemShape = segmentedSearchRowShape(index, users.size),
                    onClick = { onUserClick(user) },
                    itemModifier = Modifier.animateItem(
                        fadeInSpec = InChatMotion.effects(180),
                        placementSpec = InChatMotion.contentSpring(),
                        fadeOutSpec = InChatMotion.effects(140)
                    )
                )
            }
        }
    }
}

private fun segmentedSearchRowShape(index: Int, totalCount: Int): RoundedCornerShape {
    if (totalCount <= 1) return RoundedCornerShape(20.dp)
    return when (index) {
        0 -> RoundedCornerShape(
            topStart = 20.dp,
            topEnd = 20.dp,
            bottomStart = 6.dp,
            bottomEnd = 6.dp
        )
        totalCount - 1 -> RoundedCornerShape(
            topStart = 6.dp,
            topEnd = 6.dp,
            bottomStart = 20.dp,
            bottomEnd = 20.dp
        )
        else -> RoundedCornerShape(6.dp)
    }
}

@Composable
private fun SectionHeading(
    title: String,
    count: Int,
    action: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, top = 16.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(
                fontFamily = GoogleSansFlex,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.width(8.dp))

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer
        ) {
            Text(
                text = count.toString(),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = GoogleSansFlex,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }

        Spacer(Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
private fun RecentSearchRow(
    user: User,
    userRepository: UserRepository,
    itemShape: RoundedCornerShape,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    itemModifier: Modifier = Modifier
) {
    SearchResultRowSurface(
        user = user,
        userRepository = userRepository,
        itemShape = itemShape,
        onClick = onClick,
        itemModifier = itemModifier,
        endPadding = 8.dp,
        trailing = {
            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(40.dp),
                shapes = IconButtonDefaults.shapes()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove recent search",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    )
}

@Composable
private fun SearchUserRow(
    user: User,
    userRepository: UserRepository,
    itemShape: RoundedCornerShape,
    onClick: () -> Unit,
    itemModifier: Modifier = Modifier
) {
    SearchResultRowSurface(
        user = user,
        userRepository = userRepository,
        itemShape = itemShape,
        onClick = onClick,
        itemModifier = itemModifier,
        endPadding = 14.dp,
        trailing = {
            Spacer(Modifier.width(8.dp))

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "Open profile",
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchResultRowSurface(
    user: User,
    userRepository: UserRepository,
    itemShape: RoundedCornerShape,
    onClick: () -> Unit,
    endPadding: Dp,
    itemModifier: Modifier = Modifier,
    trailing: @Composable () -> Unit
) {
    val liveUser by remember(user.uid, userRepository) {
        userRepository.observeUser(user.uid)
    }.collectAsState(initial = userRepository.getCachedUser(user.uid) ?: user)
    val displayUser = liveUser ?: user

    val interactionSource = remember(user.uid) { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.985f else 1f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "searchRowPressScale"
    )
    val rowSurfaceColor by animateColorAsState(
        targetValue = if (isPressed) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "searchRowSurfaceColor"
    )

    Surface(
        modifier = itemModifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(itemShape)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = onClick
            ),
        shape = itemShape,
        color = rowSurfaceColor,
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 11.dp, end = endPadding, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SearchAvatar(user = displayUser)
            Spacer(Modifier.width(14.dp))

            UserIdentity(
                user = displayUser,
                modifier = Modifier.weight(1f)
            )

            trailing()
        }
    }
}

@Composable
private fun SearchAvatar(user: User) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
    ) {
        InChatProfileAvatar(
            profilePhotoUrl = user.profilePhotoData.ifBlank {
                user.profilePhotoUrl
            },
            modifier = Modifier.fillMaxSize(),
            iconSize = 24.dp,
            contentDescription = "Profile picture"
        )
    }
}

@Composable
private fun UserIdentity(
    user: User,
    modifier: Modifier = Modifier
) {
    val cleanUsername = user.username.trim().removePrefix("@")
    val primaryLabel = user.displayName
        .trim()
        .ifBlank { cleanUsername }
        .ifBlank { "InChat user" }
    val secondaryLabel = if (cleanUsername.isNotBlank()) {
        "@$cleanUsername"
    } else {
        "InChat user"
    }

    Column(modifier = modifier) {
        Text(
            text = primaryLabel,
            style = MaterialTheme.typography.titleSmall.copy(
                fontFamily = GoogleSansFlex,
                fontSize = 14.5.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Medium
            ),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(Modifier.height(2.dp))

        Text(
            text = secondaryLabel,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = GoogleSansFlex,
                fontSize = 12.5.sp,
                lineHeight = 17.sp
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SearchLoading(
    bottomPadding: Dp
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = bottomPadding),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            InChatLoadingIndicator(size = 44.dp)

            Spacer(Modifier.height(14.dp))

            Text(
                text = "Searching profiles…",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = GoogleSansFlex
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchNotFound(
    query: String,
    message: String = "No matching users found.",
    isError: Boolean = false,
    bottomPadding: Dp = 84.dp,
    onAction: () -> Unit = {}
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp)
            .padding(bottom = bottomPadding),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SearchOff,
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(18.dp))

            Text(
                text = if (!isError) "No profiles found" else "Search unavailable",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = GoogleSansFlex,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(6.dp))

            Text(
                text = if (!isError && query.isNotBlank()) {
                    "No InChat user matches \"${query.trim()}\". Check the spelling or try another username."
                } else {
                    message
                },
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = GoogleSansFlex,
                    lineHeight = 18.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            if (query.isNotBlank()) {
                Spacer(Modifier.height(18.dp))

                FilledTonalButton(
                    onClick = onAction,
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(
                        text = if (isError) "Try again" else "Clear search",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = GoogleSansFlex,
                            fontWeight = FontWeight.SemiBold
                        )
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SearchWelcome(
    bottomPadding: Dp
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp)
            .padding(bottom = bottomPadding),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PersonSearch,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }

            Spacer(Modifier.height(20.dp))

            Text(
                text = "Find your people",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = GoogleSansFlex,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(6.dp))

            Text(
                text = "Search by username to view profiles and start an encrypted chat.",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = GoogleSansFlex,
                    lineHeight = 20.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

private fun readRecentUserIds(
    preferences: android.content.SharedPreferences
): List<String> {
    val ordered = preferences.getString(
        SEARCH_HISTORY_ORDERED_KEY,
        null
    )

    if (!ordered.isNullOrBlank()) {
        return try {
            val array = JSONArray(ordered)
            List(array.length()) { index ->
                array.optString(index)
            }.filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    return preferences.getStringSet(
        SEARCH_HISTORY_KEY,
        emptySet()
    ).orEmpty().toList()
}

private fun writeRecentUserIds(
    preferences: android.content.SharedPreferences,
    userIds: List<String>
) {
    val array = JSONArray()

    userIds.take(MAX_RECENT_SEARCHES).forEach { userId ->
        if (userId.isNotBlank()) {
            array.put(userId)
        }
    }

    preferences.edit()
        .putString(SEARCH_HISTORY_ORDERED_KEY, array.toString())
        .remove(SEARCH_HISTORY_KEY)
        .apply()
}

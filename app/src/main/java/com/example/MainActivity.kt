package com.example

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Gamepad
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.AuthHelper
import com.example.data.EncryptedBookVault
import com.example.data.LibraryRepository
import com.example.data.LocalChatDatabase
import com.example.data.LocalChatStore
import com.example.model.BookPost
import com.example.model.LibraryThemePreset
import com.example.model.UiState
import com.example.model.UserProfile
import com.example.nes.NesHardwareControllerHub
import com.example.ui.screens.ActivitiesScreen
import com.example.ui.screens.ActivityVideoPlayerDialog
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.CollectionsScreen
import com.example.ui.screens.DeveloperBadgesSheet
import com.example.ui.screens.DinoGameScreen
import com.example.ui.screens.FeedScreen
import com.example.ui.screens.ImageLightboxDialog
import com.example.ui.screens.NesEmulatorScreen
import com.example.ui.screens.NotificationsScreen
import com.example.ui.screens.PdfViewerScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.ProfileSetupScreen
import com.example.ui.screens.PublishActivityScreen
import com.example.ui.screens.PublishPostScreen
import com.example.ui.screens.SaveToCollectionSheet
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.UserProfileSheet
import com.example.ui.screens.CommentsBottomSheet
import com.example.ui.theme.GhazaliyaLibraryTheme
import com.example.viewmodel.LibraryViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

enum class MainTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    FEED(R.string.nav_feed, Icons.Filled.Home, Icons.Outlined.Home, "nav_feed"),
    ACTIVITIES(R.string.nav_activities, Icons.Filled.PlayCircle, Icons.Outlined.PlayCircle, "nav_activities"),
    SEARCH(R.string.nav_search, Icons.Filled.Search, Icons.Outlined.Search, "nav_search"),
    LISTS(R.string.nav_lists, Icons.Filled.CollectionsBookmark, Icons.Outlined.CollectionsBookmark, "nav_lists"),
    CHAT(R.string.nav_chat, Icons.AutoMirrored.Filled.Chat, Icons.AutoMirrored.Outlined.Chat, "nav_chat"),
    NOTIFICATIONS(R.string.nav_notifications, Icons.Filled.Notifications, Icons.Outlined.Notifications, "nav_notifications"),
    DINO(R.string.nav_dino, Icons.Filled.SportsEsports, Icons.Outlined.SportsEsports, "nav_dino"),
    NES(R.string.nav_nes, Icons.Filled.Gamepad, Icons.Outlined.Gamepad, "nav_nes"),
    PROFILE(R.string.nav_profile, Icons.Filled.Person, Icons.Outlined.Person, "nav_profile")
}

private const val SECRET_PREFS_NAME = "maktabati_secret_ui_prefs"
private const val KEY_THEME_PRESET = "theme_preset"
private const val KEY_DINO_UNLOCKED = "dino_unlocked"
private const val KEY_NES_UNLOCKED = "nes_unlocked"

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val activeThemeState = mutableStateOf(LibraryThemePreset.DEFAULT)
        val dinoUnlockedState = mutableStateOf(false)
        val nesUnlockedState = mutableStateOf(false)
        val appCtx = applicationContext

        // Keep onCreate non-blocking so the first frame commits immediately under SurfaceSyncGroup's 1000ms limit
        lifecycleScope.launch(Dispatchers.IO) {
            EncryptedBookVault.cleanupTempDecryptedFiles(appCtx)
            val secretPrefs = appCtx.getSharedPreferences(SECRET_PREFS_NAME, Context.MODE_PRIVATE)
            val initialThemeName = secretPrefs.getString(KEY_THEME_PRESET, LibraryThemePreset.DEFAULT.name)
            val initialTheme = LibraryThemePreset.entries.firstOrNull { it.name == initialThemeName }
                ?: LibraryThemePreset.DEFAULT
            val initialDinoUnlocked = secretPrefs.getBoolean(KEY_DINO_UNLOCKED, false)
            val initialNesUnlocked = secretPrefs.getBoolean(KEY_NES_UNLOCKED, false)
            withContext(Dispatchers.Main) {
                activeThemeState.value = initialTheme
                dinoUnlockedState.value = initialDinoUnlocked
                nesUnlockedState.value = initialNesUnlocked
            }
        }

        setContent {
            val activeTheme by activeThemeState
            val dinoUnlocked by dinoUnlockedState
            val nesUnlocked by nesUnlockedState
            GhazaliyaLibraryTheme(themePreset = activeTheme) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    AppNavigation(
                        isDinoUnlocked = dinoUnlocked,
                        isNesUnlocked = nesUnlocked,
                        onApplyThemePreset = { preset ->
                            activeThemeState.value = preset
                            lifecycleScope.launch(Dispatchers.IO) {
                                appCtx.getSharedPreferences(SECRET_PREFS_NAME, Context.MODE_PRIVATE)
                                    .edit().putString(KEY_THEME_PRESET, preset.name).apply()
                            }
                        },
                        onUnlockDinoTab = {
                            dinoUnlockedState.value = true
                            lifecycleScope.launch(Dispatchers.IO) {
                                appCtx.getSharedPreferences(SECRET_PREFS_NAME, Context.MODE_PRIVATE)
                                    .edit().putBoolean(KEY_DINO_UNLOCKED, true).apply()
                            }
                        },
                        onUnlockNesTab = {
                            nesUnlockedState.value = true
                            lifecycleScope.launch(Dispatchers.IO) {
                                appCtx.getSharedPreferences(SECRET_PREFS_NAME, Context.MODE_PRIVATE)
                                    .edit().putBoolean(KEY_NES_UNLOCKED, true).apply()
                            }
                        }
                    )
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (NesHardwareControllerHub.onKeyEvent(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (NesHardwareControllerHub.onGenericMotionEvent(ev)) return true
        return super.dispatchGenericMotionEvent(ev)
    }
}

@Composable
fun AppNavigation(
    auth: FirebaseAuth = Firebase.auth,
    isDinoUnlocked: Boolean = false,
    isNesUnlocked: Boolean = false,
    onApplyThemePreset: (LibraryThemePreset) -> Unit = {},
    onUnlockDinoTab: () -> Unit = {},
    onUnlockNesTab: () -> Unit = {}
) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        val uid = user.uid
        key(uid) {
            val viewModel: LibraryViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        val localStore = LocalChatStore(LocalChatDatabase.getInstance(app).localChatDao())
                        LibraryViewModel(LibraryRepository(db), uid, localStore)
                    }
                }
            )
            AuthenticatedAppContent(
                viewModel = viewModel,
                isDinoUnlocked = isDinoUnlocked,
                isNesUnlocked = isNesUnlocked,
                onApplyThemePreset = onApplyThemePreset,
                onUnlockDinoTab = onUnlockDinoTab,
                onUnlockNesTab = onUnlockNesTab
            )
        }
    }
}

@Composable
private fun AuthenticatedAppContent(
    viewModel: LibraryViewModel,
    isDinoUnlocked: Boolean,
    isNesUnlocked: Boolean,
    onApplyThemePreset: (LibraryThemePreset) -> Unit,
    onUnlockDinoTab: () -> Unit,
    onUnlockNesTab: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val profileState by viewModel.currentUserProfile.collectAsStateWithLifecycle()
    val publicUsers by viewModel.publicUsers.collectAsStateWithLifecycle()
    val postsState by viewModel.postsState.collectAsStateWithLifecycle()
    val selectedFeedCategory by viewModel.selectedFeedCategory.collectAsStateWithLifecycle()
    val searchFilter by viewModel.searchFilter.collectAsStateWithLifecycle()
    val filteredSearchPosts by viewModel.filteredSearchPosts.collectAsStateWithLifecycle()
    val likedPostIds by viewModel.likedPostIds.collectAsStateWithLifecycle()
    val followingIds by viewModel.followingIds.collectAsStateWithLifecycle()
    val notificationsState by viewModel.notificationsState.collectAsStateWithLifecycle()
    val unreadCount by viewModel.unreadNotificationsCount.collectAsStateWithLifecycle()
    val collectionsState by viewModel.collectionsState.collectAsStateWithLifecycle()
    val vaultBookIds by viewModel.vaultBookIds.collectAsStateWithLifecycle()
    val vaultStats by viewModel.vaultStats.collectAsStateWithLifecycle()
    val downloadingVaultIds by viewModel.downloadingVaultIds.collectAsStateWithLifecycle()
    val activePostComments by viewModel.activePostComments.collectAsStateWithLifecycle()
    val pdfViewerState by viewModel.pdfViewerState.collectAsStateWithLifecycle()
    val actionMessage by viewModel.actionMessage.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val uploadProgress by viewModel.uploadProgress.collectAsStateWithLifecycle()
    val isLibraryAdmin by viewModel.isLibraryAdmin.collectAsStateWithLifecycle()
    val isDeveloper by viewModel.isDeveloper.collectAsStateWithLifecycle()
    val usersById by viewModel.usersById.collectAsStateWithLifecycle()
    val chatThreads by viewModel.chatThreads.collectAsStateWithLifecycle()
    val unreadChatsCount by viewModel.unreadChatsCount.collectAsStateWithLifecycle()
    val activeChatThread by viewModel.activeChatThread.collectAsStateWithLifecycle()
    val activeChatMessages by viewModel.activeChatMessages.collectAsStateWithLifecycle()
    val publicGroups by viewModel.publicGroups.collectAsStateWithLifecycle()
    val activePublicGroup by viewModel.activePublicGroup.collectAsStateWithLifecycle()
    val activeGroupMessages by viewModel.activeGroupMessages.collectAsStateWithLifecycle()
    val localStoredMessagesCount by viewModel.localStoredMessagesCount.collectAsStateWithLifecycle()
    val activitiesState by viewModel.activitiesState.collectAsStateWithLifecycle()
    val likedActivityIds by viewModel.likedActivityIds.collectAsStateWithLifecycle()
    val selectedActivityTag by viewModel.selectedActivityTag.collectAsStateWithLifecycle()
    val videoPlayerState by viewModel.videoPlayerState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel.currentUserId) {
        viewModel.refreshVaultState(context)
    }

    LaunchedEffect(chatThreads) {
        if (chatThreads.isNotEmpty()) {
            viewModel.drainIncomingPrivateRelays(chatThreads)
        }
    }

    LaunchedEffect(actionMessage) {
        val msg = actionMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearActionMessage()
    }

    var currentTab by remember { mutableStateOf(MainTab.FEED) }
    var isNesFullscreen by remember { mutableStateOf(false) }
    var showPublishScreen by remember { mutableStateOf(false) }
    var showPublishActivityScreen by remember { mutableStateOf(false) }
    var isEditingProfile by remember { mutableStateOf(false) }
    var activeCommentPost by remember { mutableStateOf<BookPost?>(null) }
    var activeSavePost by remember { mutableStateOf<BookPost?>(null) }
    var activeLightboxPost by remember { mutableStateOf<BookPost?>(null) }
    var activeAuthorProfileId by remember { mutableStateOf<String?>(null) }
    var showDevBadgesSheet by remember { mutableStateOf(false) }
    var devBadgeTargetUser by remember { mutableStateOf<UserProfile?>(null) }

    LaunchedEffect(currentTab) {
        if (currentTab != MainTab.NES && isNesFullscreen) {
            isNesFullscreen = false
        }
    }

    LaunchedEffect(isLibraryAdmin) {
        if (!isLibraryAdmin) {
            showPublishScreen = false
            showPublishActivityScreen = false
        }
    }

    when (val pState = profileState) {
        is UiState.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }
        is UiState.Error -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = pState.message,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(24.dp)
                )
            }
            return
        }
        is UiState.Success -> {
            val profile = pState.data
            if (profile == null || isEditingProfile) {
                Box(modifier = Modifier.fillMaxSize()) {
                    ProfileSetupScreen(
                        existingProfile = profile,
                        isBusy = isBusy,
                        onSave = { name, handle, bio ->
                            viewModel.saveProfile(
                                displayName = name,
                                handle = handle,
                                bio = bio,
                                isUpdate = profile != null,
                                onSuccess = { isEditingProfile = false }
                            )
                        },
                        onCancel = if (profile != null) {
                            { isEditingProfile = false }
                        } else null
                    )
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                    )
                }
                return
            }

            LaunchedEffect(profile.userId, profile.chatCode) {
                viewModel.ensureChatCodeIfMissing(profile)
            }
            LaunchedEffect(profile.userId, isLibraryAdmin, profile.publisherAccount) {
                viewModel.syncPublisherFlagIfNeeded(profile, isLibraryAdmin)
            }

            if (pdfViewerState != null) {
                PdfViewerScreen(
                    state = pdfViewerState!!,
                    onClose = { viewModel.closePdfViewer(context) },
                    onReadingSecondsTick = { secs -> viewModel.flushReadingSeconds(secs) }
                )
                return
            }

            if (showPublishScreen && isLibraryAdmin) {
                Box(modifier = Modifier.fillMaxSize()) {
                    PublishPostScreen(
                        currentUserProfile = profile,
                        isBusy = isBusy,
                        uploadProgress = uploadProgress,
                        onBack = { showPublishScreen = false },
                        onPublish = { title, bookAuthor, category, synopsis, type, previewB64, pdfName, pdfPages, pdfChunkCount, pdfTempFile, externalUrl, fileSizeBytes ->
                            viewModel.publishBookPost(
                                context = context,
                                actor = profile,
                                title = title,
                                bookAuthor = bookAuthor,
                                category = category,
                                synopsis = synopsis,
                                attachmentType = type,
                                previewBase64 = previewB64,
                                pdfFileName = pdfName,
                                pdfPageCount = pdfPages,
                                pdfChunkCount = pdfChunkCount,
                                pdfTempFile = pdfTempFile,
                                externalPdfUrl = externalUrl,
                                fileSizeBytes = fileSizeBytes,
                                onSuccess = { showPublishScreen = false }
                            )
                        }
                    )
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                    )
                }
                return
            }

            if (showPublishActivityScreen && isLibraryAdmin) {
                Box(modifier = Modifier.fillMaxSize()) {
                    PublishActivityScreen(
                        currentUserProfile = profile,
                        isBusy = isBusy,
                        uploadProgress = uploadProgress,
                        onBack = { showPublishActivityScreen = false },
                        onPublish = { title, desc, tag, thumbB64, fileName, durSec, chunkCount, tempFile, externalUrl, sizeBytes ->
                            viewModel.publishActivityVideo(
                                context = context,
                                actor = profile,
                                title = title,
                                description = desc,
                                activityTag = tag,
                                thumbnailBase64 = thumbB64,
                                videoFileName = fileName,
                                durationSeconds = durSec,
                                videoChunkCount = chunkCount,
                                videoTempFile = tempFile,
                                externalVideoUrl = externalUrl,
                                fileSizeBytes = sizeBytes,
                                onSuccess = { showPublishActivityScreen = false }
                            )
                        }
                    )
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                    )
                }
                return
            }

            val allPosts = (postsState as? UiState.Success)?.data ?: emptyList()
            val collections = (collectionsState as? UiState.Success)?.data ?: emptyList()

            val openComments: (BookPost) -> Unit = remember(viewModel) {
                { post ->
                    activeCommentPost = post
                    viewModel.openPostComments(post.id)
                }
            }

            val visibleTabs = remember(isDinoUnlocked, isNesUnlocked) {
                MainTab.entries.filter { tab ->
                    (tab != MainTab.DINO || isDinoUnlocked) &&
                        (tab != MainTab.NES || isNesUnlocked)
                }
            }

            val hideNavChrome = isNesFullscreen && currentTab == MainTab.NES

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    bottomBar = {
                        if (!useRail && !hideNavChrome) {
                            NavigationBar(modifier = Modifier.navigationBarsPadding()) {
                                visibleTabs.forEach { tab ->
                                    val selected = currentTab == tab
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { currentTab = tab },
                                        alwaysShowLabel = visibleTabs.size <= 7,
                                        icon = {
                                            val badgeNum = when (tab) {
                                                MainTab.NOTIFICATIONS -> unreadCount
                                                MainTab.CHAT -> unreadChatsCount
                                                else -> 0
                                            }
                                            if (badgeNum > 0) {
                                                BadgedBox(badge = { Badge { Text(badgeNum.toString()) } }) {
                                                    Icon(
                                                        if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = stringResource(id = tab.labelRes)
                                                    )
                                                }
                                            } else {
                                                Icon(
                                                    if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                    contentDescription = stringResource(id = tab.labelRes)
                                                )
                                            }
                                        },
                                        label = {
                                            Text(
                                                text = stringResource(id = tab.labelRes),
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis,
                                                style = if (visibleTabs.size >= 7) {
                                                    MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp)
                                                } else {
                                                    MaterialTheme.typography.labelSmall
                                                }
                                            )
                                        },
                                        modifier = Modifier.testTag(tab.tag)
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .then(if (hideNavChrome) Modifier else Modifier.statusBarsPadding())
                    ) {
                        if (useRail && !hideNavChrome) {
                            NavigationRail(modifier = Modifier.navigationBarsPadding()) {
                                visibleTabs.forEach { tab ->
                                    val selected = currentTab == tab
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { currentTab = tab },
                                        icon = {
                                            val badgeNum = when (tab) {
                                                MainTab.NOTIFICATIONS -> unreadCount
                                                MainTab.CHAT -> unreadChatsCount
                                                else -> 0
                                            }
                                            if (badgeNum > 0) {
                                                BadgedBox(badge = { Badge { Text(badgeNum.toString()) } }) {
                                                    Icon(
                                                        if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = stringResource(id = tab.labelRes)
                                                    )
                                                }
                                            } else {
                                                Icon(
                                                    if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                    contentDescription = stringResource(id = tab.labelRes)
                                                )
                                            }
                                        },
                                        label = { Text(stringResource(id = tab.labelRes)) },
                                        modifier = Modifier.testTag(tab.tag)
                                    )
                                }
                            }
                        }

                        Box(modifier = Modifier.weight(1f)) {
                            Crossfade(
                                targetState = currentTab,
                                animationSpec = tween(durationMillis = 150),
                                label = "main_tab_crossfade"
                            ) { activeTab ->
                            when (activeTab) {
                                MainTab.FEED -> FeedScreen(
                                    postsState = postsState,
                                    selectedCategory = selectedFeedCategory,
                                    currentUserId = profile.userId,
                                    likedPostIds = likedPostIds,
                                    followingIds = followingIds,
                                    collections = collections,
                                    vaultBookIds = vaultBookIds,
                                    downloadingVaultIds = downloadingVaultIds,
                                    onSelectCategory = viewModel::selectFeedCategory,
                                    onPublishClick = { showPublishScreen = true },
                                    onLikeClick = viewModel::toggleLike,
                                    onCommentClick = openComments,
                                    onSaveClick = { activeSavePost = it },
                                    onFollowClick = viewModel::toggleFollow,
                                    onPublisherClick = { activeAuthorProfileId = it },
                                    onImageClick = { activeLightboxPost = it },
                                    onOpenPdfClick = { viewModel.openPdfViewer(context, it) },
                                    onDownloadEncryptedClick = { viewModel.downloadBookToEncryptedVault(context, it) },
                                    onDeleteClick = { viewModel.deletePost(context, it) },
                                    canPublish = isLibraryAdmin,
                                    usersById = usersById
                                )

                                MainTab.ACTIVITIES -> ActivitiesScreen(
                                    activitiesState = activitiesState,
                                    selectedTag = selectedActivityTag,
                                    currentUserId = profile.userId,
                                    likedActivityIds = likedActivityIds,
                                    canPublish = isLibraryAdmin,
                                    usersById = usersById,
                                    onSelectTag = viewModel::selectActivityTag,
                                    onPublishActivityClick = { showPublishActivityScreen = true },
                                    onWatchActivityClick = { viewModel.openActivityVideo(context, it) },
                                    onLikeActivityClick = viewModel::toggleActivityLike,
                                    onDeleteActivityClick = { viewModel.deleteActivityVideo(context, it) }
                                )

                                MainTab.SEARCH -> SearchScreen(
                                    allPosts = allPosts,
                                    filteredPosts = filteredSearchPosts,
                                    filterState = searchFilter,
                                    currentUserId = profile.userId,
                                    likedPostIds = likedPostIds,
                                    followingIds = followingIds,
                                    collections = collections,
                                    vaultBookIds = vaultBookIds,
                                    downloadingVaultIds = downloadingVaultIds,
                                    onQueryChange = viewModel::updateSearchQuery,
                                    onCategoryChange = viewModel::updateSearchCategory,
                                    onAuthorFilterChange = viewModel::updateAuthorFilter,
                                    onAttachmentFilterChange = viewModel::updateAttachmentFilter,
                                    onClearFilters = viewModel::clearSearchFilters,
                                    onLikeClick = viewModel::toggleLike,
                                    onCommentClick = openComments,
                                    onSaveClick = { activeSavePost = it },
                                    onFollowClick = viewModel::toggleFollow,
                                    onPublisherClick = { activeAuthorProfileId = it },
                                    onImageClick = { activeLightboxPost = it },
                                    onOpenPdfClick = { viewModel.openPdfViewer(context, it) },
                                    onDownloadEncryptedClick = { viewModel.downloadBookToEncryptedVault(context, it) },
                                    usersById = usersById
                                )

                                MainTab.LISTS -> CollectionsScreen(
                                    collectionsState = collectionsState,
                                    allPosts = allPosts,
                                    onCreateCollection = { name, interest, desc ->
                                        viewModel.createCollection(name, interest, desc)
                                    },
                                    onRemovePostFromCollection = { col, postId ->
                                        viewModel.togglePostInCollection(col, postId)
                                    },
                                    onDeleteCollection = viewModel::deleteCollection,
                                    onOpenPostComments = openComments,
                                    onOpenPdf = { viewModel.openPdfViewer(context, it) }
                                )

                                MainTab.CHAT -> ChatScreen(
                                    currentUser = profile,
                                    usersById = usersById,
                                    threads = chatThreads,
                                    activeThread = activeChatThread,
                                    messagesState = activeChatMessages,
                                    allPosts = allPosts,
                                    isBusy = isBusy,
                                    onOpenChatByCode = { code ->
                                        viewModel.openChatByCode(code)
                                    },
                                    onContactDeveloper = {
                                        viewModel.contactDeveloper()
                                    },
                                    onSelectThread = viewModel::selectChatThread,
                                    onCloseThread = viewModel::closeActiveChat,
                                    onSendMessage = viewModel::sendChatMessage,
                                    onOpenSharedBook = { post ->
                                        if (post.attachmentType == "PDF") viewModel.openPdfViewer(context, post)
                                        else openComments(post)
                                    },
                                    onNotifyCopied = viewModel::showSecretToast,
                                    publicGroups = publicGroups,
                                    activeGroup = activePublicGroup,
                                    activeGroupMessagesState = activeGroupMessages,
                                    isDeveloper = isDeveloper || profile.developerAccount,
                                    onCreatePublicGroup = { name, desc, topic, onSuccess ->
                                        viewModel.createPublicGroup(name, desc, topic) { onSuccess() }
                                    },
                                    onSelectPublicGroup = viewModel::selectPublicGroup,
                                    onClosePublicGroup = viewModel::closeActivePublicGroup,
                                    onJoinPublicGroup = viewModel::joinPublicGroup,
                                    onLeavePublicGroup = viewModel::leavePublicGroup,
                                    onDeletePublicGroup = viewModel::deletePublicGroup,
                                    onSendGroupMessage = viewModel::sendPublicGroupMessage,
                                    localStoredMessagesCount = localStoredMessagesCount,
                                    onClearLocalThread = viewModel::clearLocalPrivateThread,
                                    onClearLocalGroup = viewModel::clearLocalGroupHistory
                                )

                                MainTab.NOTIFICATIONS -> NotificationsScreen(
                                    notificationsState = notificationsState,
                                    onMarkRead = viewModel::markNotificationRead,
                                    onMarkAllRead = viewModel::markAllNotificationsRead,
                                    onNotificationClick = { notif ->
                                        val targetPost = allPosts.firstOrNull { it.id == notif.postId }
                                        if (targetPost != null) {
                                            openComments(targetPost)
                                        }
                                    }
                                )

                                MainTab.DINO -> DinoGameScreen()

                                MainTab.NES -> NesEmulatorScreen(
                                    isFullscreen = isNesFullscreen,
                                    onFullscreenChanged = { isNesFullscreen = it },
                                    onStatusMessage = viewModel::showSecretToast
                                )

                                MainTab.PROFILE -> ProfileScreen(
                                    profile = profile,
                                    allPosts = allPosts,
                                    publicUsers = publicUsers,
                                    likedPostIds = likedPostIds,
                                    collections = collections,
                                    vaultBookIds = vaultBookIds,
                                    vaultStats = vaultStats,
                                    downloadingVaultIds = downloadingVaultIds,
                                    onEditProfile = { isEditingProfile = true },
                                    onSignOut = {
                                        val cm = CredentialManager.create(context)
                                        AuthHelper.signOut(cm, scope)
                                    },
                                    onLikeClick = viewModel::toggleLike,
                                    onCommentClick = openComments,
                                    onSaveClick = { activeSavePost = it },
                                    onImageClick = { activeLightboxPost = it },
                                    onOpenPdfClick = { viewModel.openPdfViewer(context, it) },
                                    onDownloadEncryptedClick = { viewModel.downloadBookToEncryptedVault(context, it) },
                                    onDeleteClick = { viewModel.deletePost(context, it) },
                                    isLibraryAdmin = isLibraryAdmin,
                                    isDeveloper = isDeveloper,
                                    usersById = usersById,
                                    onClaimAdmin = viewModel::claimLibraryAdmin,
                                    onResignAdmin = viewModel::resignLibraryAdmin,
                                    onClaimDeveloper = viewModel::claimDeveloperRole,
                                    onApplyThemePreset = { preset ->
                                        onApplyThemePreset(preset)
                                        viewModel.showSecretToast("تم تغيير ألوان الواجهة (${preset.displayTitle}) ✓")
                                    },
                                    onUnlockDinoTab = {
                                        onUnlockDinoTab()
                                        viewModel.showSecretToast("تمت إضافة تبويب لعبة الديناصور ✓")
                                    },
                                    onUnlockNesEmulator = {
                                        onUnlockNesTab()
                                        currentTab = MainTab.NES
                                        viewModel.showSecretToast("تم تشغيل محاكي NES ✓")
                                    },
                                    onContactDeveloper = {
                                        viewModel.contactDeveloper {
                                            currentTab = MainTab.CHAT
                                        }
                                    },
                                    onOpenDeveloperBadges = {
                                        devBadgeTargetUser = null
                                        showDevBadgesSheet = true
                                    },
                                    onNotifyCopied = viewModel::showSecretToast
                                )
                            }
                            }
                        }
                    }
                }
            }

            // Overlays / Modals
            val commentPost = activeCommentPost
            if (commentPost != null) {
                CommentsBottomSheet(
                    post = allPosts.firstOrNull { it.id == commentPost.id } ?: commentPost,
                    commentsState = activePostComments,
                    currentUserId = profile.userId,
                    usersById = usersById,
                    allUsers = publicUsers,
                    onDismiss = {
                        activeCommentPost = null
                        viewModel.openPostComments(null)
                    },
                    onSendComment = { text, replyTo ->
                        viewModel.addComment(commentPost, text, replyTo)
                    },
                    onDeleteComment = { comment ->
                        viewModel.deleteComment(commentPost.id, comment)
                    }
                )
            }

            val savePost = activeSavePost
            if (savePost != null) {
                SaveToCollectionSheet(
                    post = savePost,
                    collections = collections,
                    onDismiss = { activeSavePost = null },
                    onToggleInCollection = { col ->
                        viewModel.togglePostInCollection(col, savePost.id)
                    },
                    onCreateNewCollection = { name, interest, desc ->
                        viewModel.createCollection(name, interest, desc, initialPostId = savePost.id)
                    }
                )
            }

            val lightboxPost = activeLightboxPost
            if (lightboxPost != null) {
                ImageLightboxDialog(
                    post = lightboxPost,
                    onDismiss = { activeLightboxPost = null }
                )
            }

            val authorId = activeAuthorProfileId
            if (authorId != null) {
                val targetUser = publicUsers.firstOrNull { it.userId == authorId }
                    ?: UserProfile(
                        userId = authorId,
                        displayName = allPosts.firstOrNull { it.authorId == authorId }?.publisherName ?: "عضو المكتبة",
                        handle = allPosts.firstOrNull { it.authorId == authorId }?.publisherHandle ?: "@member"
                    )
                UserProfileSheet(
                    userProfile = targetUser,
                    userPosts = allPosts.filter { it.authorId == authorId },
                    currentUserId = profile.userId,
                    isFollowing = followingIds.contains(authorId),
                    onToggleFollow = { viewModel.toggleFollow(authorId) },
                    onOpenPostPdf = { viewModel.openPdfViewer(context, it) },
                    onOpenPostComments = openComments,
                    onDismiss = { activeAuthorProfileId = null },
                    isCurrentUserDeveloper = isDeveloper || profile.developerAccount,
                    onManageBadges = { target ->
                        devBadgeTargetUser = target
                        showDevBadgesSheet = true
                    },
                    onStartChat = { target ->
                        viewModel.openChatWithUser(target) {
                            currentTab = MainTab.CHAT
                        }
                    }
                )
            }

            if (showDevBadgesSheet && (isDeveloper || profile.developerAccount)) {
                DeveloperBadgesSheet(
                    users = publicUsers,
                    initialTargetUser = devBadgeTargetUser,
                    isBusy = isBusy,
                    onAwardBadge = { target, label, colorHex, rare, badgeId ->
                        viewModel.awardBadgeToUser(target, label, colorHex, rare, badgeId)
                    },
                    onRemoveBadge = { target, badgeId, label ->
                        viewModel.removeBadgeFromUser(target, badgeId, label)
                    },
                    onDismiss = {
                        showDevBadgesSheet = false
                        devBadgeTargetUser = null
                    }
                )
            }

            val activePlayerState = videoPlayerState
            if (activePlayerState != null) {
                ActivityVideoPlayerDialog(
                    state = activePlayerState,
                    onDismiss = viewModel::closeActivityVideo
                )
            }
        }
    }
}

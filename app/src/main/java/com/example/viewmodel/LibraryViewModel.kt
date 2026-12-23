package com.example.viewmodel

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.EncryptedBookVault
import com.example.data.LibraryRepository
import com.example.data.LocalChatStore
import com.example.data.VaultStats
import com.example.model.ActivityVideo
import com.example.model.AppNotification
import com.example.model.AttachmentType
import com.example.model.BadgeConstants
import com.example.model.BookComment
import com.example.model.BookPost
import com.example.model.ChatCodeEntry
import com.example.model.ChatMessage
import com.example.model.ChatThread
import com.example.model.MentionHelper
import com.example.model.PublicGroup
import com.example.model.PublicGroupMessage
import com.example.model.UiState
import com.example.model.UserCollection
import com.example.model.UserProfile
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class SearchFilterState(
    val query: String = "",
    val selectedCategory: String? = null,
    val authorFilter: String = "",
    val attachmentFilter: AttachmentType? = null
)

data class PdfViewerState(
    val isLoading: Boolean = false,
    val postId: String = "",
    val postTitle: String = "",
    val pdfFile: File? = null,
    val pageCount: Int = 0,
    val progress: Float? = null,
    val error: String? = null
)

data class VideoPlayerState(
    val isLoading: Boolean = false,
    val activityId: String = "",
    val title: String = "",
    val description: String = "",
    val videoFile: File? = null,
    val progress: Float? = null,
    val error: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val repository: LibraryRepository,
    val currentUserId: String,
    private val localChatStore: LocalChatStore? = null
) : ViewModel() {

    private fun <T> Flow<T>.toUiStateFlow(label: String): StateFlow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing $label", rootError)
                emit(UiState.Error(rootError.localizedMessage ?: "حدث خطأ أثناء تحميل البيانات"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val currentUserProfile: StateFlow<UiState<UserProfile?>> =
        repository.observeCurrentUserProfile(currentUserId).toUiStateFlow("profile")

    val isLibraryAdmin: StateFlow<Boolean> =
        repository.observeIsLibraryAdmin(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(false)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

    val isDeveloper: StateFlow<Boolean> =
        repository.observeIsDeveloper(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(false)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), false)

    val publicUsers: StateFlow<List<UserProfile>> =
        repository.observePublicUsers(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    val usersById: StateFlow<Map<String, UserProfile>> =
        publicUsers.map { list -> list.associateBy { it.userId } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyMap())

    val chatThreads: StateFlow<List<ChatThread>> =
        repository.observeChatThreads(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    val unreadChatsCount: StateFlow<Int> =
        chatThreads.map { list -> list.count { it.unreadFor.contains(currentUserId) } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 0)

    private val _activeChatThread = MutableStateFlow<ChatThread?>(null)
    val activeChatThread: StateFlow<ChatThread?> = _activeChatThread.asStateFlow()

    val localStoredMessagesCount: StateFlow<Int> =
        (localChatStore?.observeTotalStoredCount(currentUserId) ?: flowOf(0))
            .catch { emit(0) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 0)

    val activeChatMessages: StateFlow<UiState<List<ChatMessage>>> =
        _activeChatThread.flatMapLatest { thread ->
            if (thread == null) flowOf(UiState.Success(emptyList()))
            else if (localChatStore != null) {
                // Relay flow runs alongside local Room observation: persist incoming, then delete delivered copy from Firestore
                val relayFlow = repository.observeChatMessages(thread.id, currentUserId)
                    .onEach { remoteMessages ->
                        if (remoteMessages.isNotEmpty()) {
                            localChatStore.savePrivateMessages(currentUserId, remoteMessages)
                            remoteMessages.forEach { msg ->
                                if (msg.senderId != currentUserId && msg.id.isNotBlank()) {
                                    viewModelScope.launch(Dispatchers.IO) {
                                        repository.deleteDeliveredPrivateMessage(thread.id, msg.id)
                                    }
                                }
                            }
                        }
                    }
                    .catch { /* keep serving local history offline */ }
                combine(
                    localChatStore.observePrivateMessages(currentUserId, thread.id),
                    relayFlow
                ) { localMsgs, _ -> localMsgs }
                    .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                    .catch { error ->
                        emit(UiState.Error(error.localizedMessage ?: "تعذر تحميل الرسائل المحلية"))
                    }
            } else {
                repository.observeChatMessages(thread.id, currentUserId)
                    .map<List<ChatMessage>, UiState<List<ChatMessage>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        emit(UiState.Error((firestoreError ?: error).localizedMessage ?: "تعذر تحميل الرسائل"))
                    }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Success(emptyList()))

    // Public Group Chats
    val publicGroups: StateFlow<List<PublicGroup>> =
        repository.observePublicGroups(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(emptyList())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    private val _activePublicGroupFallback = MutableStateFlow<PublicGroup?>(null)
    val activePublicGroup: StateFlow<PublicGroup?> =
        combine(_activePublicGroupFallback, publicGroups) { selected, liveList ->
            if (selected == null) null
            else liveList.firstOrNull { it.id == selected.id } ?: selected
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), null)

    val activeGroupMessages: StateFlow<UiState<List<PublicGroupMessage>>> =
        _activePublicGroupFallback.flatMapLatest { group ->
            if (group == null) flowOf(UiState.Success(emptyList()))
            else if (localChatStore != null) {
                val relayFlow = repository.observePublicGroupMessages(group.id, currentUserId)
                    .onEach { remoteMessages ->
                        if (remoteMessages.isNotEmpty()) {
                            localChatStore.saveGroupMessages(currentUserId, remoteMessages)
                            pruneOldGroupRelayMessages(group.id, remoteMessages)
                        }
                    }
                    .catch { /* keep serving local history offline */ }
                combine(
                    localChatStore.observeGroupMessages(currentUserId, group.id),
                    relayFlow
                ) { localMsgs, _ -> localMsgs }
                    .map<List<PublicGroupMessage>, UiState<List<PublicGroupMessage>>> { UiState.Success(it) }
                    .catch { error ->
                        emit(UiState.Error(error.localizedMessage ?: "تعذر تحميل رسائل المجموعة المحلية"))
                    }
            } else {
                repository.observePublicGroupMessages(group.id, currentUserId)
                    .map<List<PublicGroupMessage>, UiState<List<PublicGroupMessage>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        emit(UiState.Error((firestoreError ?: error).localizedMessage ?: "تعذر تحميل رسائل المجموعة"))
                    }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Success(emptyList()))

    val postsState: StateFlow<UiState<List<BookPost>>> =
        repository.observePublicPosts(currentUserId).toUiStateFlow("posts")

    val activitiesState: StateFlow<UiState<List<ActivityVideo>>> =
        repository.observeActivityVideos(currentUserId).toUiStateFlow("activities")

    val likedActivityIds: StateFlow<Set<String>> =
        repository.observeUserLikedActivityIds(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(emptySet())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())

    val likedPostIds: StateFlow<Set<String>> =
        repository.observeUserLikedPostIds(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(emptySet())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())

    val followingIds: StateFlow<Set<String>> =
        repository.observeFollowingIds(currentUserId)
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                emit(emptySet())
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptySet())

    val notificationsState: StateFlow<UiState<List<AppNotification>>> =
        repository.observeNotifications(currentUserId).toUiStateFlow("notifications")

    val unreadNotificationsCount: StateFlow<Int> =
        notificationsState.map { state ->
            if (state is UiState.Success) state.data.count { !it.readStatus } else 0
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 0)

    val collectionsState: StateFlow<UiState<List<UserCollection>>> =
        repository.observeCollections(currentUserId).toUiStateFlow("collections")

    private val _vaultBookIds = MutableStateFlow<Set<String>>(emptySet())
    val vaultBookIds = _vaultBookIds.asStateFlow()

    private val _vaultStats = MutableStateFlow(VaultStats())
    val vaultStats = _vaultStats.asStateFlow()

    private val _downloadingVaultIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadingVaultIds = _downloadingVaultIds.asStateFlow()

    private val _selectedFeedCategory = MutableStateFlow<String?>(null)
    val selectedFeedCategory = _selectedFeedCategory.asStateFlow()

    private val _searchFilter = MutableStateFlow(SearchFilterState())
    val searchFilter = _searchFilter.asStateFlow()

    val filteredSearchPosts: StateFlow<List<BookPost>> =
        combine(postsState, _searchFilter, usersById) { postsUi, filter, usersMap ->
            val posts = (postsUi as? UiState.Success)?.data ?: emptyList()
            val q = filter.query.trim().lowercase()
            val authorQ = filter.authorFilter.trim().lowercase()
            posts.filter { post ->
                val matchesCategory = filter.selectedCategory == null || post.category == filter.selectedCategory
                val matchesAuthor = authorQ.isEmpty() || post.bookAuthor.lowercase().contains(authorQ)
                val matchesAttachment = filter.attachmentFilter == null || post.attachmentType == filter.attachmentFilter.name
                val isDevPost = usersMap[post.authorId]?.developerAccount == true
                val matchesQuery = q.isEmpty() ||
                    post.title.lowercase().contains(q) ||
                    post.bookAuthor.lowercase().contains(q) ||
                    post.synopsis.lowercase().contains(q) ||
                    post.publisherName.lowercase().contains(q) ||
                    post.publisherHandle.lowercase().contains(q) ||
                    (isDevPost && (q.contains("مطور") || q.contains("developer")))
                matchesCategory && matchesAuthor && matchesAttachment && matchesQuery
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    private val _activePostIdForComments = MutableStateFlow<String?>(null)
    val activePostComments: StateFlow<UiState<List<BookComment>>> =
        _activePostIdForComments.flatMapLatest { postId ->
            if (postId == null) flowOf(UiState.Success(emptyList()))
            else repository.observeComments(postId, currentUserId)
                .map<List<BookComment>, UiState<List<BookComment>>> { UiState.Success(it) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    emit(UiState.Error((firestoreError ?: error).localizedMessage ?: "تعذر تحميل التعليقات"))
                }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), UiState.Loading)

    private val _selectedActivityTag = MutableStateFlow<String?>(null)
    val selectedActivityTag = _selectedActivityTag.asStateFlow()

    private val _videoPlayerState = MutableStateFlow<VideoPlayerState?>(null)
    val videoPlayerState = _videoPlayerState.asStateFlow()

    private val _pdfViewerState = MutableStateFlow<PdfViewerState?>(null)
    val pdfViewerState = _pdfViewerState.asStateFlow()

    private val _actionMessage = MutableStateFlow<String?>(null)
    val actionMessage = _actionMessage.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy = _isBusy.asStateFlow()

    private val _uploadProgress = MutableStateFlow<Float?>(null)
    val uploadProgress = _uploadProgress.asStateFlow()

    fun refreshVaultState(context: Context) {
        val appCtx = context.applicationContext
        viewModelScope.launch(Dispatchers.IO) {
            val ids = EncryptedBookVault.getVaultBookIds(appCtx)
            val stats = EncryptedBookVault.getVaultStats(appCtx)
            _vaultBookIds.value = ids
            _vaultStats.value = stats
        }
    }

    fun selectFeedCategory(category: String?) {
        _selectedFeedCategory.value = category
    }

    fun updateSearchQuery(query: String) {
        _searchFilter.value = _searchFilter.value.copy(query = query)
    }

    fun updateSearchCategory(category: String?) {
        _searchFilter.value = _searchFilter.value.copy(selectedCategory = category)
    }

    fun updateAuthorFilter(author: String) {
        _searchFilter.value = _searchFilter.value.copy(authorFilter = author)
    }

    fun updateAttachmentFilter(type: AttachmentType?) {
        _searchFilter.value = _searchFilter.value.copy(attachmentFilter = type)
    }

    fun clearSearchFilters() {
        _searchFilter.value = SearchFilterState()
    }

    fun openPostComments(postId: String?) {
        _activePostIdForComments.value = postId
    }

    fun clearActionMessage() {
        _actionMessage.value = null
    }

    fun saveProfile(
        displayName: String,
        handle: String,
        bio: String,
        isUpdate: Boolean,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.saveUserProfile(displayName, handle, bio, isUpdate)
            _isBusy.value = false
            result.onSuccess {
                _actionMessage.value = if (isUpdate) "تم تحديث الحساب بنجاح" else "مرحباً بك في مكتبتي"
                onSuccess()
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر حفظ بيانات الحساب"
            }
        }
    }

    fun claimLibraryAdmin(code: String, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.claimLibraryAdmin(code)
            _isBusy.value = false
            result.onSuccess {
                _actionMessage.value = "تم التفعيل ✓"
                onResult(true)
            }.onFailure {
                onResult(false)
            }
        }
    }

    fun resignLibraryAdmin(onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.resignLibraryAdmin()
            _isBusy.value = false
            result.onSuccess {
                _actionMessage.value = "تم الخروج من منصب مسؤول المكتبة ✓"
                onResult(true)
            }.onFailure {
                onResult(false)
            }
        }
    }

    fun claimDeveloperRole(code: String, onResult: (Boolean) -> Unit = {}) {
        val profile = (currentUserProfile.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            _isBusy.value = true
            val result = repository.claimDeveloperRole(code, profile)
            _isBusy.value = false
            result.onSuccess {
                _actionMessage.value = "تم تفعيل شارة IM A DEV ورقم المطور 7780 ✓"
                onResult(true)
            }.onFailure { err ->
                if (err.localizedMessage != "________!") {
                    _actionMessage.value = err.localizedMessage
                }
                onResult(false)
            }
        }
    }

    fun syncPublisherFlagIfNeeded(profile: UserProfile?, isAdmin: Boolean) {
        if (profile != null && isAdmin && !profile.publisherAccount) {
            viewModelScope.launch {
                repository.syncPublisherAccountFlag(true)
            }
        }
    }

    fun ensureChatCodeIfMissing(profile: UserProfile?) {
        if (profile != null && profile.chatCode.isNullOrBlank()) {
            viewModelScope.launch {
                repository.ensureUserChatCode(profile)
            }
        }
    }

    fun openChatByCode(code: String, onOpened: (ChatThread) -> Unit = {}) {
        val me = (currentUserProfile.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            _isBusy.value = true
            val lookup = repository.lookupChatCode(code)
            lookup.fold(
                onSuccess = { entry ->
                    if (entry == null) {
                        _isBusy.value = false
                        _actionMessage.value = "لم يتم العثور على عضو بهذا الرقم"
                    } else if (entry.userId == me.userId) {
                        _isBusy.value = false
                        _actionMessage.value = "هذا هو رقم الدردشة الخاص بك"
                    } else {
                        val openRes = repository.openOrCreateChat(me, entry)
                        _isBusy.value = false
                        openRes.onSuccess { thread ->
                            _activeChatThread.value = thread
                            repository.markChatRead(thread, me.userId)
                            onOpened(thread)
                        }.onFailure { err ->
                            _actionMessage.value = err.localizedMessage ?: "تعذر فتح المحادثة"
                        }
                    }
                },
                onFailure = { err ->
                    _isBusy.value = false
                    _actionMessage.value = err.localizedMessage ?: "الرقم غير صالح"
                }
            )
        }
    }

    fun contactDeveloper(onOpened: (ChatThread) -> Unit = {}) {
        val me = (currentUserProfile.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            _isBusy.value = true
            val lookup = repository.lookupChatCode(BadgeConstants.DEV_CHAT_CODE)
            lookup.fold(
                onSuccess = { entry ->
                    if (entry == null) {
                        _isBusy.value = false
                        _actionMessage.value = "حساب المطور (7780) غير مفعّل بعد"
                    } else if (entry.userId == me.userId) {
                        _isBusy.value = false
                        _actionMessage.value = "أنت المطور! رقمك الخاص هو 7780"
                    } else {
                        val openRes = repository.openOrCreateChat(me, entry)
                        _isBusy.value = false
                        openRes.onSuccess { thread ->
                            _activeChatThread.value = thread
                            repository.markChatRead(thread, me.userId)
                            onOpened(thread)
                        }.onFailure { err ->
                            _actionMessage.value = err.localizedMessage ?: "تعذر فتح المحادثة مع المطور"
                        }
                    }
                },
                onFailure = { err ->
                    _isBusy.value = false
                    _actionMessage.value = err.localizedMessage ?: "تعذر الوصول إلى المطور"
                }
            )
        }
    }

    fun openChatWithUser(target: UserProfile, onOpened: (ChatThread) -> Unit = {}) {
        val me = (currentUserProfile.value as? UiState.Success)?.data ?: return
        if (target.userId == me.userId) return
        val code = target.chatCode.orEmpty()
        viewModelScope.launch {
            _isBusy.value = true
            val entry = ChatCodeEntry(
                userId = target.userId,
                displayName = target.displayName,
                handle = target.handle,
                chatCode = code
            )
            val res = repository.openOrCreateChat(me, entry)
            _isBusy.value = false
            res.onSuccess { thread ->
                _activeChatThread.value = thread
                repository.markChatRead(thread, me.userId)
                onOpened(thread)
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر فتح المحادثة"
            }
        }
    }

    fun selectChatThread(thread: ChatThread) {
        _activeChatThread.value = thread
        viewModelScope.launch {
            repository.markChatRead(thread, currentUserId)
        }
    }

    fun closeActiveChat() {
        _activeChatThread.value = null
    }

    fun sendChatMessage(
        text: String,
        sharedPost: BookPost? = null,
        onSent: () -> Unit = {}
    ) {
        val me = (currentUserProfile.value as? UiState.Success)?.data ?: return
        val thread = _activeChatThread.value ?: return
        viewModelScope.launch {
            repository.sendChatMessage(thread, me, text, sharedPost)
                .onSuccess { savedMsg ->
                    localChatStore?.savePrivateMessage(currentUserId, savedMsg)
                    onSent()
                }
                .onFailure { err ->
                    _actionMessage.value = err.localizedMessage ?: "تعذر إرسال الرسالة"
                }
        }
    }

    /**
     * Pulls any waiting incoming private messages across all threads, commits them to local Room,
     * and deletes delivered copies from Firestore so the database stays empty and lightweight.
     */
    fun drainIncomingPrivateRelays(threads: List<ChatThread>) {
        val store = localChatStore ?: return
        if (threads.isEmpty()) return
        val unreadIds = threads.filter { it.unreadFor.contains(currentUserId) }.map { it.id }
        val targetIds = if (unreadIds.isNotEmpty()) unreadIds else threads.take(10).map { it.id }
        viewModelScope.launch(Dispatchers.IO) {
            val pending = repository.fetchPendingPrivateMessages(currentUserId, targetIds)
            if (pending.isNotEmpty()) {
                store.savePrivateMessages(currentUserId, pending)
                pending.forEach { msg ->
                    if (msg.senderId != currentUserId && msg.id.isNotBlank()) {
                        repository.deleteDeliveredPrivateMessage(msg.chatId, msg.id)
                    }
                }
            }
        }
    }

    fun clearLocalPrivateThread(thread: ChatThread) {
        val store = localChatStore ?: return
        viewModelScope.launch(Dispatchers.IO) {
            store.clearPrivateThread(currentUserId, thread.id)
            _actionMessage.value = "تم مسح سجل المحادثة من هذا الجهاز"
        }
    }

    // --- PUBLIC GROUP CHATS ---

    fun createPublicGroup(
        name: String,
        description: String,
        topic: String,
        onSuccess: (PublicGroup) -> Unit = {}
    ) {
        val me = (currentUserProfile.value as? UiState.Success)?.data ?: return
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.createPublicGroup(me, name, description, topic)
            _isBusy.value = false
            res.onSuccess { group ->
                _activePublicGroupFallback.value = group
                _actionMessage.value = "تم إنشاء المجموعة «${group.name}» بنجاح ✓"
                onSuccess(group)
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر إنشاء المجموعة العامة"
            }
        }
    }

    fun selectPublicGroup(group: PublicGroup) {
        _activePublicGroupFallback.value = group
    }

    fun closeActivePublicGroup() {
        _activePublicGroupFallback.value = null
    }

    fun joinPublicGroup(group: PublicGroup) {
        viewModelScope.launch {
            repository.joinPublicGroup(group)
                .onSuccess { _actionMessage.value = "انضممت إلى «${group.name}» ✓" }
                .onFailure { err -> _actionMessage.value = err.localizedMessage ?: "تعذر الانضمام إلى المجموعة" }
        }
    }

    fun leavePublicGroup(group: PublicGroup) {
        viewModelScope.launch {
            repository.leavePublicGroup(group)
                .onSuccess {
                    _actionMessage.value = "غادرت مجموعة «${group.name}»"
                    if (_activePublicGroupFallback.value?.id == group.id) {
                        _activePublicGroupFallback.value = null
                    }
                }
                .onFailure { err -> _actionMessage.value = err.localizedMessage ?: "تعذر مغادرة المجموعة" }
        }
    }

    fun sendPublicGroupMessage(
        text: String,
        sharedPost: BookPost? = null,
        onSent: () -> Unit = {}
    ) {
        val me = (currentUserProfile.value as? UiState.Success)?.data ?: return
        val group = activePublicGroup.value ?: _activePublicGroupFallback.value ?: return
        viewModelScope.launch {
            repository.sendPublicGroupMessage(group, me, text, sharedPost)
                .onSuccess { savedMsg ->
                    localChatStore?.saveGroupMessage(currentUserId, savedMsg)
                    onSent()
                }
                .onFailure { err -> _actionMessage.value = err.localizedMessage ?: "تعذر إرسال الرسالة في المجموعة" }
        }
    }

    fun clearLocalGroupHistory(group: PublicGroup) {
        val store = localChatStore ?: return
        viewModelScope.launch(Dispatchers.IO) {
            store.clearGroupHistory(currentUserId, group.id)
            _actionMessage.value = "تم مسح سجل المجموعة من هذا الجهاز"
        }
    }

    /**
     * Keeps Firestore public group message buffers lean (<= 50 recent messages and <= 7 days old).
     * Older messages remain safely cached inside each member's device-local Room database.
     */
    private fun pruneOldGroupRelayMessages(groupId: String, remoteMessages: List<PublicGroupMessage>) {
        val cutoffMs = System.currentTimeMillis() - LibraryRepository.RELAY_GROUP_TTL_MS
        val sortedDesc = remoteMessages.sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
        val excessIds = sortedDesc.drop(LibraryRepository.RELAY_GROUP_MAX_KEEP).map { it.id }.toSet()
        val canPruneAll = isDeveloper.value
        val toDelete = remoteMessages.filter { msg ->
            val ts = msg.createdAt?.toDate()?.time ?: Long.MAX_VALUE
            val isStale = ts < cutoffMs || msg.id in excessIds
            isStale && (msg.senderId == currentUserId || canPruneAll)
        }
        if (toDelete.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            toDelete.take(15).forEach { msg ->
                repository.deletePublicGroupRelayMessage(groupId, msg.id)
            }
        }
    }

    fun deletePublicGroup(group: PublicGroup) {
        viewModelScope.launch {
            repository.deletePublicGroup(group.id)
                .onSuccess {
                    localChatStore?.clearGroupHistory(currentUserId, group.id)
                    _actionMessage.value = "تم حذف مجموعة «${group.name}»"
                    if (_activePublicGroupFallback.value?.id == group.id) {
                        _activePublicGroupFallback.value = null
                    }
                }
                .onFailure { err -> _actionMessage.value = err.localizedMessage ?: "تعذر حذف المجموعة" }
        }
    }

    fun awardBadgeToUser(
        target: UserProfile,
        label: String,
        colorHex: String,
        rare: Boolean,
        badgeId: String? = null,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.awardCustomBadge(
                targetUserId = target.userId,
                targetCurrentBadges = target.customBadges,
                label = label,
                colorHex = colorHex,
                rare = rare,
                badgeId = badgeId
            )
            _isBusy.value = false
            res.onSuccess {
                _actionMessage.value = "تم منح الشارة «$label» لـ ${target.displayName} ✓"
                onDone()
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر منح الشارة"
            }
        }
    }

    fun removeBadgeFromUser(target: UserProfile, badgeId: String, label: String) {
        viewModelScope.launch {
            _isBusy.value = true
            val res = repository.removeCustomBadge(
                targetUserId = target.userId,
                targetCurrentBadges = target.customBadges,
                badgeId = badgeId
            )
            _isBusy.value = false
            res.onSuccess {
                _actionMessage.value = "تمت إزالة الشارة «$label» من ${target.displayName}"
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر إزالة الشارة"
            }
        }
    }

    fun flushReadingSeconds(seconds: Long) {
        if (seconds <= 0L) return
        viewModelScope.launch {
            repository.addReadingSeconds(seconds)
        }
    }

    fun showSecretToast(message: String) {
        _actionMessage.value = message
    }

    fun publishBookPost(
        context: Context,
        actor: UserProfile,
        title: String,
        bookAuthor: String,
        category: String,
        synopsis: String,
        attachmentType: AttachmentType,
        previewBase64: String,
        pdfFileName: String? = null,
        pdfPageCount: Int? = null,
        pdfChunkCount: Int = 0,
        pdfTempFile: File? = null,
        externalPdfUrl: String? = null,
        fileSizeBytes: Long? = null,
        onSuccess: () -> Unit
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _uploadProgress.value = if (externalPdfUrl.isNullOrBlank() && pdfChunkCount > 0 && pdfTempFile != null) 0f else null
            val result = repository.publishBookPost(
                context = context,
                actor = actor,
                title = title,
                bookAuthor = bookAuthor,
                category = category,
                synopsis = synopsis,
                attachmentType = attachmentType,
                previewBase64 = previewBase64,
                pdfFileName = pdfFileName,
                pdfPageCount = pdfPageCount,
                pdfChunkCount = pdfChunkCount,
                pdfTempFile = pdfTempFile,
                externalPdfUrl = externalPdfUrl,
                fileSizeBytes = fileSizeBytes,
                onUploadProgress = { progress ->
                    _uploadProgress.value = progress
                }
            )
            _uploadProgress.value = null
            _isBusy.value = false
            result.onSuccess { postId ->
                _actionMessage.value = "تم نشر الكتاب للجميع في المكتبة بنجاح"
                onSuccess()
                viewModelScope.launch {
                    repository.finalizePublishedPostBackground(
                        context = context,
                        postId = postId,
                        title = title,
                        synopsis = synopsis,
                        actor = actor,
                        pdfTempFile = pdfTempFile
                    )
                    refreshVaultState(context)
                }
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "فشل نشر الكتاب"
            }
        }
    }

    fun deletePost(context: Context, post: BookPost) {
        viewModelScope.launch {
            val result = repository.deletePost(context, post)
            refreshVaultState(context)
            result.onSuccess {
                _actionMessage.value = "تم حذف المنشور"
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر حذف المنشور"
            }
        }
    }

    fun toggleLike(post: BookPost) {
        val actor = (currentUserProfile.value as? UiState.Success)?.data ?: return
        val liked = likedPostIds.value.contains(post.id)
        viewModelScope.launch {
            repository.toggleLike(post, liked, actor).onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر تحديث الإعجاب"
            }
        }
    }

    fun addComment(
        post: BookPost,
        text: String,
        replyTo: BookComment? = null,
        onSuccess: () -> Unit = {}
    ) {
        val actor = (currentUserProfile.value as? UiState.Success)?.data ?: return
        val extractedMentions = MentionHelper.extractMentions(text)
        val mentionUserIds = publicUsers.value
            .filter { user -> extractedMentions.contains(user.handleLower.lowercase()) }
            .map { it.userId }
        val rootParentId = replyTo?.let { it.parentCommentId?.takeIf(String::isNotBlank) ?: it.id }
        viewModelScope.launch {
            repository.addComment(
                post = post,
                text = text,
                actor = actor,
                parentCommentId = rootParentId,
                replyToAuthorId = replyTo?.authorId,
                replyToAuthorName = replyTo?.authorName,
                replyToAuthorHandle = replyTo?.authorHandle,
                mentions = extractedMentions,
                mentionRecipientIds = mentionUserIds
            )
                .onSuccess { onSuccess() }
                .onFailure { err ->
                    _actionMessage.value = err.localizedMessage ?: "تعذر إضافة التعليق"
                }
        }
    }

    fun deleteComment(postId: String, comment: BookComment) {
        viewModelScope.launch {
            repository.deleteComment(postId, comment).onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر حذف التعليق"
            }
        }
    }

    fun toggleFollow(targetUserId: String) {
        val isFollowing = followingIds.value.contains(targetUserId)
        viewModelScope.launch {
            repository.toggleFollow(targetUserId, isFollowing).onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر تحديث المتابعة"
            }
        }
    }

    fun createCollection(
        name: String,
        interestCategory: String,
        description: String,
        initialPostId: String? = null,
        onSuccess: () -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.createCollection(name, interestCategory, description, initialPostId)
                .onSuccess {
                    _actionMessage.value = "تم إنشاء القائمة بنجاح"
                    onSuccess()
                }
                .onFailure { err ->
                    _actionMessage.value = err.localizedMessage ?: "تعذر إنشاء القائمة"
                }
        }
    }

    fun togglePostInCollection(collection: UserCollection, postId: String) {
        viewModelScope.launch {
            val added = !collection.postIds.contains(postId)
            repository.togglePostInCollection(collection, postId)
                .onSuccess {
                    _actionMessage.value = if (added) "تمت الإضافة إلى \"${collection.name}\"" else "تمت الإزالة من \"${collection.name}\""
                }
                .onFailure { err ->
                    _actionMessage.value = err.localizedMessage ?: "تعذر تحديث القائمة"
                }
        }
    }

    fun deleteCollection(collectionId: String) {
        viewModelScope.launch {
            repository.deleteCollection(collectionId)
                .onSuccess { _actionMessage.value = "تم حذف القائمة" }
                .onFailure { err -> _actionMessage.value = err.localizedMessage ?: "تعذر حذف القائمة" }
        }
    }

    fun markNotificationRead(notificationId: String) {
        viewModelScope.launch {
            repository.markNotificationRead(notificationId)
        }
    }

    fun markAllNotificationsRead() {
        val notifications = (notificationsState.value as? UiState.Success)?.data ?: return
        val unreadIds = notifications.filter { !it.readStatus }.map { it.id }
        if (unreadIds.isEmpty()) return
        viewModelScope.launch {
            repository.markAllNotificationsRead(unreadIds)
        }
    }

    fun downloadBookToEncryptedVault(context: Context, post: BookPost) {
        if (EncryptedBookVault.isBookInVault(context, post.id)) {
            refreshVaultState(context)
            _actionMessage.value = "الكتاب محفوظ ومشفر بالفعل على جهازك"
            return
        }
        viewModelScope.launch {
            _downloadingVaultIds.value = _downloadingVaultIds.value + post.id
            val res = repository.ensurePdfDecryptedFile(
                context = context,
                post = post,
                keepDecryptedForViewer = false
            )
            _downloadingVaultIds.value = _downloadingVaultIds.value - post.id
            refreshVaultState(context)
            res.onSuccess {
                _actionMessage.value = "تم تحميل الكتاب وتشفيره في مجلد التطبيق"
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر تحميل الكتاب"
            }
        }
    }

    fun openPdfViewer(context: Context, post: BookPost) {
        viewModelScope.launch {
            _pdfViewerState.value = PdfViewerState(
                isLoading = true,
                postId = post.id,
                postTitle = post.title,
                progress = 0f
            )
            val fileRes = repository.ensurePdfDecryptedFile(
                context = context,
                post = post,
                keepDecryptedForViewer = true,
                onDownloadProgress = { pct ->
                    val current = _pdfViewerState.value
                    if (current != null && current.isLoading && current.postId == post.id) {
                        _pdfViewerState.value = current.copy(progress = pct)
                    }
                }
            )
            refreshVaultState(context)
            fileRes.fold(
                onSuccess = { file ->
                    _pdfViewerState.value = PdfViewerState(
                        isLoading = false,
                        postId = post.id,
                        postTitle = post.title,
                        pdfFile = file,
                        pageCount = (post.pdfPageCount ?: 1L).toInt().coerceAtLeast(1)
                    )
                    viewModelScope.launch {
                        repository.recordBookOpened(post.id)
                    }
                },
                onFailure = { err ->
                    _pdfViewerState.value = PdfViewerState(
                        isLoading = false,
                        postId = post.id,
                        postTitle = post.title,
                        error = err.localizedMessage ?: "تعذر فك تشفير أو تحميل ملف PDF"
                    )
                }
            )
        }
    }

    fun closePdfViewer(context: Context) {
        val currentId = _pdfViewerState.value?.postId
        if (!currentId.isNullOrBlank()) {
            // Wipe decrypted temp file when closing reader; encrypted .enc file stays safe in filesDir
            EncryptedBookVault.deleteTempDecryptedFile(context, currentId)
        }
        _pdfViewerState.value = null
    }

    fun selectActivityTag(tag: String?) {
        _selectedActivityTag.value = tag
    }

    fun publishActivityVideo(
        context: Context,
        actor: UserProfile,
        title: String,
        description: String,
        activityTag: String,
        thumbnailBase64: String,
        videoFileName: String? = null,
        durationSeconds: Long? = null,
        videoChunkCount: Int = 0,
        videoTempFile: File? = null,
        externalVideoUrl: String? = null,
        fileSizeBytes: Long? = null,
        onSuccess: () -> Unit
    ) {
        viewModelScope.launch {
            _isBusy.value = true
            _uploadProgress.value = if (externalVideoUrl.isNullOrBlank() && videoChunkCount > 0 && videoTempFile != null) 0f else null
            val result = repository.publishActivityVideo(
                context = context,
                actor = actor,
                title = title,
                description = description,
                activityTag = activityTag,
                thumbnailBase64 = thumbnailBase64,
                videoFileName = videoFileName,
                durationSeconds = durationSeconds,
                videoChunkCount = videoChunkCount,
                videoTempFile = videoTempFile,
                externalVideoUrl = externalVideoUrl,
                fileSizeBytes = fileSizeBytes,
                onUploadProgress = { progress ->
                    _uploadProgress.value = progress
                }
            )
            _uploadProgress.value = null
            _isBusy.value = false
            result.onSuccess {
                _actionMessage.value = "تم نشر فيديو النشاط للجميع بنجاح"
                onSuccess()
            }.onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "فشل نشر فيديو النشاط"
            }
        }
    }

    fun deleteActivityVideo(context: Context, activity: ActivityVideo) {
        viewModelScope.launch {
            repository.deleteActivityVideo(context, activity)
                .onSuccess { _actionMessage.value = "تم حذف فيديو النشاط" }
                .onFailure { err -> _actionMessage.value = err.localizedMessage ?: "تعذر حذف فيديو النشاط" }
        }
    }

    fun toggleActivityLike(activity: ActivityVideo) {
        val liked = likedActivityIds.value.contains(activity.id)
        viewModelScope.launch {
            repository.toggleActivityLike(activity, liked).onFailure { err ->
                _actionMessage.value = err.localizedMessage ?: "تعذر تحديث الإعجاب"
            }
        }
    }

    fun openActivityVideo(context: Context, activity: ActivityVideo) {
        viewModelScope.launch {
            _videoPlayerState.value = VideoPlayerState(
                isLoading = true,
                activityId = activity.id,
                title = activity.title,
                description = activity.description,
                progress = 0f
            )
            val res = repository.ensureActivityVideoFile(
                context = context,
                activity = activity,
                onDownloadProgress = { pct ->
                    val current = _videoPlayerState.value
                    if (current != null && current.isLoading && current.activityId == activity.id) {
                        _videoPlayerState.value = current.copy(progress = pct)
                    }
                }
            )
            res.fold(
                onSuccess = { file ->
                    _videoPlayerState.value = VideoPlayerState(
                        isLoading = false,
                        activityId = activity.id,
                        title = activity.title,
                        description = activity.description,
                        videoFile = file
                    )
                },
                onFailure = { err ->
                    _videoPlayerState.value = VideoPlayerState(
                        isLoading = false,
                        activityId = activity.id,
                        title = activity.title,
                        description = activity.description,
                        error = err.localizedMessage ?: "تعذر تحميل أو تشغيل فيديو النشاط"
                    )
                }
            )
        }
    }

    fun closeActivityVideo() {
        _videoPlayerState.value = null
    }

    private companion object {
        const val TAG = "LibraryVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}

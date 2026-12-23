package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.BadgeConstants
import com.example.model.BookPost
import com.example.model.ChatCodeHelper
import com.example.model.ChatMessage
import com.example.model.ChatThread
import com.example.model.PublicGroup
import com.example.model.PublicGroupMessage
import com.example.model.UiState
import com.example.model.UserProfile
import com.example.model.resolveUserBadges
import com.example.ui.components.EmptyStateView
import com.example.ui.components.UserAvatarBadge
import com.example.ui.components.UserBadgesRow
import com.example.ui.components.formatRelativeTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    currentUser: UserProfile,
    usersById: Map<String, UserProfile>,
    threads: List<ChatThread>,
    activeThread: ChatThread?,
    messagesState: UiState<List<ChatMessage>>,
    allPosts: List<BookPost>,
    isBusy: Boolean,
    onOpenChatByCode: (String) -> Unit,
    onContactDeveloper: () -> Unit,
    onSelectThread: (ChatThread) -> Unit,
    onCloseThread: () -> Unit,
    onSendMessage: (text: String, sharedPost: BookPost?, onSent: () -> Unit) -> Unit,
    onOpenSharedBook: (BookPost) -> Unit,
    onNotifyCopied: (String) -> Unit,
    publicGroups: List<PublicGroup> = emptyList(),
    activeGroup: PublicGroup? = null,
    activeGroupMessagesState: UiState<List<PublicGroupMessage>> = UiState.Success(emptyList()),
    isDeveloper: Boolean = false,
    onCreatePublicGroup: (name: String, description: String, topic: String, onSuccess: () -> Unit) -> Unit = { _, _, _, _ -> },
    onSelectPublicGroup: (PublicGroup) -> Unit = {},
    onClosePublicGroup: () -> Unit = {},
    onJoinPublicGroup: (PublicGroup) -> Unit = {},
    onLeavePublicGroup: (PublicGroup) -> Unit = {},
    onDeletePublicGroup: (PublicGroup) -> Unit = {},
    onSendGroupMessage: (text: String, sharedPost: BookPost?, onSent: () -> Unit) -> Unit = { _, _, _ -> },
    localStoredMessagesCount: Int = 0,
    onClearLocalThread: (ChatThread) -> Unit = {},
    onClearLocalGroup: (PublicGroup) -> Unit = {}
) {
    val clipboard = LocalClipboardManager.current

    if (activeThread != null) {
        BackHandler { onCloseThread() }
        ActiveChatThreadView(
            currentUser = currentUser,
            thread = activeThread,
            otherProfile = usersById[activeThread.otherUserId(currentUser.userId)],
            messagesState = messagesState,
            allPosts = allPosts,
            onBack = onCloseThread,
            onSendMessage = onSendMessage,
            onOpenSharedBook = onOpenSharedBook,
            onClearLocalHistory = { onClearLocalThread(activeThread) }
        )
        return
    }

    if (activeGroup != null) {
        ActivePublicGroupView(
            currentUser = currentUser,
            group = activeGroup,
            usersById = usersById,
            messagesState = activeGroupMessagesState,
            allPosts = allPosts,
            isDeveloper = isDeveloper,
            onBack = onClosePublicGroup,
            onJoin = { onJoinPublicGroup(activeGroup) },
            onLeave = { onLeavePublicGroup(activeGroup) },
            onDelete = { onDeletePublicGroup(activeGroup) },
            onSendMessage = onSendGroupMessage,
            onOpenSharedBook = onOpenSharedBook,
            onClearLocalHistory = { onClearLocalGroup(activeGroup) }
        )
        return
    }

    var selectedMode by remember { mutableStateOf(0) } // 0 = Private, 1 = Public Groups
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var codeInput by remember { mutableStateOf("") }
    var codeError by remember { mutableStateOf<String?>(null) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("chat_screen")
    ) {
        // Temporary relay status banner
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("relay_status_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.PhoneAndroid,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "محفوظة محلياً على جهازك (Firestore وسيط مؤقت)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "الرسائل الخاصة تُحذف من الخادم تلقائياً بعد استلامها • المجموعات تحتفظ بآخر 50 رسالة أو 7 أيام فقط",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.testTag("local_stored_count_badge")
                    ) {
                        Text(
                            text = "$localStoredMessagesCount",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        // Mode switcher: Private Chats vs Public Groups
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedMode == 0,
                    onClick = { selectedMode = 0 },
                    label = {
                        Text(
                            text = "الخاصة (${threads.size})",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("chat_mode_private")
                )
                FilterChip(
                    selected = selectedMode == 1,
                    onClick = { selectedMode = 1 },
                    label = {
                        Text(
                            text = "المجموعات العامة (${publicGroups.size})",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Groups,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("chat_mode_groups")
                )
            }
        }

        // Always-accessible prominent button to create a public group
        if (selectedMode == 1) {
            item {
                Button(
                    onClick = { showCreateGroupDialog = true },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("create_public_group_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("إنشاء مجموعة عامة", fontWeight = FontWeight.Bold)
                }
            }

            if (publicGroups.isEmpty()) {
                item {
                    EmptyStateView(
                        title = "لا توجد مجموعات عامة بعد",
                        subtitle = "اضغط «إنشاء مجموعة عامة» لفتح مساحة نقاش وتبادل كتب مع الجميع"
                    )
                }
            } else {
                items(publicGroups, key = { "grp_${it.id}" }) { group ->
                    PublicGroupCard(
                        group = group,
                        currentUserId = currentUser.userId,
                        onOpen = { onSelectPublicGroup(group) },
                        onJoin = { onJoinPublicGroup(group) }
                    )
                }
            }
        } else {
        // My permanent private chat code card
        item {
            val myCode = currentUser.chatCode ?: "-----"
            val isDevCode = myCode == BadgeConstants.DEV_CHAT_CODE
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (isDevCode) Color(0xFF0A1410) else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("my_chat_code_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isDevCode) Color(0xFF39FF14).copy(alpha = 0.16f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = "رقم الدردشة الخاص",
                                tint = if (isDevCode) Color(0xFF39FF14) else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isDevCode) "رقمك الخاص (المطور)" else "رقم الدردشة الخاص بك",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isDevCode) Color(0xFFCBD5E1) else MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = myCode,
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 4.sp,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            color = if (isDevCode) Color(0xFF39FF14) else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("my_chat_code_value")
                        )
                        Text(
                            text = "للخصوصية: شارك هذا الرقم فقط مع أصدقائك لمراسلتك",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isDevCode) Color(0xFF94A3B8) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            if (currentUser.chatCode != null) {
                                clipboard.setText(AnnotatedString(currentUser.chatCode))
                                onNotifyCopied("تم نسخ رقم الدردشة: ${currentUser.chatCode}")
                            }
                        },
                        modifier = Modifier.testTag("copy_chat_code_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "نسخ الرقم",
                            tint = if (isDevCode) Color(0xFF39FF14) else MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Start chat by friend's 5-digit privacy code (or 7780 for Developer)
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "بدء محادثة جديدة برقم صديقك",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = codeInput,
                            onValueChange = { raw ->
                                val digits = raw.filter { it.isDigit() }.take(5)
                                codeInput = digits
                                codeError = null
                            },
                            placeholder = { Text("رقم من 5 أرقام أو 7780") },
                            leadingIcon = { Icon(Icons.Default.PersonSearch, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = codeError != null,
                            supportingText = codeError?.let { msg -> { Text(msg) } },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("chat_code_lookup_input")
                        )
                        Button(
                            onClick = {
                                if (!ChatCodeHelper.isValidLookupCode(codeInput)) {
                                    codeError = "أدخل 5 أرقام (أو 7780)"
                                } else {
                                    onOpenChatByCode(codeInput)
                                    codeInput = ""
                                }
                            },
                            enabled = !isBusy && codeInput.length >= 4,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(56.dp)
                                .testTag("chat_code_lookup_btn")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Text("بدء")
                            }
                        }
                    }

                    if (!currentUser.developerAccount) {
                        Spacer(modifier = Modifier.height(4.dp))
                        FilledTonalButton(
                            onClick = onContactDeveloper,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("chat_contact_dev_btn")
                        ) {
                            Icon(Icons.Default.SupportAgent, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("التواصل مع المطور (7780)")
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    FilledTonalButton(
                        onClick = { showCreateGroupDialog = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("create_public_group_btn")
                    ) {
                        Icon(Icons.Default.Groups, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("إنشاء مجموعة عامة")
                    }
                }
            }
        }

        item {
            Text(
                text = "المحادثات (${threads.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (threads.isEmpty()) {
            item {
                EmptyStateView(
                    title = "لا توجد محادثات بعد",
                    subtitle = "أدخل رقم صديقك المكون من 5 أرقام لتبادل الرسائل واقتراح الكتب"
                )
            }
        } else {
            items(threads, key = { it.id }) { thread ->
                val otherId = thread.otherUserId(currentUser.userId)
                val otherProfile = usersById[otherId]
                val otherName = otherProfile?.displayName ?: thread.otherUserName(currentUser.userId)
                val otherCode = otherProfile?.chatCode ?: thread.otherUserChatCode(currentUser.userId)
                val otherBadges = remember(otherProfile) { resolveUserBadges(otherProfile) }
                val isUnread = thread.unreadFor.contains(currentUser.userId)

                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isUnread) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        else MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectThread(thread) }
                        .testTag("chat_thread_${thread.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UserAvatarBadge(displayName = otherName, userId = otherId, sizeDp = 46)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = otherName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = formatRelativeTime(thread.lastMessageAt ?: thread.updatedAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (otherBadges.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                UserBadgesRow(badges = otherBadges, compact = true)
                            }
                            Spacer(modifier = Modifier.height(3.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = thread.lastMessageText.ifBlank { "محادثة جديدة • #$otherCode" },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isUnread) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isUnread) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isUnread) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        } // end private mode else block
    }

    if (showCreateGroupDialog) {
        CreatePublicGroupDialog(
            isBusy = isBusy,
            onDismiss = { showCreateGroupDialog = false },
            onCreate = { name, desc, topic ->
                onCreatePublicGroup(name, desc, topic) {
                    showCreateGroupDialog = false
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActiveChatThreadView(
    currentUser: UserProfile,
    thread: ChatThread,
    otherProfile: UserProfile?,
    messagesState: UiState<List<ChatMessage>>,
    allPosts: List<BookPost>,
    onBack: () -> Unit,
    onSendMessage: (text: String, sharedPost: BookPost?, onSent: () -> Unit) -> Unit,
    onOpenSharedBook: (BookPost) -> Unit,
    onClearLocalHistory: () -> Unit = {}
) {
    val otherId = thread.otherUserId(currentUser.userId)
    val otherName = otherProfile?.displayName ?: thread.otherUserName(currentUser.userId)
    val otherCode = otherProfile?.chatCode ?: thread.otherUserChatCode(currentUser.userId)
    val otherBadges = remember(otherProfile) { resolveUserBadges(otherProfile) }

    var inputText by remember { mutableStateOf("") }
    var showBookPicker by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val messages = (messagesState as? UiState.Success)?.data ?: emptyList()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Thread Header
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_btn")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                }
                UserAvatarBadge(displayName = otherName, userId = otherId, sizeDp = 40)
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = otherName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (otherBadges.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        UserBadgesRow(badges = otherBadges, compact = true)
                    }
                    if (otherCode.isNotBlank()) {
                        Text(
                            text = "#$otherCode",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(
                    onClick = onClearLocalHistory,
                    modifier = Modifier.testTag("chat_clear_local_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = "مسح السجل المحلي",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Messages List
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (messagesState) {
                is UiState.Loading -> {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
                is UiState.Error -> {
                    Text(
                        text = messagesState.message,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.align(Alignment.Center).padding(20.dp)
                    )
                }
                is UiState.Success -> {
                    if (messages.isEmpty()) {
                        Text(
                            text = "ابدأ المحادثة أو شارك كتاباً مع $otherName",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center).padding(24.dp)
                        )
                    } else {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(messages, key = { it.id }) { msg ->
                                val isMine = msg.senderId == currentUser.userId
                                ChatMessageBubble(
                                    message = msg,
                                    isMine = isMine,
                                    onOpenSharedBook = { postId ->
                                        val post = allPosts.firstOrNull { it.id == postId }
                                        if (post != null) onOpenSharedBook(post)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Composer
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { showBookPicker = true },
                    modifier = Modifier.testTag("chat_share_book_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.MenuBook,
                        contentDescription = "مشاركة كتاب",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { if (it.length <= 1000) inputText = it },
                    placeholder = { Text("اكتب رسالة...") },
                    maxLines = 3,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_message_input")
                )
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(
                    onClick = {
                        val txt = inputText.trim()
                        if (txt.isNotEmpty()) {
                            onSendMessage(txt, null) { inputText = "" }
                        }
                    },
                    enabled = inputText.isNotBlank(),
                    modifier = Modifier.testTag("chat_send_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "إرسال",
                        tint = if (inputText.isNotBlank()) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    if (showBookPicker) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var bookQuery by remember { mutableStateOf("") }
        val filteredBooks = remember(allPosts, bookQuery) {
            val q = bookQuery.trim().lowercase()
            if (q.isEmpty()) allPosts
            else allPosts.filter {
                it.title.lowercase().contains(q) || it.bookAuthor.lowercase().contains(q)
            }
        }
        ModalBottomSheet(onDismissRequest = { showBookPicker = false }, sheetState = sheetState) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "اختر كتاباً لمشاركته",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = bookQuery,
                    onValueChange = { bookQuery = it },
                    placeholder = { Text("ابحث عن كتاب...") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filteredBooks, key = { it.id }) { book ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSendMessage("أقترح عليك قراءة هذا الكتاب!", book) {
                                        showBookPicker = false
                                    }
                                }
                                .testTag("chat_pick_book_${book.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = book.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${book.bookAuthor} • ${book.category}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(16.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(
    message: ChatMessage,
    isMine: Boolean,
    onOpenSharedBook: (String) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = if (isMine) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isMine) 16.dp else 4.dp,
                bottomEnd = if (isMine) 4.dp else 16.dp
            ),
            modifier = Modifier.widthIn(max = 290.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                if (!message.sharedPostId.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onOpenSharedBook(message.sharedPostId) }
                            .padding(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                contentDescription = "فتح الكتاب",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = message.sharedPostTitle ?: "كتاب مشارك",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!message.sharedPostAuthor.isNullOrBlank()) {
                                    Text(
                                        text = message.sharedPostAuthor,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    if (message.text.isNotBlank()) Spacer(modifier = Modifier.height(6.dp))
                }
                if (message.text.isNotBlank()) {
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = formatRelativeTime(message.createdAt),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

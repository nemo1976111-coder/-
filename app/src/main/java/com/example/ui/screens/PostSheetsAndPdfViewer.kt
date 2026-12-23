package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.AssistChip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.DjvuRenderTier
import com.example.data.MediaUtils
import com.example.model.BookComment
import com.example.model.BookPost
import com.example.model.MentionHelper
import com.example.model.UiState
import com.example.model.UserCollection
import com.example.model.UserProfile
import com.example.model.resolveUserBadges
import com.example.ui.components.Base64Image
import com.example.ui.components.UserAvatarBadge
import com.example.ui.components.UserBadgesRow
import com.example.ui.components.formatRelativeTime
import com.example.viewmodel.PdfViewerState
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs

@Composable
private fun rememberMentionAnnotatedText(text: String, mentionColor: Color) =
    remember(text, mentionColor) {
        val regex = Regex("@[\\p{L}\\p{N}_.-]{1,34}")
        buildAnnotatedString {
            append(text)
            regex.findAll(text).forEach { match ->
                addStyle(
                    style = SpanStyle(
                        color = mentionColor,
                        fontWeight = FontWeight.Bold
                    ),
                    start = match.range.first,
                    end = match.range.last + 1
                )
            }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsBottomSheet(
    post: BookPost,
    commentsState: UiState<List<BookComment>>,
    currentUserId: String,
    usersById: Map<String, UserProfile> = emptyMap(),
    allUsers: List<UserProfile> = emptyList(),
    onDismiss: () -> Unit,
    onSendComment: (text: String, replyTo: BookComment?) -> Unit,
    onDeleteComment: (BookComment) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var commentText by remember { mutableStateOf("") }
    var replyToComment by remember { mutableStateOf<BookComment?>(null) }

    val mentionQuery = remember(commentText) { MentionHelper.activeMentionQuery(commentText) }
    val mentionSuggestions = remember(mentionQuery, allUsers) {
        if (mentionQuery == null) emptyList()
        else {
            val q = mentionQuery.lowercase()
            allUsers.filter { user ->
                q.isEmpty() ||
                    user.handleLower.removePrefix("@").contains(q) ||
                    user.displayName.lowercase().contains(q)
            }.take(8)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 320.dp, max = 620.dp)
                .imePadding()
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = "${stringResource(id = R.string.comments_title)} • ${post.title}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider()

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (commentsState) {
                    is UiState.Loading -> {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }
                    is UiState.Error -> {
                        Text(
                            text = commentsState.message,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(16.dp)
                        )
                    }
                    is UiState.Success -> {
                        if (commentsState.data.isEmpty()) {
                            Text(
                                text = "لا توجد تعليقات بعد. كن أول من يعلّق!",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.Center)
                            )
                        } else {
                            val topLevel = remember(commentsState.data) {
                                val ids = commentsState.data.map { it.id }.toSet()
                                commentsState.data.filter {
                                    it.parentCommentId.isNullOrBlank() || !ids.contains(it.parentCommentId)
                                }
                            }
                            val repliesByParent = remember(commentsState.data) {
                                commentsState.data
                                    .filter { !it.parentCommentId.isNullOrBlank() }
                                    .groupBy { it.parentCommentId!! }
                            }

                            LazyColumn(
                                contentPadding = PaddingValues(vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(topLevel, key = { it.id }) { comment ->
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        CommentItemCard(
                                            comment = comment,
                                            authorProfile = usersById[comment.authorId],
                                            currentUserId = currentUserId,
                                            isReply = false,
                                            onReplyClick = {
                                                replyToComment = comment
                                                if (!commentText.contains(comment.authorHandle, ignoreCase = true)) {
                                                    commentText = MentionHelper.insertMention(commentText, comment.authorHandle)
                                                }
                                            },
                                            onDeleteClick = { onDeleteComment(comment) }
                                        )
                                        val childReplies = repliesByParent[comment.id].orEmpty()
                                        if (childReplies.isNotEmpty()) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 22.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                childReplies.forEach { reply ->
                                                    CommentItemCard(
                                                        comment = reply,
                                                        authorProfile = usersById[reply.authorId],
                                                        currentUserId = currentUserId,
                                                        isReply = true,
                                                        onReplyClick = {
                                                            replyToComment = reply
                                                            if (!commentText.contains(reply.authorHandle, ignoreCase = true)) {
                                                                commentText = MentionHelper.insertMention(commentText, reply.authorHandle)
                                                            }
                                                        },
                                                        onDeleteClick = { onDeleteComment(reply) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // Reply banner
            val activeReply = replyToComment
            if (activeReply != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                        .testTag("replying_to_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Reply,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "الرد على ${activeReply.authorName} (${activeReply.authorHandle})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        IconButton(
                            onClick = { replyToComment = null },
                            modifier = Modifier.testTag("cancel_reply_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "إلغاء الرد",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Live @mention autocomplete suggestions
            if (mentionSuggestions.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mention_suggestions_row")
                ) {
                    items(mentionSuggestions, key = { it.userId }) { user ->
                        AssistChip(
                            onClick = {
                                commentText = MentionHelper.insertMention(commentText, user.handle)
                            },
                            label = {
                                Text("${user.displayName} ${user.handle}", style = MaterialTheme.typography.labelSmall)
                            },
                            modifier = Modifier.testTag("mention_chip_${user.userId}")
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = commentText,
                    onValueChange = { if (it.length <= 600) commentText = it },
                    placeholder = {
                        Text(
                            if (activeReply != null) "اكتب ردك... (استخدم @ للتاغ)"
                            else "اكتب تعليقك... (استخدم @ لعمل تاغ)"
                        )
                    },
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("comment_input_field")
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        val trimmed = commentText.trim()
                        if (trimmed.isNotEmpty()) {
                            onSendComment(trimmed, replyToComment)
                            commentText = ""
                            replyToComment = null
                        }
                    },
                    enabled = commentText.trim().isNotEmpty(),
                    modifier = Modifier.testTag("send_comment_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "إرسال التعليق",
                        tint = if (commentText.trim().isNotEmpty())
                            MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun CommentItemCard(
    comment: BookComment,
    authorProfile: UserProfile?,
    currentUserId: String,
    isReply: Boolean,
    onReplyClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val badges = remember(authorProfile) { resolveUserBadges(authorProfile) }
    val annotatedText = rememberMentionAnnotatedText(comment.text, MaterialTheme.colorScheme.primary)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isReply) MaterialTheme.colorScheme.surfaceContainer
        else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("comment_item_${comment.id}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top
        ) {
            UserAvatarBadge(
                displayName = comment.authorName,
                userId = comment.authorId,
                sizeDp = if (isReply) 30 else 36
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = comment.authorName,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                if (badges.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    UserBadgesRow(badges = badges, compact = true)
                }
                Text(
                    text = comment.authorHandle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                if (!comment.replyToAuthorHandle.isNullOrBlank() && isReply) {
                    Text(
                        text = "رداً على ${comment.replyToAuthorHandle}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = annotatedText,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = formatRelativeTime(comment.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onReplyClick() }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("comment_reply_btn_${comment.id}")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Reply,
                            contentDescription = "رد على التعليق",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "رد",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            if (comment.authorId == currentUserId) {
                IconButton(onClick = onDeleteClick) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "حذف التعليق",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveToCollectionSheet(
    post: BookPost,
    collections: List<UserCollection>,
    onDismiss: () -> Unit,
    onToggleInCollection: (UserCollection) -> Unit,
    onCreateNewCollection: (name: String, interest: String, description: String) -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "حفظ \"${post.title}\" في قوائمي",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = { showCreateDialog = true },
                    modifier = Modifier.testTag("sheet_new_collection_btn")
                ) {
                    Icon(Icons.Default.Add, null, Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("قائمة جديدة")
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (collections.isEmpty()) {
                Text(
                    text = "لا توجد لديك قوائم بعد. أنشئ قائمة جديدة لحفظ الكتاب فيها.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 20.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(collections, key = { it.id }) { col ->
                        val isIn = col.postIds.contains(post.id)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleInCollection(col) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = isIn,
                                    onCheckedChange = { onToggleInCollection(col) }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = col.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${col.interestCategory} • ${col.postIds.size} كتاب",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    if (showCreateDialog) {
        CreateCollectionDialog(
            onDismiss = { showCreateDialog = false },
            onCreate = { name, interest, desc ->
                onCreateNewCollection(name, interest, desc)
                showCreateDialog = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserProfileSheet(
    userProfile: UserProfile,
    userPosts: List<BookPost>,
    currentUserId: String,
    isFollowing: Boolean,
    onToggleFollow: () -> Unit,
    onOpenPostPdf: (BookPost) -> Unit,
    onOpenPostComments: (BookPost) -> Unit,
    onDismiss: () -> Unit,
    isCurrentUserDeveloper: Boolean = false,
    onManageBadges: ((UserProfile) -> Unit)? = null,
    onStartChat: ((UserProfile) -> Unit)? = null
) {
    val badges = remember(userProfile) { resolveUserBadges(userProfile) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            UserAvatarBadge(
                displayName = userProfile.displayName,
                userId = userProfile.userId,
                sizeDp = 64
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = userProfile.displayName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            if (badges.isNotEmpty()) {
                Spacer(modifier = Modifier.height(5.dp))
                UserBadgesRow(badges = badges, compact = false, centered = true)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = userProfile.handle,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            if (userProfile.bio.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = userProfile.bio,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Text("${userPosts.size} منشور", style = MaterialTheme.typography.labelLarge)
                Text("${userProfile.followersCount} متابِع", style = MaterialTheme.typography.labelLarge)
            }
            if (userProfile.userId != currentUserId) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = onToggleFollow,
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(
                            imageVector = if (isFollowing) Icons.Default.Check else Icons.Outlined.PersonAdd,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isFollowing) "متابَع" else "متابعة")
                    }
                    if (onStartChat != null && !userProfile.chatCode.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = {
                                onDismiss()
                                onStartChat(userProfile)
                            },
                            shape = RoundedCornerShape(50)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, null, Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("مراسلة")
                        }
                    }
                }
            }
            if (isCurrentUserDeveloper && onManageBadges != null) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onManageBadges(userProfile)
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.testTag("profile_sheet_manage_badges_btn")
                ) {
                    Icon(Icons.Default.Security, null, Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("منح / إدارة الشارات")
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(userPosts, key = { it.id }) { post ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                if (post.attachmentType == "PDF") onOpenPostPdf(post)
                                else onOpenPostComments(post)
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Base64Image(
                                base64 = post.previewBase64,
                                contentDescription = post.title,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(post.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("${post.category} • ${post.bookAuthor}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}

@Composable
fun ImageLightboxDialog(
    post: BookPost,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f))
                .clickable { onDismiss() }
        ) {
            Base64Image(
                base64 = post.previewBase64,
                contentDescription = post.title,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentScale = ContentScale.Fit
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(20.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "إغلاق",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}

private data class CachedPageEntry(
    val bitmap: Bitmap,
    val tier: DjvuRenderTier
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    state: PdfViewerState,
    onClose: () -> Unit,
    onReadingSecondsTick: (Long) -> Unit = {},
    sessionFactory: (File) -> MediaUtils.BookPageRenderer = { MediaUtils.BookPageSession(it) }
) {
    BackHandler { onClose() }

    val pageSession = remember(state.pdfFile) {
        state.pdfFile?.let { file ->
            try {
                sessionFactory(file)
            } catch (_: Exception) {
                null
            }
        }
    }
    val totalPages = pageSession?.pageCount ?: state.pageCount
    val pagerCount = maxOf(totalPages, 1)
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pagerCount })
    val currentPage = pagerState.currentPage

    // Cumulative reading timer (ticks every second while active, flushes every 30s and on close)
    var pendingSeconds by remember(state.postId) { mutableStateOf(0L) }
    val isActivelyReading = state.pdfFile != null && !state.isLoading && state.error == null
    LaunchedEffect(isActivelyReading, state.postId) {
        if (!isActivelyReading) return@LaunchedEffect
        while (true) {
            delay(1_000L)
            pendingSeconds += 1L
            if (pendingSeconds >= 30L) {
                onReadingSecondsTick(pendingSeconds)
                pendingSeconds = 0L
            }
        }
    }
    DisposableEffect(state.postId) {
        onDispose {
            if (pendingSeconds > 0L) {
                onReadingSecondsTick(pendingSeconds)
                pendingSeconds = 0L
            }
        }
    }

    // Smooth pinch / double-tap zoom state (resets on swipe to another page)
    var zoomScale by remember(state.pdfFile, currentPage) { mutableFloatStateOf(1f) }
    var panOffset by remember(state.pdfFile, currentPage) { mutableStateOf(Offset.Zero) }

    // Tight 3-page memory-managed cache (active page boosted to 200 DPI RGB_565, neighbors 110 DPI RGB_565)
    val pageCache = remember(state.pdfFile) { mutableStateMapOf<Int, CachedPageEntry>() }
    val failedPages = remember(state.pdfFile) { mutableStateMapOf<Int, Boolean>() }

    DisposableEffect(pageSession) {
        onDispose {
            pageCache.clear()
            failedPages.clear()
            pageSession?.close()
        }
    }

    LaunchedEffect(pageSession, currentPage) {
        val session = pageSession
        if (session == null) {
            if (state.pdfFile != null) {
                failedPages[currentPage] = true
            }
            return@LaunchedEffect
        }

        fun trimMemoryCache() {
            while (pageCache.size > 3) {
                val furthestKey = pageCache.keys.maxByOrNull { abs(it - currentPage) }
                    ?: break
                if (furthestKey == currentPage) break
                pageCache.remove(furthestKey)
            }
        }

        val existing = pageCache[currentPage]
        if (existing != null && existing.tier == DjvuRenderTier.BOOSTED_200) {
            failedPages.remove(currentPage)
        } else {
            // Automatic 200 DPI resolution & contrast booster for the active page
            val boosted = session.renderPage(currentPage, DjvuRenderTier.BOOSTED_200)
            if (boosted != null) {
                pageCache[currentPage] = CachedPageEntry(boosted, DjvuRenderTier.BOOSTED_200)
                failedPages.remove(currentPage)
            } else if (!pageCache.containsKey(currentPage)) {
                failedPages[currentPage] = true
            }
        }
        trimMemoryCache()

        // Lightweight 110 DPI RGB_565 prefetch for instant swipe turns with minimal RAM
        val neighbors = listOf(currentPage + 1, currentPage - 1)
        for (idx in neighbors) {
            if (idx in 0 until session.pageCount && !pageCache.containsKey(idx)) {
                session.renderPage(idx, DjvuRenderTier.FAST_PREVIEW)?.let { preview ->
                    pageCache[idx] = CachedPageEntry(preview, DjvuRenderTier.FAST_PREVIEW)
                    trimMemoryCache()
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.postTitle, maxLines = 1, style = MaterialTheme.typography.titleMedium)
                        if (totalPages > 0) {
                            Text(
                                text = "صفحة ${currentPage + 1} من $totalPages",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.testTag("pdf_page_counter")
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose, modifier = Modifier.testTag("close_pdf_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "إغلاق")
                    }
                }
            )
        },
        bottomBar = {
            if (state.pdfFile != null && totalPages > 1) {
                Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        LinearProgressIndicator(
                            progress = { ((currentPage + 1).toFloat() / totalPages.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "اسحب للتقليب",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("pdf_swipe_hint")
                            )
                            Text(
                                text = "${currentPage + 1} / $totalPages",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .clipToBounds(),
            contentAlignment = Alignment.Center
        ) {
            val maxW = constraints.maxWidth.toFloat()
            val maxH = constraints.maxHeight.toFloat()

            when {
                state.isLoading -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .padding(24.dp)
                            .testTag("pdf_loading_progress")
                    ) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(14.dp))
                        val pct = state.progress
                        if (pct != null) {
                            LinearProgressIndicator(
                                progress = { pct.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(0.7f)
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "جاري تجهيز الكتاب وتشفيره... ${(pct * 100).toInt()}%",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Text(
                                text = "جاري تنزيل وتشفير الكتاب...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                state.error != null -> Text(
                    text = state.error,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(24.dp)
                )
                state.pdfFile != null && pageSession == null -> Text(
                    text = "تعذر عرض هذه الصفحة أو تنسيق الملف غير صالح",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .padding(24.dp)
                        .testTag("pdf_render_error")
                )
                state.pdfFile != null -> {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        userScrollEnabled = zoomScale <= 1.05f,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("pdf_pager")
                    ) { pageIndex ->
                        val cachedEntry = pageCache[pageIndex]
                        val isActive = pageIndex == currentPage
                        val pageFailed = failedPages[pageIndex] == true

                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                cachedEntry != null -> {
                                    val activeScale = if (isActive) zoomScale else 1f
                                    val activePan = if (isActive) panOffset else Offset.Zero
                                    Image(
                                        bitmap = cachedEntry.bitmap.asImageBitmap(),
                                        contentDescription = "صفحة ${pageIndex + 1}",
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(10.dp)
                                            .pointerInput(pageIndex, isActive) {
                                                detectTapGestures(
                                                    onDoubleTap = {
                                                        if (!isActive) return@detectTapGestures
                                                        if (zoomScale > 1.05f) {
                                                            zoomScale = 1f
                                                            panOffset = Offset.Zero
                                                        } else {
                                                            zoomScale = 2.2f
                                                        }
                                                    }
                                                )
                                            }
                                            .pointerInput(pageIndex, isActive) {
                                                awaitEachGesture {
                                                    awaitFirstDown(requireUnconsumed = false)
                                                    var pastTouchSlop = false
                                                    var gestureZoom = 1f
                                                    var gesturePan = Offset.Zero
                                                    val touchSlop = viewConfiguration.touchSlop
                                                    do {
                                                        val event = awaitPointerEvent()
                                                        val canceled = event.changes.any { it.isConsumed }
                                                        if (!canceled && isActive) {
                                                            val zoomChange = event.calculateZoom()
                                                            val panChange = event.calculatePan()
                                                            val pointerCount = event.changes.count { it.pressed }
                                                            val shouldTransform = pointerCount >= 2 || zoomScale > 1.05f

                                                            if (shouldTransform) {
                                                                if (!pastTouchSlop) {
                                                                    gestureZoom *= zoomChange
                                                                    gesturePan += panChange
                                                                    val centroidSize = event.calculateCentroidSize(useCurrent = false)
                                                                    val zoomMotion = abs(1 - gestureZoom) * centroidSize
                                                                    val panMotion = gesturePan.getDistance()
                                                                    if (zoomMotion > touchSlop || (zoomScale > 1.05f && panMotion > touchSlop)) {
                                                                        pastTouchSlop = true
                                                                    }
                                                                }
                                                                if (pastTouchSlop) {
                                                                    val newScale = (zoomScale * zoomChange).coerceIn(1f, 4f)
                                                                    zoomScale = newScale
                                                                    if (newScale <= 1.02f) {
                                                                        zoomScale = 1f
                                                                        panOffset = Offset.Zero
                                                                    } else {
                                                                        val maxPanX = (maxW * (newScale - 1f)) / 2f
                                                                        val maxPanY = (maxH * (newScale - 1f)) / 2f
                                                                        panOffset = Offset(
                                                                            x = (panOffset.x + panChange.x).coerceIn(-maxPanX, maxPanX),
                                                                            y = (panOffset.y + panChange.y).coerceIn(-maxPanY, maxPanY)
                                                                        )
                                                                    }
                                                                    event.changes.forEach {
                                                                        if (it.positionChanged()) it.consume()
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    } while (event.changes.any { it.pressed })
                                                }
                                            }
                                            .graphicsLayer(
                                                scaleX = activeScale,
                                                scaleY = activeScale,
                                                translationX = activePan.x,
                                                translationY = activePan.y
                                            )
                                            .testTag(if (isActive) "pdf_page_image" else "pdf_page_image_$pageIndex"),
                                        contentScale = ContentScale.Fit,
                                        filterQuality = FilterQuality.High
                                    )
                                }
                                pageFailed -> Text(
                                    text = "تعذر عرض هذه الصفحة أو تنسيق الملف غير صالح",
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .padding(24.dp)
                                        .testTag(if (isActive) "pdf_render_error" else "pdf_render_error_$pageIndex")
                                )
                                else -> CircularProgressIndicator()
                            }
                        }
                    }
                }
            }
        }
    }
}

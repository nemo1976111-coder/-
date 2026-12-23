package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.MediaUtils
import com.example.model.AttachmentType
import com.example.model.BadgeConstants
import com.example.model.BookPost
import com.example.model.UserBadge
import com.example.model.UserProfile
import com.example.model.resolveUserBadges
import com.example.ui.theme.LikeCrimson
import com.google.firebase.Timestamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.abs

private object Base64ImageMemoryCache {
    private val maxKb: Int = ((Runtime.getRuntime().maxMemory() / 1024L) / 10L)
        .toInt()
        .coerceIn(4_096, 24_576)

    private val cache = object : LruCache<String, ImageBitmap>(maxKb) {
        override fun sizeOf(key: String, value: ImageBitmap): Int {
            // 4 bytes per pixel conservative estimate in KB
            return ((value.width.toLong() * value.height.toLong() * 4L) / 1024L)
                .toInt()
                .coerceAtLeast(1)
        }
    }

    fun fingerprint(base64: String): String {
        val len = base64.length
        if (len <= 96) return "$len:$base64"
        val head = base64.substring(0, 32)
        val midStart = len / 2 - 16
        val mid = base64.substring(midStart, midStart + 32)
        val tail = base64.substring(len - 32)
        return "$len:${base64.hashCode()}:$head:$mid:$tail"
    }

    fun get(key: String): ImageBitmap? = synchronized(cache) { cache.get(key) }

    fun put(key: String, image: ImageBitmap) {
        synchronized(cache) { cache.put(key, image) }
    }
}

private val AvatarPalette = listOf(
    Color(0xFF0D5C4B),
    Color(0xFFB37416),
    Color(0xFF325B73),
    Color(0xFF7B3E52),
    Color(0xFF475B3A)
)

private val ArabicDateFormatter = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat =
        SimpleDateFormat("yyyy/MM/dd", Locale.forLanguageTag("ar"))
}

@Composable
fun Base64Image(
    base64: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val cacheKey = remember(base64) {
        if (base64.isBlank()) "" else Base64ImageMemoryCache.fingerprint(base64)
    }
    val cachedNow = remember(cacheKey) {
        if (cacheKey.isEmpty()) null else Base64ImageMemoryCache.get(cacheKey)
    }
    val imageBitmap by produceState(initialValue = cachedNow, key1 = cacheKey) {
        if (cacheKey.isEmpty()) {
            value = null
            return@produceState
        }
        val hit = Base64ImageMemoryCache.get(cacheKey)
        if (hit != null) {
            value = hit
            return@produceState
        }
        val decoded = withContext(Dispatchers.Default) {
            MediaUtils.decodeBase64ToBitmap(base64)?.asImageBitmap()
        }
        if (decoded != null) {
            Base64ImageMemoryCache.put(cacheKey, decoded)
        }
        value = decoded
    }

    val fadeAlpha by animateFloatAsState(
        targetValue = if (imageBitmap != null) 1f else 0f,
        animationSpec = tween(durationMillis = if (cachedNow != null) 0 else 160),
        label = "base64_img_fade"
    )

    val ready = imageBitmap
    if (ready != null) {
        Image(
            bitmap = ready,
            contentDescription = contentDescription,
            modifier = modifier.alpha(fadeAlpha),
            contentScale = contentScale
        )
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(40.dp)
            )
        }
    }
}

@Composable
fun UserAvatarBadge(
    displayName: String,
    userId: String,
    sizeDp: Int = 44,
    modifier: Modifier = Modifier
) {
    val bgColor = remember(userId) { AvatarPalette[abs(userId.hashCode()) % AvatarPalette.size] }
    val initial = remember(displayName) {
        displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "م"
    }
    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

fun parseBadgeColor(hex: String?, fallback: Color = Color(0xFF39FF14)): Color {
    return try {
        if (hex.isNullOrBlank()) fallback
        else Color(android.graphics.Color.parseColor(hex.trim()))
    } catch (_: Exception) {
        fallback
    }
}

@Composable
fun StyledUserBadge(
    badge: UserBadge,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isDev = badge.id == BadgeConstants.DEV_BADGE_ID || badge.label == BadgeConstants.DEV_BADGE_LABEL
    val isWhiteHat = badge.id == BadgeConstants.WHITE_HAT_BADGE_ID || badge.label.contains("WHITE HAT")
    val parsedColor = remember(badge.colorHex) { parseBadgeColor(badge.colorHex) }

    val bgColor = when {
        isDev -> Color(0xFF0A1410)
        isWhiteHat -> Color(0xFFF8FAFC)
        else -> parsedColor.copy(alpha = 0.16f)
    }
    val textColor = when {
        isDev -> Color(0xFF39FF14) // Neon green font as requested
        isWhiteHat -> Color(0xFF0F172A)
        badge.colorHex.equals("#F8FAFC", ignoreCase = true) -> MaterialTheme.colorScheme.onSurface
        else -> parsedColor
    }
    val borderColor = when {
        isDev -> Color(0xFF39FF14).copy(alpha = 0.7f)
        isWhiteHat -> Color(0xFFCBD5E1)
        else -> parsedColor.copy(alpha = 0.55f)
    }

    val tagName = when {
        isDev -> "developer_badge"
        isWhiteHat -> "white_hat_badge"
        else -> "user_badge_${badge.id}"
    }

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(50),
        modifier = modifier
            .border(width = 1.dp, color = borderColor, shape = RoundedCornerShape(50))
            .testTag(tagName)
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 6.dp else 9.dp,
                vertical = if (compact) 2.dp else 3.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when {
                isDev -> {
                    Icon(
                        imageVector = Icons.Default.Code,
                        contentDescription = badge.label,
                        tint = textColor,
                        modifier = Modifier.size(if (compact) 11.dp else 13.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                }
                isWhiteHat -> {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = badge.label,
                        tint = textColor,
                        modifier = Modifier.size(if (compact) 11.dp else 13.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                }
                badge.id == BadgeConstants.PUBLISHER_BADGE_ID -> {
                    Icon(
                        imageVector = Icons.Default.Verified,
                        contentDescription = badge.label,
                        tint = textColor,
                        modifier = Modifier.size(if (compact) 11.dp else 13.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                }
            }
            Text(
                text = badge.label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = if (compact) 9.5.sp else 11.sp,
                    letterSpacing = if (isDev || isWhiteHat) 0.5.sp else 0.sp
                ),
                color = textColor,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UserBadgesRow(
    badges: List<UserBadge>,
    compact: Boolean = false,
    centered: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (badges.isEmpty()) return
    FlowRow(
        modifier = modifier.testTag("user_badges_row"),
        horizontalArrangement = Arrangement.spacedBy(5.dp, if (centered) Alignment.CenterHorizontally else Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        badges.forEach { badge ->
            StyledUserBadge(badge = badge, compact = compact)
        }
    }
}

@Composable
fun DeveloperBadge(
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    StyledUserBadge(
        badge = UserBadge.developerBadge(),
        compact = compact,
        modifier = modifier
    )
}

@Composable
fun BookPostCard(
    post: BookPost,
    currentUserId: String,
    isLiked: Boolean,
    isSavedInAnyList: Boolean,
    isFollowingAuthor: Boolean,
    onLikeClick: () -> Unit,
    onCommentClick: () -> Unit,
    onSaveClick: () -> Unit,
    onFollowClick: () -> Unit,
    onPublisherClick: () -> Unit,
    onImageClick: () -> Unit,
    onOpenPdfClick: () -> Unit,
    onDeleteClick: (() -> Unit)? = null,
    isSavedEncrypted: Boolean = false,
    isDownloadingEncrypted: Boolean = false,
    onDownloadEncryptedClick: (() -> Unit)? = null,
    publisherProfile: UserProfile? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isOwner = post.authorId == currentUserId
    val isPdf = post.attachmentType == AttachmentType.PDF.name
    val hasDriveFile = !post.driveFileId.isNullOrBlank()
    val hasExternalUrl = !post.externalPdfUrl.isNullOrBlank()
    val isExternalOnlyUrl = hasExternalUrl && !hasDriveFile && (post.pdfChunkCount ?: 0L) == 0L
    val lowerDocName = post.pdfFileName.orEmpty().lowercase()
    val isDjvuDoc = lowerDocName.endsWith(".djvu") || lowerDocName.endsWith(".djv")
    val formatLabel = if (isDjvuDoc) "DjVu" else "PDF"

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("post_card_${post.id}"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Publisher Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onPublisherClick() }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UserAvatarBadge(displayName = post.publisherName, userId = post.authorId)
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = post.publisherName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val publisherBadges = remember(publisherProfile) {
                            resolveUserBadges(publisherProfile)
                        }
                        if (publisherBadges.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(3.dp))
                            UserBadgesRow(badges = publisherBadges, compact = true)
                            Spacer(modifier = Modifier.height(2.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = post.publisherHandle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                            Text(
                                text = " • ${formatRelativeTime(post.createdAt)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }

                if (!isOwner) {
                    FilledTonalButton(
                        onClick = onFollowClick,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("follow_button_${post.authorId}"),
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (isFollowingAuthor)
                                MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = if (isFollowingAuthor)
                                MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    ) {
                        Icon(
                            imageVector = if (isFollowingAuthor) Icons.Default.Check else Icons.Outlined.PersonAdd,
                            contentDescription = if (isFollowingAuthor) "متابَع" else "متابعة",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isFollowingAuthor) "متابَع" else "متابعة",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                } else if (onDeleteClick != null) {
                    IconButton(
                        onClick = onDeleteClick,
                        modifier = Modifier.testTag("delete_post_${post.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "حذف المنشور",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Book Title, Author & Category Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = post.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "المؤلف: ${post.bookAuthor}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                AssistChip(
                    onClick = {},
                    label = {
                        Text(
                            text = post.category,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        labelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    border = null
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Attachment Media (Image OR PDF Cover + Open PDF CTA)
            if (!isPdf) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f)
                        .clip(RoundedCornerShape(16.dp))
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(16.dp)
                        )
                        .clickable { onImageClick() }
                ) {
                    Base64Image(
                        base64 = post.previewBase64,
                        contentDescription = "صورة كتاب ${post.title}",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                            RoundedCornerShape(16.dp)
                        )
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clickable { onOpenPdfClick() }
                        ) {
                            Base64Image(
                                base64 = post.previewBase64,
                                contentDescription = "معاينة الصفحة الأولى من ${post.title}",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.68f))
                                        )
                                    )
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.PictureAsPdf,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = when {
                                            hasDriveFile -> {
                                                val mb = (post.fileSizeBytes ?: 0L) / (1024.0 * 1024.0)
                                                val sizeTxt = if (mb >= 1024.0) String.format(Locale.US, "%.1f GB", mb / 1024.0)
                                                else if (mb > 0.0) String.format(Locale.US, "%.1f MB", mb) else ""
                                                val pages = (post.pdfPageCount ?: 0L).toInt()
                                                buildString {
                                                    append("Drive • $formatLabel")
                                                    if (pages > 0) append(" • $pages ص")
                                                    if (sizeTxt.isNotEmpty()) append(" • $sizeTxt")
                                                }
                                            }
                                            isExternalOnlyUrl -> "$formatLabel خارجي (كتاب كبير)"
                                            else -> "$formatLabel • ${post.pdfPageCount ?: 1} صفحة"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            if (isSavedEncrypted && !isExternalOnlyUrl) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = "محفوظ مشفر",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "محفوظ مشفّر",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                            Button(
                                onClick = {
                                    if (isExternalOnlyUrl) {
                                        try {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(post.externalPdfUrl))
                                            )
                                        } catch (_: Exception) {
                                            onOpenPdfClick()
                                        }
                                    } else {
                                        onOpenPdfClick()
                                    }
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(12.dp)
                                    .testTag("open_pdf_btn_${post.id}"),
                                shape = RoundedCornerShape(50)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    when {
                                        isExternalOnlyUrl -> "فتح / تحميل الكتاب"
                                        isSavedEncrypted -> "فك التشفير وقراءة الكتاب"
                                        else -> "فتح وقراءة الكتاب $formatLabel"
                                    }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = post.pdfFileName ?: if (hasDriveFile) "كتاب PDF / DjVu عبر Google Drive" else "كتاب $formatLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (!isExternalOnlyUrl) {
                                Spacer(modifier = Modifier.width(8.dp))
                                when {
                                    isDownloadingEncrypted -> {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(14.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "جاري التشفير...",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    isSavedEncrypted -> {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Default.Lock,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "في الخزنة المشفرة",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    onDownloadEncryptedClick != null -> {
                                        TextButton(
                                            onClick = onDownloadEncryptedClick,
                                            modifier = Modifier.testTag("download_vault_btn_${post.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.DownloadForOffline,
                                                contentDescription = "حفظ مشفر على الجهاز",
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "حفظ مشفّر",
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Synopsis underneath the book media
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "نبذة عن الكتاب",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = post.synopsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Spacer(modifier = Modifier.height(4.dp))

            // Engagement Bar: Likes, Comments, Save to List
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onLikeClick() }
                        .minimumInteractiveComponentSize()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("like_button_${post.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = "إعجاب",
                        tint = if (isLiked) LikeCrimson else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${post.likesCount} إعجاب",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isLiked) LikeCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onCommentClick() }
                        .minimumInteractiveComponentSize()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("comment_button_${post.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Comment,
                        contentDescription = "التعليقات",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${post.commentsCount} تعليق",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSaveClick() }
                        .minimumInteractiveComponentSize()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("save_list_button_${post.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isSavedInAnyList) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                        contentDescription = "حفظ في قائمة",
                        tint = if (isSavedInAnyList) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (isSavedInAnyList) "محفوظ" else "حفظ",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSavedInAnyList) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun EmptyStateView(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_empty_bookshelf),
            contentDescription = title,
            modifier = Modifier
                .fillMaxWidth(0.75f)
                .aspectRatio(4f / 3f)
                .clip(RoundedCornerShape(20.dp)),
            contentScale = ContentScale.Crop
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

fun formatRelativeTime(timestamp: Timestamp?): String {
    if (timestamp == null) return "الآن"
    val diffMs = System.currentTimeMillis() - timestamp.toDate().time
    val minutes = diffMs / 60_000
    return when {
        minutes < 1 -> "الآن"
        minutes < 60 -> "منذ $minutes د"
        minutes < 1440 -> "منذ ${minutes / 60} س"
        minutes < 10080 -> "منذ ${minutes / 1440} ي"
        else -> ArabicDateFormatter.get()?.format(timestamp.toDate()).orEmpty()
    }
}

package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.VaultStats
import com.example.model.BadgeConstants
import com.example.model.BookPost
import com.example.model.DeveloperEasterEgg
import com.example.model.LibraryThemePreset
import com.example.model.ReadingFormatHelper
import com.example.model.UserCollection
import com.example.model.UserProfile
import com.example.model.resolveUserBadges
import com.example.ui.components.BookPostCard
import com.example.ui.components.EmptyStateView
import com.example.ui.components.UserAvatarBadge
import com.example.ui.components.UserBadgesRow
import java.util.Locale

@Composable
fun ProfileScreen(
    profile: UserProfile,
    allPosts: List<BookPost>,
    publicUsers: List<UserProfile> = emptyList(),
    likedPostIds: Set<String>,
    collections: List<UserCollection>,
    vaultBookIds: Set<String>,
    vaultStats: VaultStats,
    downloadingVaultIds: Set<String>,
    onEditProfile: () -> Unit,
    onSignOut: () -> Unit,
    onLikeClick: (BookPost) -> Unit,
    onCommentClick: (BookPost) -> Unit,
    onSaveClick: (BookPost) -> Unit,
    onImageClick: (BookPost) -> Unit,
    onOpenPdfClick: (BookPost) -> Unit,
    onDownloadEncryptedClick: (BookPost) -> Unit,
    onDeleteClick: (BookPost) -> Unit,
    isLibraryAdmin: Boolean = false,
    isDeveloper: Boolean = false,
    usersById: Map<String, UserProfile> = emptyMap(),
    onClaimAdmin: (code: String, onResult: (Boolean) -> Unit) -> Unit = { _, _ -> },
    onResignAdmin: (onResult: (Boolean) -> Unit) -> Unit = {},
    onClaimDeveloper: (code: String, onResult: (Boolean) -> Unit) -> Unit = { _, _ -> },
    onApplyThemePreset: (LibraryThemePreset) -> Unit = {},
    onUnlockDinoTab: () -> Unit = {},
    onUnlockNesEmulator: () -> Unit = {},
    onContactDeveloper: () -> Unit = {},
    onOpenDeveloperBadges: () -> Unit = {},
    onNotifyCopied: (String) -> Unit = {}
) {
    val clipboard = LocalClipboardManager.current
    val myPosts = remember(allPosts, profile.userId) { allPosts.filter { it.authorId == profile.userId } }
    val savedPostIds = remember(collections) { collections.flatMap { it.postIds }.toSet() }
    val encryptedBooks = remember(allPosts, vaultBookIds) { allPosts.filter { vaultBookIds.contains(it.id) } }
    val effectiveIsDeveloper = isDeveloper || profile.developerAccount
    val recognizedDevelopers = remember(publicUsers) {
        publicUsers.filter { it.developerAccount }
    }
    val myBadges = remember(profile, effectiveIsDeveloper, isLibraryAdmin) {
        resolveUserBadges(
            profile = profile,
            fallbackIsDeveloper = effectiveIsDeveloper,
            fallbackIsPublisher = isLibraryAdmin
        )
    }

    var versionTapCount by remember { mutableIntStateOf(0) }
    var lastVersionTapMs by remember { mutableLongStateOf(0L) }
    var showGlitchAdminDialog by remember { mutableStateOf(false) }
    var adminCodeInput by remember { mutableStateOf("") }
    var adminCodeError by remember { mutableStateOf(false) }
    var isClaimingAdmin by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    UserAvatarBadge(
                        displayName = profile.displayName,
                        userId = profile.userId,
                        sizeDp = 72
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = profile.displayName,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (myBadges.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        UserBadgesRow(badges = myBadges, compact = false, centered = true)
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = profile.handle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val displayCode = profile.chatCode
                    if (!displayCode.isNullOrBlank()) {
                        val isDevCode = displayCode == BadgeConstants.DEV_CHAT_CODE
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (isDevCode) Color(0xFF0A1410) else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .clickable {
                                    clipboard.setText(AnnotatedString(displayCode))
                                    onNotifyCopied("تم نسخ رقم الدردشة: $displayCode")
                                }
                                .testTag("profile_chat_code_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "رقم الدردشة",
                                    tint = if (isDevCode) Color(0xFF39FF14) else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "رقم الدردشة: $displayCode",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = if (isDevCode) Color(0xFF39FF14) else MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "نسخ",
                                    tint = if (isDevCode) Color(0xFF39FF14) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                    if (profile.bio.isNotBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = profile.bio,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        StatCounter(label = "منشوراتي", value = myPosts.size.toLong())
                        StatCounter(label = "المتابِعون", value = profile.followersCount)
                        StatCounter(label = "أتابع", value = profile.followingCount)
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onEditProfile,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("edit_profile_button")
                        ) {
                            Icon(Icons.Default.Edit, null, Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("تعديل الحساب")
                        }
                        OutlinedButton(
                            onClick = onSignOut,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sign_out_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, null, Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(id = R.string.sign_out))
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = onContactDeveloper,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("contact_developer_button")
                    ) {
                        Icon(Icons.Default.SupportAgent, null, Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("التواصل مع المطور", fontWeight = FontWeight.Bold)
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                val now = System.currentTimeMillis()
                                val nextCount = if (now - lastVersionTapMs <= 8_000L) {
                                    versionTapCount + 1
                                } else {
                                    1
                                }
                                lastVersionTapMs = now
                                if (nextCount >= 5) {
                                    versionTapCount = 0
                                    adminCodeInput = ""
                                    adminCodeError = false
                                    isClaimingAdmin = false
                                    showGlitchAdminDialog = true
                                } else {
                                    versionTapCount = nextCount
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                            .testTag("app_version_tap_target")
                    ) {
                        Text(
                            text = "الإصدار ____.__",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                letterSpacing = 1.4.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.28f)
                        )
                    }
                }
            }
        }

        // Reading Progress Card (50 books -> متفاعل, 24h cumulative -> قارئ)
        item {
            val booksProgress = (profile.booksReadCount.toFloat() / BadgeConstants.ACTIVE_BOOKS_THRESHOLD.toFloat()).coerceIn(0f, 1f)
            val timeProgress = (profile.totalReadingSeconds.toFloat() / BadgeConstants.READER_SECONDS_THRESHOLD.toFloat()).coerceIn(0f, 1f)
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("reading_progress_card")
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Timer,
                            contentDescription = "تقدم القراءة",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "تقدمك نحو الشارات التلقائية",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("شارة «متفاعل» (قراءة 50 كتاب)", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "${profile.booksReadCount} / ${BadgeConstants.ACTIVE_BOOKS_THRESHOLD}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        LinearProgressIndicator(
                            progress = { booksProgress },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("شارة «قارئ» (24 ساعة قراءة)", style = MaterialTheme.typography.labelLarge)
                            Text(
                                "${ReadingFormatHelper.formatDurationAr(profile.totalReadingSeconds)} / 24 ساعة",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color(0xFFF59E0B),
                                fontWeight = FontWeight.Bold
                            )
                        }
                        LinearProgressIndicator(
                            progress = { timeProgress },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                        )
                    }
                }
            }
        }

        if (effectiveIsDeveloper) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = Color(0xFF0A1410)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("developer_easter_egg_card")
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Code,
                                contentDescription = "IM A DEV",
                                tint = Color(0xFF39FF14)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "لوحة المطور (IM A DEV)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF39FF14)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "رقمك الثابت في الدردشة: 7780 — يمكنك منح شارة IM WHITE HAT ⬜⚪ أو أي شارة مخصصة بلون تختاره.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFCBD5E1)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            StatCounter(label = "كتب المكتبة", value = allPosts.size.toLong(), valueColor = Color(0xFF39FF14))
                            StatCounter(label = "الأعضاء", value = publicUsers.size.coerceAtLeast(1).toLong(), valueColor = Color(0xFF39FF14))
                            StatCounter(label = "المطورون", value = recognizedDevelopers.size.coerceAtLeast(1).toLong(), valueColor = Color(0xFF39FF14))
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = onOpenDeveloperBadges,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("open_dev_badges_btn")
                        ) {
                            Icon(Icons.Default.Security, null, Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("توزيع الشارات (IM WHITE HAT / Custom)", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        item {
            val vaultSizeMb = remember(vaultStats.totalBytes) {
                String.format(Locale.US, "%.2f", vaultStats.totalBytes / (1024.0 * 1024.0))
            }
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("encrypted_vault_card")
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "الخزنة المشفرة",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "الخزنة المشفرة على جهازك",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${vaultStats.bookCount} كتاب محفوظ ($vaultSizeMb MB)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "الكتب مخزنة ومشفرة (AES-256) داخل مجلد التطبيق المحمي ولا يمكن حذفها من خارج البرنامج، ويتم فك تشفيرها تلقائياً عند القراءة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (encryptedBooks.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            encryptedBooks.forEach { book ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = book.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = book.bookAuthor,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        FilledTonalButton(
                                            onClick = { onOpenPdfClick(book) },
                                            shape = RoundedCornerShape(50)
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("فتح", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "الكتب التي نشرتها (${myPosts.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (myPosts.isEmpty()) {
            item {
                EmptyStateView(
                    title = "لم تنشر أي كتاب بعد",
                    subtitle = "شارك أول كتاب PDF أو DjVu في مكتبتي"
                )
            }
        } else {
            items(myPosts, key = { it.id }) { post ->
                BookPostCard(
                    post = post,
                    currentUserId = profile.userId,
                    isLiked = likedPostIds.contains(post.id),
                    isSavedInAnyList = savedPostIds.contains(post.id),
                    isFollowingAuthor = false,
                    onLikeClick = { onLikeClick(post) },
                    onCommentClick = { onCommentClick(post) },
                    onSaveClick = { onSaveClick(post) },
                    onFollowClick = {},
                    onPublisherClick = {},
                    onImageClick = { onImageClick(post) },
                    onOpenPdfClick = { onOpenPdfClick(post) },
                    isSavedEncrypted = vaultBookIds.contains(post.id),
                    isDownloadingEncrypted = downloadingVaultIds.contains(post.id),
                    onDownloadEncryptedClick = { onDownloadEncryptedClick(post) },
                    onDeleteClick = { onDeleteClick(post) },
                    publisherProfile = usersById[post.authorId] ?: profile
                )
            }
        }
    }

    if (showGlitchAdminDialog) {
        AlertDialog(
            onDismissRequest = {
                if (!isClaimingAdmin) {
                    showGlitchAdminDialog = false
                    adminCodeInput = ""
                    adminCodeError = false
                }
            },
            title = {
                Text(
                    text = "____________________",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag("glitch_dialog_title")
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "________ ____ ______",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = adminCodeInput,
                        onValueChange = {
                            if (it.length <= 32) {
                                adminCodeInput = it
                                adminCodeError = false
                            }
                        },
                        label = { Text("____________") },
                        placeholder = { Text("________________") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                        isError = adminCodeError,
                        supportingText = if (adminCodeError) {
                            { Text("________") }
                        } else null,
                        singleLine = true,
                        enabled = !isClaimingAdmin,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("glitch_admin_code_input")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val themePreset = DeveloperEasterEgg.resolveThemePresetCode(adminCodeInput)
                        when {
                            DeveloperEasterEgg.isDeveloperActivationCode(adminCodeInput) -> {
                                isClaimingAdmin = true
                                onClaimDeveloper(adminCodeInput) { success ->
                                    isClaimingAdmin = false
                                    if (success) {
                                        showGlitchAdminDialog = false
                                        adminCodeInput = ""
                                        adminCodeError = false
                                    } else {
                                        adminCodeError = true
                                    }
                                }
                            }
                            DeveloperEasterEgg.isAdminActivationCode(adminCodeInput) -> {
                                isClaimingAdmin = true
                                onClaimAdmin(adminCodeInput) { success ->
                                    isClaimingAdmin = false
                                    if (success) {
                                        showGlitchAdminDialog = false
                                        adminCodeInput = ""
                                        adminCodeError = false
                                    } else {
                                        adminCodeError = true
                                    }
                                }
                            }
                            DeveloperEasterEgg.isAdminResignCode(adminCodeInput) -> {
                                isClaimingAdmin = true
                                onResignAdmin { success ->
                                    isClaimingAdmin = false
                                    if (success) {
                                        showGlitchAdminDialog = false
                                        adminCodeInput = ""
                                        adminCodeError = false
                                    } else {
                                        adminCodeError = true
                                    }
                                }
                            }
                            themePreset != null -> {
                                onApplyThemePreset(themePreset)
                                showGlitchAdminDialog = false
                                adminCodeInput = ""
                                adminCodeError = false
                            }
                            DeveloperEasterEgg.isDinoUnlockCode(adminCodeInput) -> {
                                onUnlockDinoTab()
                                showGlitchAdminDialog = false
                                adminCodeInput = ""
                                adminCodeError = false
                            }
                            DeveloperEasterEgg.isNesUnlockCode(adminCodeInput) -> {
                                onUnlockNesEmulator()
                                showGlitchAdminDialog = false
                                adminCodeInput = ""
                                adminCodeError = false
                            }
                            else -> {
                                adminCodeError = true
                            }
                        }
                    },
                    enabled = !isClaimingAdmin,
                    modifier = Modifier.testTag("glitch_admin_confirm_btn")
                ) {
                    if (isClaimingAdmin) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("______")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showGlitchAdminDialog = false
                        adminCodeInput = ""
                        adminCodeError = false
                    },
                    enabled = !isClaimingAdmin,
                    modifier = Modifier.testTag("glitch_admin_cancel_btn")
                ) {
                    Text("___")
                }
            }
        )
    }
}

@Composable
private fun StatCounter(
    label: String,
    value: Long,
    valueColor: Color = MaterialTheme.colorScheme.primary
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (valueColor == Color(0xFF39FF14)) Color(0xFFCBD5E1) else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties

enum class BookCategory(val labelAr: String) {
    SCIENCE_PHYSICS("العلوم والفيزياء"),
    MATHEMATICS("الرياضيات"),
    LITERATURE_NOVELS("الأدب والروايات"),
    HISTORY_GEOGRAPHY("التاريخ والجغرافيا"),
    PROGRAMMING_TECH("البرمجة والتقنية"),
    LANGUAGES("اللغات"),
    SELF_DEVELOPMENT("تطوير الذات"),
    GIFTED_CURRICULUM("مناهج المتفوقين"),
    OTHER("أخرى");

    companion object {
        fun fromValue(raw: String?): BookCategory =
            entries.firstOrNull { it.labelAr == raw || it.name == raw } ?: OTHER
    }
}

enum class AttachmentType {
    IMAGE,
    PDF;

    companion object {
        fun fromValue(raw: String?): AttachmentType =
            entries.firstOrNull { it.name == raw } ?: IMAGE
    }
}

enum class NotificationType {
    LIKE,
    COMMENT,
    NEW_POST;

    companion object {
        fun fromValue(raw: String?): NotificationType =
            entries.firstOrNull { it.name == raw } ?: COMMENT
    }
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

object HandleValidator {
    fun validateDisplayName(name: String): String? {
        val trimmed = name.trim()
        return when {
            trimmed.length < 2 -> "يجب أن يتكون اسم الحساب من حرفين على الأقل"
            trimmed.length > 50 -> "اسم الحساب طويل جداً (الحد الأقصى 50 حرفاً)"
            else -> null
        }
    }

    fun validateHandle(handle: String): String? {
        val trimmed = handle.trim()
        return when {
            trimmed.isEmpty() -> "يرجى إدخال المعرف"
            !trimmed.startsWith("@") -> "المعرف يجب أن يبدأ بـ @"
            trimmed.any { it.isWhitespace() } -> "المعرف يجب أن يكون بدون مسافات"
            trimmed.length < 2 -> "أدخل معرفاً صالحاً بعد @"
            trimmed.length > 35 -> "المعرف طويل جداً (الحد الأقصى 35 حرفاً)"
            else -> null
        }
    }
}

enum class LibraryThemePreset(val code: String, val displayTitle: String) {
    DEFAULT("", "الزمردي الكلاسيكي"),
    ORCHID_SILK("FF70FF", "أوركيد لؤلؤي"),
    VELVET_IRIS("CC67CC", "سوسن مخملي");

    companion object {
        fun fromCode(raw: String?): LibraryThemePreset? {
            return when (DeveloperEasterEgg.normalizeSecretCode(raw)) {
                "FF70FF" -> ORCHID_SILK
                "CC67CC" -> VELVET_IRIS
                else -> null
            }
        }
    }
}

object BadgeConstants {
    const val DEV_SECRET_CODE = "IMADEV"
    const val DEV_CHAT_CODE = "7780"
    const val ACTIVE_BOOKS_THRESHOLD = 50L
    const val READER_SECONDS_THRESHOLD = 24L * 60L * 60L // 86,400 seconds = 24 cumulative hours

    const val DEV_BADGE_ID = "sys_dev"
    const val DEV_BADGE_LABEL = "IM A DEV"
    const val DEV_BADGE_COLOR_HEX = "#39FF14" // Neon green

    const val WHITE_HAT_BADGE_ID = "rare_white_hat"
    const val WHITE_HAT_LABEL = "IM WHITE HAT ⬜⚪"
    const val WHITE_HAT_COLOR_HEX = "#F8FAFC"

    const val PUBLISHER_BADGE_ID = "sys_publisher"
    const val PUBLISHER_LABEL = "ناشر"
    const val PUBLISHER_COLOR_HEX = "#38BDF8"

    const val READER_BADGE_ID = "sys_reader"
    const val READER_LABEL = "قارئ"
    const val READER_COLOR_HEX = "#F59E0B"

    const val ACTIVE_BADGE_ID = "sys_active"
    const val ACTIVE_LABEL = "متفاعل"
    const val ACTIVE_COLOR_HEX = "#A78BFA"

    val CUSTOM_BADGE_COLORS = listOf(
        "#39FF14", // Neon Green
        "#00E5FF", // Cyber Cyan
        "#FF4081", // Hot Pink
        "#FFD700", // Royal Gold
        "#C084FC", // Soft Violet
        "#FF6D00", // Vibrant Amber
        "#F8FAFC", // Pure White
        "#2DD4BF"  // Teal Mint
    )

    fun isValidHexColor(hex: String?): Boolean {
        if (hex.isNullOrBlank()) return false
        return Regex("^#[0-9A-Fa-f]{6}$").matches(hex.trim())
    }
}

object ChatCodeHelper {
    private val FIVE_DIGIT_REGEX = Regex("^[1-9][0-9]{4}$")
    private val LOOKUP_CODE_REGEX = Regex("^([1-9][0-9]{4}|7780)$")

    fun generateRandomFiveDigitCode(random: java.util.Random = java.security.SecureRandom()): String {
        val number = 10_000 + random.nextInt(90_000)
        return number.toString()
    }

    fun isValidFiveDigitCode(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return FIVE_DIGIT_REGEX.matches(raw.trim())
    }

    fun isValidLookupCode(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return LOOKUP_CODE_REGEX.matches(raw.trim())
    }

    fun buildChatId(uid1: String, uid2: String): String {
        return if (uid1 <= uid2) "${uid1}_${uid2}" else "${uid2}_${uid1}"
    }

    fun orderedPair(uid1: String, uid2: String): Pair<String, String> {
        return if (uid1 <= uid2) uid1 to uid2 else uid2 to uid1
    }
}

object MentionHelper {
    private val MENTION_REGEX = Regex("@[\\p{L}\\p{N}_.-]{1,34}")

    fun extractMentions(text: String): List<String> {
        return MENTION_REGEX.findAll(text)
            .map { it.value.lowercase() }
            .distinct()
            .take(10)
            .toList()
    }

    /**
     * If the user is currently typing a mention at the end of [text] (e.g. "رائع @ah"),
     * returns the query without '@'; otherwise null.
     */
    fun activeMentionQuery(text: String): String? {
        val lastAt = text.lastIndexOf('@')
        if (lastAt < 0) return null
        if (lastAt > 0 && !text[lastAt - 1].isWhitespace()) return null
        val tail = text.substring(lastAt + 1)
        if (tail.any { it.isWhitespace() }) return null
        return tail
    }

    fun insertMention(currentText: String, handle: String): String {
        val cleanHandle = if (handle.startsWith("@")) handle else "@$handle"
        val lastAt = currentText.lastIndexOf('@')
        val prefix = if (lastAt >= 0 && (lastAt == 0 || currentText[lastAt - 1].isWhitespace())) {
            currentText.substring(0, lastAt)
        } else {
            if (currentText.isEmpty() || currentText.endsWith(" ")) currentText else "$currentText "
        }
        return "$prefix$cleanHandle "
    }
}

object ReadingFormatHelper {
    fun formatDurationAr(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val minutes = (safe % 3600L) / 60L
        return when {
            hours > 0L && minutes > 0L -> "$hours س $minutes د"
            hours > 0L -> "$hours ساعة"
            minutes > 0L -> "$minutes دقيقة"
            else -> "$safe ثانية"
        }
    }
}

object DeveloperEasterEgg {
    fun normalizeSecretCode(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.trim().replace(Regex("\\s+"), "").uppercase()
    }

    fun isDeveloperActivationCode(raw: String?): Boolean {
        return normalizeSecretCode(raw) == BadgeConstants.DEV_SECRET_CODE
    }

    fun isAdminActivationCode(raw: String?): Boolean {
        return normalizeSecretCode(raw) == "NEMO_7780"
    }

    fun isAdminResignCode(raw: String?): Boolean {
        return normalizeSecretCode(raw) == "NEEMO-"
    }

    fun resolveThemePresetCode(raw: String?): LibraryThemePreset? {
        return LibraryThemePreset.fromCode(raw)
    }

    fun isDinoUnlockCode(raw: String?): Boolean {
        return normalizeSecretCode(raw) == "DINO_66"
    }

    fun isNesUnlockCode(raw: String?): Boolean {
        return normalizeSecretCode(raw) == "NES_82"
    }
}

@Keep
@IgnoreExtraProperties
data class UserBadge(
    val id: String = "",
    val label: String = "",
    val colorHex: String = BadgeConstants.DEV_BADGE_COLOR_HEX,
    val rare: Boolean = false,
    val awardedBy: String = ""
) {
    companion object {
        fun developerBadge() = UserBadge(
            id = BadgeConstants.DEV_BADGE_ID,
            label = BadgeConstants.DEV_BADGE_LABEL,
            colorHex = BadgeConstants.DEV_BADGE_COLOR_HEX,
            rare = true,
            awardedBy = "system"
        )

        fun whiteHatBadge(awardedByUid: String) = UserBadge(
            id = BadgeConstants.WHITE_HAT_BADGE_ID,
            label = BadgeConstants.WHITE_HAT_LABEL,
            colorHex = BadgeConstants.WHITE_HAT_COLOR_HEX,
            rare = true,
            awardedBy = awardedByUid
        )

        fun publisherBadge() = UserBadge(
            id = BadgeConstants.PUBLISHER_BADGE_ID,
            label = BadgeConstants.PUBLISHER_LABEL,
            colorHex = BadgeConstants.PUBLISHER_COLOR_HEX,
            rare = false,
            awardedBy = "system"
        )

        fun readerBadge() = UserBadge(
            id = BadgeConstants.READER_BADGE_ID,
            label = BadgeConstants.READER_LABEL,
            colorHex = BadgeConstants.READER_COLOR_HEX,
            rare = false,
            awardedBy = "system"
        )

        fun activeBadge() = UserBadge(
            id = BadgeConstants.ACTIVE_BADGE_ID,
            label = BadgeConstants.ACTIVE_LABEL,
            colorHex = BadgeConstants.ACTIVE_COLOR_HEX,
            rare = false,
            awardedBy = "system"
        )
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val handle: String = "",
    val handleLower: String = "",
    val bio: String = "",
    val publicProfile: Boolean = true,
    val followersCount: Long = 0L,
    val followingCount: Long = 0L,
    val postsCount: Long = 0L,
    val chatCode: String? = null,
    val developerAccount: Boolean = false,
    val publisherAccount: Boolean = false,
    val booksReadCount: Long = 0L,
    val totalReadingSeconds: Long = 0L,
    val customBadges: List<UserBadge> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

/**
 * Returns all earned and awarded badges for [profile] in priority order,
 * to be rendered directly under the user's display name.
 */
fun resolveUserBadges(
    profile: UserProfile?,
    fallbackIsDeveloper: Boolean = false,
    fallbackIsPublisher: Boolean = false
): List<UserBadge> {
    val badges = mutableListOf<UserBadge>()
    if (profile?.developerAccount == true || fallbackIsDeveloper) {
        badges.add(UserBadge.developerBadge())
    }
    val custom = profile?.customBadges.orEmpty()
    // Show rarest badges (e.g. IM WHITE HAT) right after IM A DEV
    badges.addAll(custom.filter { it.rare })
    badges.addAll(custom.filter { !it.rare })
    if (profile?.publisherAccount == true || fallbackIsPublisher) {
        badges.add(UserBadge.publisherBadge())
    }
    if ((profile?.totalReadingSeconds ?: 0L) >= BadgeConstants.READER_SECONDS_THRESHOLD) {
        badges.add(UserBadge.readerBadge())
    }
    if ((profile?.booksReadCount ?: 0L) >= BadgeConstants.ACTIVE_BOOKS_THRESHOLD) {
        badges.add(UserBadge.activeBadge())
    }
    return badges
}

@Keep
@IgnoreExtraProperties
data class ChatCodeEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val handle: String = "",
    val chatCode: String = "",
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ChatThread(
    @DocumentId val id: String = "",
    val participants: List<String> = emptyList(),
    val userAId: String = "",
    val userAName: String = "",
    val userAHandle: String = "",
    val userAChatCode: String = "",
    val userBId: String = "",
    val userBName: String = "",
    val userBHandle: String = "",
    val userBChatCode: String = "",
    val lastMessageText: String = "",
    val lastMessageSenderId: String = "",
    val lastMessageAt: Timestamp? = null,
    val unreadFor: List<String> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    fun otherUserId(myUid: String): String = if (userAId == myUid) userBId else userAId
    fun otherUserName(myUid: String): String = if (userAId == myUid) userBName else userAName
    fun otherUserHandle(myUid: String): String = if (userAId == myUid) userBHandle else userAHandle
    fun otherUserChatCode(myUid: String): String = if (userAId == myUid) userBChatCode else userAChatCode
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val chatId: String = "",
    val participants: List<String> = emptyList(),
    val senderId: String = "",
    val senderName: String = "",
    val senderHandle: String = "",
    val text: String = "",
    val sharedPostId: String? = null,
    val sharedPostTitle: String? = null,
    val sharedPostAuthor: String? = null,
    val sharedPostAttachmentType: String? = null,
    val createdAt: Timestamp? = null
)

object GroupTopics {
    val ALL = listOf(
        "عام",
        "مناقشة كتب",
        "العلوم والفيزياء",
        "الرياضيات",
        "الأدب والروايات",
        "التاريخ والجغرافيا",
        "البرمجة والتقنية",
        "مناهج المتفوقين"
    )
}

@Keep
@IgnoreExtraProperties
data class PublicGroup(
    @DocumentId val id: String = "",
    val name: String = "",
    val description: String = "",
    val topic: String = "عام",
    val creatorId: String = "",
    val creatorName: String = "",
    val creatorHandle: String = "",
    val visibility: String = "PUBLIC",
    val memberIds: List<String> = emptyList(),
    val memberCount: Long = 0L,
    val lastMessageText: String = "",
    val lastMessageSenderName: String = "",
    val lastMessageAt: Timestamp? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PublicGroupMessage(
    @DocumentId val id: String = "",
    val groupId: String = "",
    val senderId: String = "",
    val senderName: String = "",
    val senderHandle: String = "",
    val text: String = "",
    val sharedPostId: String? = null,
    val sharedPostTitle: String? = null,
    val sharedPostAuthor: String? = null,
    val sharedPostAttachmentType: String? = null,
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BookPost(
    @DocumentId val id: String = "",
    val authorId: String = "",
    val publisherName: String = "",
    val publisherHandle: String = "",
    val title: String = "",
    val bookAuthor: String = "",
    val category: String = BookCategory.OTHER.labelAr,
    val synopsis: String = "",
    val attachmentType: String = AttachmentType.IMAGE.name,
    val previewBase64: String = "",
    val pdfFileName: String? = null,
    val pdfPageCount: Long? = null,
    val pdfChunkCount: Long? = null,
    val driveFileId: String? = null,
    val fileSizeBytes: Long? = null,
    val externalPdfUrl: String? = null,
    val visibility: String = "PUBLIC",
    val likesCount: Long = 0L,
    val commentsCount: Long = 0L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BookComment(
    @DocumentId val id: String = "",
    val postId: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorHandle: String = "",
    val text: String = "",
    val parentCommentId: String? = null,
    val replyToAuthorId: String? = null,
    val replyToAuthorName: String? = null,
    val replyToAuthorHandle: String? = null,
    val mentions: List<String> = emptyList(),
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PostLike(
    @DocumentId val id: String = "",
    val postId: String = "",
    val userId: String = "",
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FollowRelation(
    @DocumentId val id: String = "",
    val followerId: String = "",
    val targetId: String = "",
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AppNotification(
    @DocumentId val id: String = "",
    val recipientId: String = "",
    val actorId: String = "",
    val actorName: String = "",
    val actorHandle: String = "",
    val type: String = NotificationType.COMMENT.name,
    val postId: String = "",
    val postTitle: String = "",
    val previewText: String? = null,
    val readStatus: Boolean = false,
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserCollection(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val interestCategory: String = BookCategory.GIFTED_CURRICULUM.labelAr,
    val description: String = "",
    val postIds: List<String> = emptyList(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PdfChunk(
    @DocumentId val id: String = "",
    val postId: String = "",
    val authorId: String = "",
    val chunkIndex: Long = 0L,
    val dataBase64: String = "",
    val createdAt: Timestamp? = null
)

enum class ActivityTag(val labelAr: String) {
    WORKSHOPS("ورش عمل"),
    SEMINARS("ندوات"),
    COMPETITIONS("مسابقات"),
    TRIPS("رحلات"),
    EXHIBITIONS("معارض"),
    GENERAL("عام");

    companion object {
        fun fromValue(raw: String?): ActivityTag =
            entries.firstOrNull { it.labelAr == raw || it.name == raw } ?: GENERAL
    }
}

@Keep
@IgnoreExtraProperties
data class ActivityVideo(
    @DocumentId val id: String = "",
    val authorId: String = "",
    val publisherName: String = "",
    val publisherHandle: String = "",
    val title: String = "",
    val description: String = "",
    val activityTag: String = ActivityTag.GENERAL.labelAr,
    val thumbnailBase64: String = "",
    val videoFileName: String? = null,
    val durationSeconds: Long? = null,
    val videoChunkCount: Long? = null,
    val driveFileId: String? = null,
    val fileSizeBytes: Long? = null,
    val externalVideoUrl: String? = null,
    val visibility: String = "PUBLIC",
    val likesCount: Long = 0L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ActivityVideoChunk(
    @DocumentId val id: String = "",
    val activityId: String = "",
    val authorId: String = "",
    val chunkIndex: Long = 0L,
    val dataBase64: String = "",
    val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ActivityLike(
    @DocumentId val id: String = "",
    val activityId: String = "",
    val userId: String = "",
    val createdAt: Timestamp? = null
)

package com.example.data

import android.content.Context
import android.util.Base64
import com.example.R
import com.example.model.ActivityVideo
import com.example.model.ActivityVideoChunk
import com.example.model.AppNotification
import com.example.model.AttachmentType
import com.example.model.BadgeConstants
import com.example.model.BookComment
import com.example.model.BookPost
import com.example.model.ChatCodeEntry
import com.example.model.ChatCodeHelper
import com.example.model.ChatMessage
import com.example.model.ChatThread
import com.example.model.DeveloperEasterEgg
import com.example.model.HandleValidator
import com.example.model.NotificationType
import com.example.model.PdfChunk
import com.example.model.PublicGroup
import com.example.model.PublicGroupMessage
import com.example.model.UserBadge
import com.example.model.UserCollection
import com.example.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicInteger

class LibraryRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("يجب تسجيل الدخول عبر Google أولاً.")
    }

    private fun <T> wrapFirestoreCatch(
        flow: Flow<T>,
        uid: String,
        op: OperationType,
        path: String
    ): Flow<T> = flow.catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
        throw error
    }

    fun observeCurrentUserProfile(uid: String): Flow<UserProfile?> = flow {
        val path = "users/$uid"
        emitAll(
            wrapFirestoreCatch(
                db.collection("users").document(uid)
                    .snapshots()
                    .map { snap ->
                        if (snap.exists()) {
                            snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        } else null
                    },
                uid,
                OperationType.GET,
                path
            )
        )
    }

    fun observeIsLibraryAdmin(uid: String): Flow<Boolean> = flow {
        val path = "library_admins/$uid"
        emitAll(
            wrapFirestoreCatch(
                db.collection("library_admins").document(uid)
                    .snapshots()
                    .map { snap -> snap.exists() },
                uid,
                OperationType.GET,
                path
            )
        )
    }

    suspend fun claimLibraryAdmin(code: String): Result<Unit> {
        return try {
            val uid = requireUserId()
            val path = "library_admins/$uid"
            if (!DeveloperEasterEgg.isAdminActivationCode(code)) {
                return Result.failure(IllegalArgumentException("________!"))
            }

            val adminRef = db.collection("library_admins").document(uid)
            val existingSnap = withTimeout(10_000L) { adminRef.get().await() }
            if (!existingSnap.exists()) {
                val secretRef = db.collection("library_admin_claims").document(uid)
                val batch = db.batch()
                batch.set(
                    secretRef,
                    mapOf(
                        "adminUid" to uid,
                        "secretCode" to "NEMO_7780",
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    adminRef,
                    mapOf(
                        "adminUid" to uid,
                        "activatedAt" to FieldValue.serverTimestamp()
                    )
                )
                withTimeout(15_000L) {
                    batch.commit().await()
                }
            }
            // Sync public publisher badge flag now that library_admins/{uid} exists
            try {
                db.collection("users").document(uid).update(
                    mapOf(
                        "publisherAccount" to true,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } catch (_: Exception) {
                // Non-fatal if profile doc isn't created yet
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val uid = auth.currentUser?.uid ?: "unknown"
            handleFirestoreError(e, OperationType.WRITE, "library_admins/$uid")
            Result.failure(IllegalStateException("________!"))
        }
    }

    suspend fun resignLibraryAdmin(): Result<Unit> {
        return try {
            val uid = requireUserId()
            val adminRef = db.collection("library_admins").document(uid)
            val secretRef = db.collection("library_admin_claims").document(uid)
            val userRef = db.collection("users").document(uid)
            val batch = db.batch()
            batch.delete(adminRef)
            batch.delete(secretRef)
            val userSnap = withTimeout(10_000L) { userRef.get().await() }
            if (userSnap.exists()) {
                batch.update(
                    userRef,
                    mapOf(
                        "publisherAccount" to false,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            withTimeout(15_000L) {
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val uid = auth.currentUser?.uid ?: "unknown"
            handleFirestoreError(e, OperationType.DELETE, "library_admins/$uid")
            Result.failure(IllegalStateException("________!"))
        }
    }

    fun observeIsDeveloper(uid: String): Flow<Boolean> = flow {
        val path = "developers/$uid"
        emitAll(
            wrapFirestoreCatch(
                db.collection("developers").document(uid)
                    .snapshots()
                    .map { snap -> snap.exists() },
                uid,
                OperationType.GET,
                path
            )
        )
    }

    suspend fun syncPublisherAccountFlag(isAdmin: Boolean): Result<Unit> {
        return try {
            val uid = requireUserId()
            db.collection("users").document(uid).update(
                mapOf(
                    "publisherAccount" to isAdmin,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.failure(IllegalStateException("تعذر تحديث شارة الناشر"))
        }
    }

    suspend fun claimDeveloperRole(code: String, currentProfile: UserProfile): Result<Unit> {
        return try {
            val uid = requireUserId()
            if (!DeveloperEasterEgg.isDeveloperActivationCode(code)) {
                return Result.failure(IllegalArgumentException("________!"))
            }
            val devRef = db.collection("developers").document(uid)
            val devClaimRef = db.collection("developer_claims").document(uid)
            val devCodeRef = db.collection("chat_codes").document(BadgeConstants.DEV_CHAT_CODE)
            val userRef = db.collection("users").document(uid)

            val existingDev = withTimeout(10_000L) { devRef.get().await() }
            if (existingDev.exists() && currentProfile.developerAccount && currentProfile.chatCode == BadgeConstants.DEV_CHAT_CODE) {
                return Result.success(Unit)
            }

            val existingCodeSnap = withTimeout(10_000L) { devCodeRef.get().await() }
            val codeOwnedByOther = existingCodeSnap.exists() && existingCodeSnap.getString("userId") != uid
            if (codeOwnedByOther) {
                return Result.failure(IllegalStateException("رقم المطور محجوز بالفعل"))
            }

            val batch = db.batch()
            if (!existingDev.exists()) {
                batch.set(
                    devClaimRef,
                    mapOf(
                        "devUid" to uid,
                        "secretCode" to BadgeConstants.DEV_SECRET_CODE,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(
                    devRef,
                    mapOf(
                        "devUid" to uid,
                        "activatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            if (!existingCodeSnap.exists()) {
                batch.set(
                    devCodeRef,
                    mapOf(
                        "userId" to uid,
                        "displayName" to currentProfile.displayName.take(50).ifBlank { "المطور" },
                        "handle" to currentProfile.handle.take(35).ifBlank { "@dev" },
                        "chatCode" to BadgeConstants.DEV_CHAT_CODE,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.update(
                userRef,
                mapOf(
                    "developerAccount" to true,
                    "chatCode" to BadgeConstants.DEV_CHAT_CODE,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            val oldCode = currentProfile.chatCode
            if (!oldCode.isNullOrBlank() && oldCode != BadgeConstants.DEV_CHAT_CODE && ChatCodeHelper.isValidFiveDigitCode(oldCode)) {
                batch.delete(db.collection("chat_codes").document(oldCode))
            }
            withTimeout(15_000L) {
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val uid = auth.currentUser?.uid ?: "unknown"
            handleFirestoreError(e, OperationType.WRITE, "developers/$uid")
            Result.failure(IllegalStateException("________!"))
        }
    }

    fun observePublicUsers(uid: String): Flow<List<UserProfile>> = flow {
        val path = "users"
        emitAll(
            wrapFirestoreCatch(
                db.collection("users")
                    .whereEqualTo("publicProfile", true)
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    },
                uid,
                OperationType.LIST,
                path
            )
        )
    }

    fun observePublicPosts(uid: String): Flow<List<BookPost>> = flow {
        val path = "posts"
        emitAll(
            wrapFirestoreCatch(
                db.collection("posts")
                    .whereEqualTo("visibility", "PUBLIC")
                    .limit(150)
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(BookPost::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                    },
                uid,
                OperationType.LIST,
                path
            )
        )
    }

    fun observeUserLikedPostIds(uid: String): Flow<Set<String>> = flow {
        val path = "post_likes"
        emitAll(
            wrapFirestoreCatch(
                db.collection("post_likes")
                    .whereEqualTo("userId", uid)
                    .snapshots()
                    .map { snap ->
                        snap.documents.mapNotNull { it.getString("postId") }.toSet()
                    },
                uid,
                OperationType.LIST,
                path
            )
        )
    }

    fun observeFollowingIds(uid: String): Flow<Set<String>> = flow {
        val path = "follows"
        emitAll(
            wrapFirestoreCatch(
                db.collection("follows")
                    .whereEqualTo("followerId", uid)
                    .snapshots()
                    .map { snap ->
                        snap.documents.mapNotNull { it.getString("targetId") }.toSet()
                    },
                uid,
                OperationType.LIST,
                path
            )
        )
    }

    fun observeNotifications(uid: String): Flow<List<AppNotification>> = flow {
        val path = "users/$uid/notifications"
        emitAll(
            wrapFirestoreCatch(
                db.collection("users").document(uid).collection("notifications")
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(AppNotification::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                    },
                uid,
                OperationType.LIST,
                path
            )
        )
    }

    fun observeCollections(uid: String): Flow<List<UserCollection>> = flow {
        val path = "users/$uid/collections"
        emitAll(
            wrapFirestoreCatch(
                db.collection("users").document(uid).collection("collections")
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(UserCollection::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                    },
                uid,
                OperationType.LIST,
                path
            )
        )
    }

    fun observeComments(postId: String, uid: String): Flow<List<BookComment>> = flow {
        val path = "posts/$postId/comments"
        emitAll(
            wrapFirestoreCatch(
                db.collection("posts").document(postId).collection("comments")
                    .whereEqualTo("postId", postId)
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(BookComment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                    },
                uid,
                OperationType.LIST,
                path
            )
        )
    }

    suspend fun saveUserProfile(
        displayName: String,
        handle: String,
        bio: String,
        isUpdate: Boolean
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("غير مسجل"))
        val path = "users/$uid"
        return try {
            val cleanName = displayName.trim()
            val cleanHandle = handle.trim()
            val cleanBio = bio.trim().take(200)

            HandleValidator.validateDisplayName(cleanName)?.let {
                return Result.failure(IllegalArgumentException(it))
            }
            HandleValidator.validateHandle(cleanHandle)?.let {
                return Result.failure(IllegalArgumentException(it))
            }

            val handleLower = cleanHandle.lowercase()
            val existingUsers = db.collection("users")
                .whereEqualTo("publicProfile", true)
                .get()
                .await()
            val taken = existingUsers.documents.any { doc ->
                doc.id != uid && doc.getString("handleLower") == handleLower
            }
            if (taken) {
                return Result.failure(IllegalArgumentException("هذا المعرف مستخدم بالفعل، يرجى اختيار معرف آخر"))
            }

            val userRef = db.collection("users").document(uid)
            val snap = userRef.get().await()
            if (!snap.exists() || !isUpdate) {
                val allocatedCode = allocateUniqueFiveDigitCode()
                    ?: return Result.failure(IllegalStateException("تعذر توليد رقم الدردشة، حاول مرة أخرى"))
                val codeRef = db.collection("chat_codes").document(allocatedCode)
                val payload = mutableMapOf<String, Any>(
                    "userId" to uid,
                    "displayName" to cleanName,
                    "handle" to cleanHandle,
                    "handleLower" to handleLower,
                    "publicProfile" to true,
                    "followersCount" to 0L,
                    "followingCount" to 0L,
                    "postsCount" to 0L,
                    "chatCode" to allocatedCode,
                    "developerAccount" to false,
                    "publisherAccount" to false,
                    "booksReadCount" to 0L,
                    "totalReadingSeconds" to 0L,
                    "customBadges" to emptyList<Map<String, Any>>(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (cleanBio.isNotEmpty()) {
                    payload["bio"] = cleanBio
                }
                val batch = db.batch()
                batch.set(
                    codeRef,
                    mapOf(
                        "userId" to uid,
                        "displayName" to cleanName,
                        "handle" to cleanHandle,
                        "chatCode" to allocatedCode,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.set(userRef, payload)
                batch.commit().await()
            } else {
                val batch = db.batch()
                batch.update(
                    userRef,
                    mapOf(
                        "displayName" to cleanName,
                        "handle" to cleanHandle,
                        "handleLower" to handleLower,
                        "bio" to cleanBio,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                val existingCode = snap.getString("chatCode")
                if (!existingCode.isNullOrBlank() && ChatCodeHelper.isValidLookupCode(existingCode)) {
                    batch.update(
                        db.collection("chat_codes").document(existingCode),
                        mapOf(
                            "displayName" to cleanName,
                            "handle" to cleanHandle
                        )
                    )
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (isUpdate) OperationType.UPDATE else OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    private suspend fun allocateUniqueFiveDigitCode(maxAttempts: Int = 8): String? {
        repeat(maxAttempts) {
            val candidate = ChatCodeHelper.generateRandomFiveDigitCode()
            val snap = withTimeout(8_000L) {
                db.collection("chat_codes").document(candidate).get().await()
            }
            if (!snap.exists()) return candidate
        }
        return null
    }

    suspend fun ensureUserChatCode(profile: UserProfile): Result<String> {
        return try {
            val uid = requireUserId()
            val existing = profile.chatCode
            if (!existing.isNullOrBlank() && ChatCodeHelper.isValidLookupCode(existing)) {
                return Result.success(existing)
            }
            val allocated = allocateUniqueFiveDigitCode()
                ?: return Result.failure(IllegalStateException("تعذر توليد رقم الدردشة الخاص"))
            val batch = db.batch()
            batch.set(
                db.collection("chat_codes").document(allocated),
                mapOf(
                    "userId" to uid,
                    "displayName" to profile.displayName.take(50),
                    "handle" to profile.handle.take(35),
                    "chatCode" to allocated,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                db.collection("users").document(uid),
                mapOf(
                    "chatCode" to allocated,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            withTimeout(12_000L) { batch.commit().await() }
            Result.success(allocated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "chat_codes")
            Result.failure(e)
        }
    }

    suspend fun publishBookPost(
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
        onUploadProgress: (Float) -> Unit = {}
    ): Result<String> {
        var path = "posts"
        return try {
            val uid = requireUserId()
            check(uid == actor.userId) { "تعذر التحقق من هوية الناشر" }
            val adminSnap = withTimeout(10_000L) {
                db.collection("library_admins").document(uid).get().await()
            }
            check(adminSnap.exists()) {
                "النشر مقتصر على مسؤولي المكتبة فقط"
            }
            val cleanTitle = title.trim()
            val cleanBookAuthor = bookAuthor.trim()
            val cleanSynopsis = synopsis.trim()
            val rawExternalUrl = externalPdfUrl?.trim()?.takeIf { it.isNotEmpty() }
            val uploadedDriveFileId: String? = GoogleDriveService.extractDriveFileId(rawExternalUrl)
            val cleanExternalUrl = if (uploadedDriveFileId != null) {
                GoogleDriveService.toCanonicalDriveUrl(uploadedDriveFileId)
            } else {
                rawExternalUrl
            }
            require(cleanTitle.isNotEmpty() && cleanTitle.length <= 120) { "يرجى إدخال عنوان الكتاب (حتى 120 حرفاً)" }
            require(cleanBookAuthor.isNotEmpty() && cleanBookAuthor.length <= 80) { "يرجى إدخال اسم المؤلف (حتى 80 حرفاً)" }
            require(cleanSynopsis.isNotEmpty() && cleanSynopsis.length <= 1500) { "يرجى إدخال نبذة عن الكتاب" }
            require(previewBase64.length >= 10) { "يرجى اختيار صورة غلاف أو ملف PDF / DjVu" }
            if (cleanExternalUrl != null) {
                require(cleanExternalUrl.startsWith("http://") || cleanExternalUrl.startsWith("https://")) {
                    "يجب أن يبدأ الرابط بـ https:// أو http://"
                }
                require(cleanExternalUrl.length <= 500) { "الرابط طويل جداً (الحد الأقصى 500 حرف)" }
            }

            val postRef = db.collection("posts").document()
            val postId = postRef.id
            path = postRef.path

            var uploadedFileSizeBytes: Long? = fileSizeBytes?.takeIf { it > 0L }
            var effectiveChunkCount = pdfChunkCount

            if (attachmentType == AttachmentType.PDF &&
                cleanExternalUrl == null &&
                pdfChunkCount > 0 &&
                pdfTempFile != null &&
                pdfTempFile.exists()
            ) {
                uploadedFileSizeBytes = pdfTempFile.length()

                // Lightweight batches (2 chunks ~1.1MB per commit across 3 parallel workers)
                // prevents Firestore SQLite/gRPC queue saturation & hanging commits.
                MediaUtils.streamPdfChunksInBatches(
                    file = pdfTempFile,
                    batchSize = 2,
                    parallelWorkers = 3,
                    totalChunks = pdfChunkCount,
                    onProgress = onUploadProgress
                ) { batchGroup ->
                    suspend fun commitOnce() {
                        val chunkBatch = db.batch()
                        batchGroup.forEach { (index, chunkStr) ->
                            val chunkRef = db.collection("post_attachments")
                                .document(postId)
                                .collection("chunks")
                                .document("chunk_$index")
                            chunkBatch.set(
                                chunkRef,
                                mapOf(
                                    "postId" to postId,
                                    "authorId" to uid,
                                    "chunkIndex" to index.toLong(),
                                    "dataBase64" to chunkStr,
                                    "createdAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                        withTimeout(45_000L) {
                            chunkBatch.commit().await()
                        }
                    }
                    try {
                        commitOnce()
                    } catch (firstErr: Exception) {
                        if (firstErr is CancellationException) throw firstErr
                        commitOnce()
                    }
                }
            } else if (cleanExternalUrl != null) {
                effectiveChunkCount = 0
            }

            val postPayload = mutableMapOf<String, Any>(
                "authorId" to uid,
                "publisherName" to actor.displayName,
                "publisherHandle" to actor.handle,
                "title" to cleanTitle,
                "bookAuthor" to cleanBookAuthor,
                "category" to category,
                "synopsis" to cleanSynopsis,
                "attachmentType" to attachmentType.name,
                "previewBase64" to previewBase64,
                "visibility" to "PUBLIC",
                "likesCount" to 0L,
                "commentsCount" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (attachmentType == AttachmentType.PDF) {
                pdfFileName?.let { postPayload["pdfFileName"] = it }
                pdfPageCount?.let { postPayload["pdfPageCount"] = it.coerceIn(1, 5000).toLong() }
                postPayload["pdfChunkCount"] = effectiveChunkCount.toLong()
                uploadedDriveFileId?.let { postPayload["driveFileId"] = it }
                uploadedFileSizeBytes?.let { postPayload["fileSizeBytes"] = it }
                cleanExternalUrl?.let { postPayload["externalPdfUrl"] = it }
            }

            val publishBatch = db.batch()
            publishBatch.set(postRef, postPayload)
            publishBatch.update(
                db.collection("users").document(uid),
                mapOf(
                    "postsCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            withTimeout(25_000L) {
                publishBatch.commit().await()
            }

            Result.success(postId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            Result.failure(
                IllegalStateException("انتهت مهلة الاتصال بالخادم، يرجى التأكد من الإنترنت أو استخدام رابط Google Drive")
            )
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    /**
     * Runs non-blocking post-publish work (saving encrypted local copy + notifying followers)
     * in the background after the Publish screen has already succeeded and closed.
     */
    suspend fun finalizePublishedPostBackground(
        context: Context,
        postId: String,
        title: String,
        synopsis: String,
        actor: UserProfile,
        pdfTempFile: File?
    ) {
        if (pdfTempFile != null && pdfTempFile.exists()) {
            try {
                EncryptedBookVault.encryptFileToVault(context, pdfTempFile, postId)
            } finally {
                pdfTempFile.delete()
            }
        }
        val uid = auth.currentUser?.uid ?: return
        try {
            val followersSnap = db.collection("follows")
                .whereEqualTo("targetId", uid)
                .get()
                .await()
            val followerIds = followersSnap.documents
                .mapNotNull { it.getString("followerId") }
                .filter { it != uid }
                .distinct()
            if (followerIds.isNotEmpty()) {
                followerIds.chunked(400).forEach { chunkIds ->
                    val notifBatch = db.batch()
                    chunkIds.forEach { followerId ->
                        val notifRef = db.collection("users")
                            .document(followerId)
                            .collection("notifications")
                            .document()
                        notifBatch.set(
                            notifRef,
                            mapOf(
                                "recipientId" to followerId,
                                "actorId" to uid,
                                "actorName" to actor.displayName,
                                "actorHandle" to actor.handle,
                                "type" to NotificationType.NEW_POST.name,
                                "postId" to postId,
                                "postTitle" to title.trim().take(120),
                                "previewText" to synopsis.trim().take(120),
                                "readStatus" to false,
                                "createdAt" to FieldValue.serverTimestamp()
                            )
                        )
                    }
                    notifBatch.commit().await()
                }
            }
        } catch (notifErr: Exception) {
            if (notifErr is CancellationException) throw notifErr
            handleFirestoreError(notifErr, OperationType.WRITE, "users/*/notifications")
        }
    }

    suspend fun deletePost(context: Context, post: BookPost): Result<Unit> {
        val path = "posts/${post.id}"
        return try {
            val uid = requireUserId()
            check(uid == post.authorId) { "لا يمكنك حذف منشور لا يخصك" }

            if (post.attachmentType == AttachmentType.PDF.name) {
                val chunksSnap = db.collection("post_attachments")
                    .document(post.id)
                    .collection("chunks")
                    .whereEqualTo("postId", post.id)
                    .get()
                    .await()
                if (!chunksSnap.isEmpty) {
                    chunksSnap.documents.chunked(200).forEach { group ->
                        val chunkDelBatch = db.batch()
                        group.forEach { chunkDelBatch.delete(it.reference) }
                        chunkDelBatch.commit().await()
                    }
                }
            }

            val batch = db.batch()
            batch.delete(db.collection("posts").document(post.id))
            batch.update(
                db.collection("users").document(uid),
                mapOf(
                    "postsCount" to FieldValue.increment(-1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            EncryptedBookVault.deleteFromVault(context, post.id)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleLike(post: BookPost, currentlyLiked: Boolean, actor: UserProfile): Result<Unit> {
        val path = "posts/${post.id}"
        return try {
            val uid = requireUserId()
            val likeRef = db.collection("post_likes").document("${post.id}_$uid")
            val postRef = db.collection("posts").document(post.id)
            val batch = db.batch()

            if (!currentlyLiked) {
                batch.set(
                    likeRef,
                    mapOf(
                        "postId" to post.id,
                        "userId" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.update(
                    postRef,
                    mapOf(
                        "likesCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                if (post.authorId != uid) {
                    val notifRef = db.collection("users")
                        .document(post.authorId)
                        .collection("notifications")
                        .document()
                    batch.set(
                        notifRef,
                        mapOf(
                            "recipientId" to post.authorId,
                            "actorId" to uid,
                            "actorName" to actor.displayName,
                            "actorHandle" to actor.handle,
                            "type" to NotificationType.LIKE.name,
                            "postId" to post.id,
                            "postTitle" to post.title.take(120),
                            "readStatus" to false,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            } else {
                batch.delete(likeRef)
                batch.update(
                    postRef,
                    mapOf(
                        "likesCount" to FieldValue.increment(-1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addComment(
        post: BookPost,
        text: String,
        actor: UserProfile,
        parentCommentId: String? = null,
        replyToAuthorId: String? = null,
        replyToAuthorName: String? = null,
        replyToAuthorHandle: String? = null,
        mentions: List<String> = emptyList(),
        mentionRecipientIds: List<String> = emptyList()
    ): Result<Unit> {
        val path = "posts/${post.id}/comments"
        return try {
            val uid = requireUserId()
            val cleanText = text.trim()
            require(cleanText.isNotEmpty() && cleanText.length <= 600) { "التعليق يجب أن يكون بين 1 و 600 حرف" }

            val commentRef = db.collection("posts").document(post.id).collection("comments").document()
            val postRef = db.collection("posts").document(post.id)
            val batch = db.batch()

            val commentPayload = mutableMapOf<String, Any>(
                "postId" to post.id,
                "authorId" to uid,
                "authorName" to actor.displayName,
                "authorHandle" to actor.handle,
                "text" to cleanText,
                "createdAt" to FieldValue.serverTimestamp()
            )
            if (!parentCommentId.isNullOrBlank()) {
                commentPayload["parentCommentId"] = parentCommentId
            }
            if (!replyToAuthorId.isNullOrBlank()) {
                commentPayload["replyToAuthorId"] = replyToAuthorId
            }
            if (!replyToAuthorName.isNullOrBlank()) {
                commentPayload["replyToAuthorName"] = replyToAuthorName.take(50)
            }
            if (!replyToAuthorHandle.isNullOrBlank()) {
                commentPayload["replyToAuthorHandle"] = replyToAuthorHandle.take(35)
            }
            val cleanMentions = mentions.distinct().take(10)
            if (cleanMentions.isNotEmpty()) {
                commentPayload["mentions"] = cleanMentions
            }

            batch.set(commentRef, commentPayload)
            batch.update(
                postRef,
                mapOf(
                    "commentsCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )

            // Notify post author, replied-to user, and @mentioned users (deduped, excluding self)
            val recipients = linkedSetOf<String>()
            if (post.authorId != uid && post.authorId.isNotBlank()) recipients.add(post.authorId)
            if (!replyToAuthorId.isNullOrBlank() && replyToAuthorId != uid) recipients.add(replyToAuthorId)
            mentionRecipientIds.forEach { targetId ->
                if (targetId.isNotBlank() && targetId != uid) recipients.add(targetId)
            }

            recipients.take(8).forEach { recipientId ->
                val notifRef = db.collection("users")
                    .document(recipientId)
                    .collection("notifications")
                    .document()
                batch.set(
                    notifRef,
                    mapOf(
                        "recipientId" to recipientId,
                        "actorId" to uid,
                        "actorName" to actor.displayName,
                        "actorHandle" to actor.handle,
                        "type" to NotificationType.COMMENT.name,
                        "postId" to post.id,
                        "postTitle" to post.title.take(120),
                        "previewText" to cleanText.take(140),
                        "readStatus" to false,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteComment(postId: String, comment: BookComment): Result<Unit> {
        val path = "posts/$postId/comments/${comment.id}"
        return try {
            val uid = requireUserId()
            check(uid == comment.authorId) { "لا يمكنك حذف تعليق لا يخصك" }
            val batch = db.batch()
            batch.delete(db.collection("posts").document(postId).collection("comments").document(comment.id))
            batch.update(
                db.collection("posts").document(postId),
                mapOf(
                    "commentsCount" to FieldValue.increment(-1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleFollow(targetUserId: String, currentlyFollowing: Boolean): Result<Unit> {
        val path = "follows"
        return try {
            val uid = requireUserId()
            require(uid != targetUserId) { "لا يمكنك متابعة نفسك" }
            val followRef = db.collection("follows").document("${uid}_$targetUserId")
            val targetRef = db.collection("users").document(targetUserId)
            val actorRef = db.collection("users").document(uid)
            val batch = db.batch()

            if (!currentlyFollowing) {
                batch.set(
                    followRef,
                    mapOf(
                        "followerId" to uid,
                        "targetId" to targetUserId,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.update(
                    targetRef,
                    mapOf(
                        "followersCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.update(
                    actorRef,
                    mapOf(
                        "followingCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.delete(followRef)
                batch.update(
                    targetRef,
                    mapOf(
                        "followersCount" to FieldValue.increment(-1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.update(
                    actorRef,
                    mapOf(
                        "followingCount" to FieldValue.increment(-1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    /**
     * Ensures the PDF book is cached in the app-private AES-256-GCM EncryptedBookVault,
     * downloading chunks in small memory-safe batches if not yet saved locally, and returns
     * a temporary decrypted file ready for PdfRenderer.
     */
    suspend fun ensurePdfDecryptedFile(
        context: Context,
        post: BookPost,
        keepDecryptedForViewer: Boolean = true,
        onDownloadProgress: (Float?) -> Unit = {}
    ): Result<File> {
        val path = "post_attachments/${post.id}/chunks"
        if (EncryptedBookVault.isBookInVault(context, post.id)) {
            return if (keepDecryptedForViewer) {
                EncryptedBookVault.decryptBookFromVault(context, post.id)
            } else {
                Result.success(File(context.applicationContext.cacheDir, "vault_cached_${post.id}"))
            }
        }

        val tempDownload = File(context.applicationContext.cacheDir, "dl_${post.id}_${System.currentTimeMillis()}.pdf")
        return try {
            requireUserId()
            val expectedChunks = (post.pdfChunkCount ?: 0L).toInt()
            val directDriveId = post.driveFileId?.takeIf { it.isNotBlank() }
                ?: GoogleDriveService.extractDriveFileId(post.externalPdfUrl)
            if (!directDriveId.isNullOrBlank()) {
                val dlRes = GoogleDriveService.downloadPublicDrivePdf(
                    driveFileId = directDriveId,
                    destFile = tempDownload,
                    onProgress = onDownloadProgress
                )
                if (dlRes.isFailure) {
                    tempDownload.delete()
                    return Result.failure(
                        dlRes.exceptionOrNull() ?: IllegalStateException("تعذر تنزيل الكتاب من Google Drive")
                    )
                }
            } else if (expectedChunks > 0) {
                val workerCount = 24.coerceAtMost(expectedChunks)
                val nextChunkToFetch = AtomicInteger(0)
                val nextChunkToWrite = AtomicInteger(0)
                val downloadedCount = AtomicInteger(0)
                val readyChunks = HashMap<Int, ByteArray>()
                val writeLock = Mutex()
                val chunksCollection = db.collection("post_attachments")
                    .document(post.id)
                    .collection("chunks")

                withContext(Dispatchers.IO) {
                    BufferedOutputStream(FileOutputStream(tempDownload), 512 * 1024).use { bos ->
                        coroutineScope {
                            val workers = List(workerCount) {
                                launch {
                                    while (true) {
                                        val idx = nextChunkToFetch.getAndIncrement()
                                        if (idx >= expectedChunks) break
                                        val snap = chunksCollection.document("chunk_$idx").get().await()
                                        val b64 = snap.getString("dataBase64")
                                            ?: throw IllegalStateException("جزء من ملف الكتاب مفقود ($idx)")
                                        val bytes = Base64.decode(b64, Base64.DEFAULT)

                                        writeLock.withLock {
                                            readyChunks[idx] = bytes
                                            while (true) {
                                                val writeIdx = nextChunkToWrite.get()
                                                val orderedBytes = readyChunks.remove(writeIdx) ?: break
                                                bos.write(orderedBytes)
                                                nextChunkToWrite.incrementAndGet()
                                            }
                                        }
                                        val done = downloadedCount.incrementAndGet()
                                        onDownloadProgress((done.toFloat() / expectedChunks.toFloat()).coerceIn(0f, 1f))
                                    }
                                }
                            }
                            workers.forEach { it.join() }
                        }
                        bos.flush()
                    }
                }
            } else if (!post.externalPdfUrl.isNullOrBlank()) {
                val dlRes = GoogleDriveService.downloadDirectBookUrl(
                    rawUrl = post.externalPdfUrl,
                    destFile = tempDownload,
                    onProgress = onDownloadProgress
                )
                if (dlRes.isFailure) {
                    tempDownload.delete()
                    return Result.failure(
                        dlRes.exceptionOrNull() ?: IllegalStateException("تعذر تنزيل الكتاب من الرابط الخارجي")
                    )
                }
            } else {
                onDownloadProgress(null)
                val snap = db.collection("post_attachments")
                    .document(post.id)
                    .collection("chunks")
                    .whereEqualTo("postId", post.id)
                    .get()
                    .await()
                val chunks = snap.toObjects(PdfChunk::class.java).sortedBy { it.chunkIndex }
                if (chunks.isEmpty()) {
                    tempDownload.delete()
                    return Result.failure(IllegalStateException("ملف الكتاب غير متوفر"))
                }
                withContext(Dispatchers.IO) {
                    BufferedOutputStream(FileOutputStream(tempDownload), 256 * 1024).use { bos ->
                        chunks.forEach { chunk ->
                            bos.write(Base64.decode(chunk.dataBase64, Base64.DEFAULT))
                        }
                        bos.flush()
                    }
                }
            }

            val encryptResult = EncryptedBookVault.encryptFileToVault(context, tempDownload, post.id)
            if (encryptResult.isFailure) {
                tempDownload.delete()
                return Result.failure(
                    encryptResult.exceptionOrNull() ?: IllegalStateException("فشل تشفير الملف محلياً")
                )
            }
            if (keepDecryptedForViewer) {
                Result.success(EncryptedBookVault.promoteTempToDecryptedFile(context, tempDownload, post.id))
            } else {
                tempDownload.delete()
                Result.success(encryptResult.getOrThrow())
            }
        } catch (e: CancellationException) {
            tempDownload.delete()
            throw e
        } catch (e: Exception) {
            tempDownload.delete()
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun createCollection(
        name: String,
        interestCategory: String,
        description: String,
        initialPostId: String? = null
    ): Result<Unit> {
        var path = "users/collections"
        return try {
            val uid = requireUserId()
            val cleanName = name.trim()
            val cleanCat = interestCategory.trim()
            val cleanDesc = description.trim().take(200)
            require(cleanName.isNotEmpty() && cleanName.length <= 60) { "اسم القائمة مطلوب (حتى 60 حرفاً)" }
            require(cleanCat.isNotEmpty() && cleanCat.length <= 40) { "تصنيف القائمة مطلوب" }

            val colRef = db.collection("users").document(uid).collection("collections").document()
            path = colRef.path
            val postIds = if (initialPostId != null) listOf(initialPostId) else emptyList()
            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "name" to cleanName,
                "interestCategory" to cleanCat,
                "postIds" to postIds,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (cleanDesc.isNotEmpty()) {
                payload["description"] = cleanDesc
            }
            colRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun togglePostInCollection(collection: UserCollection, postId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("غير مسجل"))
        val path = "users/$uid/collections/${collection.id}"
        return try {
            val updatedIds = if (collection.postIds.contains(postId)) {
                collection.postIds - postId
            } else {
                if (collection.postIds.size >= 100) {
                    return Result.failure(IllegalStateException("القائمة ممتلئة (الحد الأقصى 100 كتاب)"))
                }
                collection.postIds + postId
            }
            db.collection("users").document(uid).collection("collections")
                .document(collection.id)
                .update(
                    mapOf(
                        "postIds" to updatedIds,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteCollection(collectionId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("غير مسجل"))
        val path = "users/$uid/collections/$collectionId"
        return try {
            db.collection("users").document(uid).collection("collections")
                .document(collectionId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun markNotificationRead(notificationId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("غير مسجل"))
        val path = "users/$uid/notifications/$notificationId"
        return try {
            db.collection("users").document(uid).collection("notifications")
                .document(notificationId)
                .update("readStatus", true)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun markAllNotificationsRead(unreadIds: List<String>): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("غير مسجل"))
        val path = "users/$uid/notifications"
        return try {
            if (unreadIds.isEmpty()) return Result.success(Unit)
            unreadIds.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { notifId ->
                    val ref = db.collection("users").document(uid).collection("notifications").document(notifId)
                    batch.update(ref, "readStatus", true)
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- ACTIVITIES (Admin-uploaded videos watched by all members) ---

    fun observeActivityVideos(uid: String): Flow<List<ActivityVideo>> = flow {
        if (uid.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val queryFlow = wrapFirestoreCatch(
            db.collection("activity_videos")
                .whereEqualTo("visibility", "PUBLIC")
                .snapshots(com.google.firebase.firestore.MetadataChanges.EXCLUDE)
                .map { snap ->
                    snap.toObjects(ActivityVideo::class.java)
                        .sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                },
            uid,
            OperationType.LIST,
            "activity_videos"
        )
        emitAll(queryFlow)
    }

    fun observeUserLikedActivityIds(uid: String): Flow<Set<String>> = flow {
        if (uid.isBlank()) {
            emit(emptySet())
            return@flow
        }
        val queryFlow = wrapFirestoreCatch(
            db.collection("activity_likes")
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snap ->
                    snap.documents.mapNotNull { it.getString("activityId") }.toSet()
                },
            uid,
            OperationType.LIST,
            "activity_likes"
        )
        emitAll(queryFlow)
    }

    suspend fun publishActivityVideo(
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
        onUploadProgress: (Float) -> Unit = {}
    ): Result<String> {
        var path = "activity_videos"
        return try {
            val uid = requireUserId()
            check(uid == actor.userId) { "تعذر التحقق من هوية الناشر" }
            val adminSnap = withTimeout(10_000L) {
                db.collection("library_admins").document(uid).get().await()
            }
            check(adminSnap.exists()) {
                "رفع فيديوهات النشاطات مقتصر على مسؤولي المكتبة فقط"
            }

            val cleanTitle = title.trim()
            val cleanDesc = description.trim()
            val cleanTag = activityTag.trim().ifEmpty { "عام" }.take(50)
            val rawExternalUrl = externalVideoUrl?.trim()?.takeIf { it.isNotEmpty() }
            val driveId = GoogleDriveService.extractDriveFileId(rawExternalUrl)
            val cleanExternalUrl = if (driveId != null) {
                GoogleDriveService.toCanonicalDriveUrl(driveId)
            } else {
                rawExternalUrl
            }

            require(cleanTitle.isNotEmpty() && cleanTitle.length <= 120) { "يرجى إدخال عنوان النشاط (حتى 120 حرفاً)" }
            require(cleanDesc.isNotEmpty() && cleanDesc.length <= 1500) { "يرجى إدخال وصف للنشاط" }
            require(thumbnailBase64.length >= 10) { "يرجى توفير صورة مصغرة للفيديو" }
            if (cleanExternalUrl != null) {
                require(cleanExternalUrl.startsWith("http://") || cleanExternalUrl.startsWith("https://")) {
                    "يجب أن يبدأ رابط الفيديو بـ https:// أو http://"
                }
                require(cleanExternalUrl.length <= 500) { "الرابط طويل جداً (الحد الأقصى 500 حرف)" }
            }

            val activityRef = db.collection("activity_videos").document()
            val activityId = activityRef.id
            path = activityRef.path

            var uploadedSizeBytes: Long? = fileSizeBytes?.takeIf { it > 0L }
            var effectiveChunkCount = videoChunkCount

            if (cleanExternalUrl == null && videoChunkCount > 0 && videoTempFile != null && videoTempFile.exists()) {
                uploadedSizeBytes = videoTempFile.length()
                MediaUtils.streamPdfChunksInBatches(
                    file = videoTempFile,
                    batchSize = 2,
                    parallelWorkers = 3,
                    totalChunks = videoChunkCount,
                    onProgress = onUploadProgress
                ) { batchGroup ->
                    suspend fun commitOnce() {
                        val chunkBatch = db.batch()
                        batchGroup.forEach { (index, chunkStr) ->
                            val chunkRef = db.collection("activity_chunks")
                                .document(activityId)
                                .collection("chunks")
                                .document("chunk_$index")
                            chunkBatch.set(
                                chunkRef,
                                mapOf(
                                    "activityId" to activityId,
                                    "authorId" to uid,
                                    "chunkIndex" to index.toLong(),
                                    "dataBase64" to chunkStr,
                                    "createdAt" to FieldValue.serverTimestamp()
                                )
                            )
                        }
                        withTimeout(45_000L) {
                            chunkBatch.commit().await()
                        }
                    }
                    try {
                        commitOnce()
                    } catch (firstErr: Exception) {
                        if (firstErr is CancellationException) throw firstErr
                        commitOnce()
                    }
                }
            } else if (cleanExternalUrl != null) {
                effectiveChunkCount = 0
            }

            val payload = mutableMapOf<String, Any>(
                "authorId" to uid,
                "publisherName" to actor.displayName,
                "publisherHandle" to actor.handle,
                "title" to cleanTitle,
                "description" to cleanDesc,
                "activityTag" to cleanTag,
                "thumbnailBase64" to thumbnailBase64,
                "visibility" to "PUBLIC",
                "likesCount" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            videoFileName?.take(150)?.let { payload["videoFileName"] = it }
            durationSeconds?.let { payload["durationSeconds"] = it.coerceIn(0L, 36_000L) }
            if (effectiveChunkCount > 0) {
                payload["videoChunkCount"] = effectiveChunkCount.toLong()
            }
            driveId?.let { payload["driveFileId"] = it }
            uploadedSizeBytes?.let { payload["fileSizeBytes"] = it }
            cleanExternalUrl?.let { payload["externalVideoUrl"] = it }

            withTimeout(25_000L) {
                activityRef.set(payload).await()
            }

            if (videoTempFile != null && videoTempFile.exists()) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val target = getCachedActivityVideoFile(context, activityId)
                        target.parentFile?.mkdirs()
                        videoTempFile.copyTo(target, overwrite = true)
                        videoTempFile.delete()
                    }
                }
            }
            Result.success(activityId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteActivityVideo(context: Context, activity: ActivityVideo): Result<Unit> {
        val path = "activity_videos/${activity.id}"
        return try {
            requireUserId()
            getCachedActivityVideoFile(context, activity.id).delete()
            if ((activity.videoChunkCount ?: 0L) > 0L) {
                val chunks = db.collection("activity_chunks")
                    .document(activity.id)
                    .collection("chunks")
                    .whereEqualTo("activityId", activity.id)
                    .get()
                    .await()
                chunks.documents.chunked(400).forEach { slice ->
                    val batch = db.batch()
                    slice.forEach { batch.delete(it.reference) }
                    batch.commit().await()
                }
            }
            db.collection("activity_videos").document(activity.id).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleActivityLike(activity: ActivityVideo, currentlyLiked: Boolean): Result<Unit> {
        val path = "activity_videos/${activity.id}"
        return try {
            val uid = requireUserId()
            val likeRef = db.collection("activity_likes").document("${activity.id}_$uid")
            val actRef = db.collection("activity_videos").document(activity.id)
            val batch = db.batch()
            if (currentlyLiked) {
                batch.delete(likeRef)
                batch.update(
                    actRef,
                    mapOf(
                        "likesCount" to FieldValue.increment(-1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    likeRef,
                    mapOf(
                        "activityId" to activity.id,
                        "userId" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.update(
                    actRef,
                    mapOf(
                        "likesCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private fun getCachedActivityVideoFile(context: Context, activityId: String): File {
        val dir = File(context.applicationContext.cacheDir, "activities")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "act_${activityId}.mp4")
    }

    suspend fun ensureActivityVideoFile(
        context: Context,
        activity: ActivityVideo,
        onDownloadProgress: (Float?) -> Unit = {}
    ): Result<File> {
        val cachedFile = getCachedActivityVideoFile(context, activity.id)
        if (cachedFile.exists() && cachedFile.length() > 64L) {
            return Result.success(cachedFile)
        }

        val tempDownload = File(context.applicationContext.cacheDir, "dl_act_${activity.id}_${System.currentTimeMillis()}.mp4")
        val path = "activity_chunks/${activity.id}/chunks"
        return try {
            requireUserId()
            val expectedChunks = (activity.videoChunkCount ?: 0L).toInt()
            val directDriveId = activity.driveFileId?.takeIf { it.isNotBlank() }
                ?: GoogleDriveService.extractDriveFileId(activity.externalVideoUrl)

            if (!directDriveId.isNullOrBlank()) {
                val dlRes = GoogleDriveService.downloadPublicDriveVideo(
                    driveFileId = directDriveId,
                    destFile = tempDownload,
                    onProgress = onDownloadProgress
                )
                if (dlRes.isFailure) {
                    tempDownload.delete()
                    return Result.failure(
                        dlRes.exceptionOrNull() ?: IllegalStateException("تعذر تنزيل الفيديو من Google Drive")
                    )
                }
            } else if (expectedChunks > 0) {
                val workerCount = 24.coerceAtMost(expectedChunks)
                val nextChunkToFetch = AtomicInteger(0)
                val nextChunkToWrite = AtomicInteger(0)
                val downloadedCount = AtomicInteger(0)
                val readyChunks = HashMap<Int, ByteArray>()
                val writeLock = Mutex()
                val chunksCollection = db.collection("activity_chunks")
                    .document(activity.id)
                    .collection("chunks")

                withContext(Dispatchers.IO) {
                    BufferedOutputStream(FileOutputStream(tempDownload), 512 * 1024).use { bos ->
                        coroutineScope {
                            val workers = List(workerCount) {
                                launch {
                                    while (true) {
                                        val idx = nextChunkToFetch.getAndIncrement()
                                        if (idx >= expectedChunks) break
                                        val snap = chunksCollection.document("chunk_$idx").get().await()
                                        val b64 = snap.getString("dataBase64")
                                            ?: throw IllegalStateException("جزء من الفيديو مفقود ($idx)")
                                        val bytes = Base64.decode(b64, Base64.DEFAULT)

                                        writeLock.withLock {
                                            readyChunks[idx] = bytes
                                            while (true) {
                                                val writeIdx = nextChunkToWrite.get()
                                                val orderedBytes = readyChunks.remove(writeIdx) ?: break
                                                bos.write(orderedBytes)
                                                nextChunkToWrite.incrementAndGet()
                                            }
                                        }
                                        val done = downloadedCount.incrementAndGet()
                                        onDownloadProgress((done.toFloat() / expectedChunks.toFloat()).coerceIn(0f, 1f))
                                    }
                                }
                            }
                            workers.forEach { it.join() }
                        }
                        bos.flush()
                    }
                }
            } else if (!activity.externalVideoUrl.isNullOrBlank()) {
                val dlRes = GoogleDriveService.downloadDirectVideoUrl(
                    rawUrl = activity.externalVideoUrl,
                    destFile = tempDownload,
                    onProgress = onDownloadProgress
                )
                if (dlRes.isFailure) {
                    tempDownload.delete()
                    return Result.failure(
                        dlRes.exceptionOrNull() ?: IllegalStateException("تعذر تنزيل الفيديو من الرابط الخارجي")
                    )
                }
            } else {
                tempDownload.delete()
                return Result.failure(IllegalStateException("ملف الفيديو غير متوفر"))
            }

            withContext(Dispatchers.IO) {
                cachedFile.parentFile?.mkdirs()
                if (!tempDownload.renameTo(cachedFile)) {
                    tempDownload.copyTo(cachedFile, overwrite = true)
                    tempDownload.delete()
                }
            }
            Result.success(cachedFile)
        } catch (e: CancellationException) {
            tempDownload.delete()
            throw e
        } catch (e: Exception) {
            tempDownload.delete()
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    // --- CUSTOM & RARE BADGES (Developer Only) ---

    suspend fun awardCustomBadge(
        targetUserId: String,
        targetCurrentBadges: List<UserBadge>,
        label: String,
        colorHex: String,
        rare: Boolean,
        badgeId: String? = null
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            val devSnap = withTimeout(10_000L) {
                db.collection("developers").document(uid).get().await()
            }
            check(devSnap.exists()) { "توزيع الشارات مقتصر على المطور المعتمد فقط" }

            val cleanLabel = label.trim()
            require(cleanLabel.isNotEmpty() && cleanLabel.length <= 40) {
                "اسم الشارة يجب أن يكون بين 1 و 40 حرفاً"
            }
            val cleanHex = colorHex.trim().uppercase()
            require(BadgeConstants.isValidHexColor(cleanHex)) {
                "صيغة اللون غير صالحة (مثال: #39FF14)"
            }
            val finalId = badgeId?.takeIf { it.isNotBlank() }
                ?: if (cleanLabel == BadgeConstants.WHITE_HAT_LABEL) {
                    BadgeConstants.WHITE_HAT_BADGE_ID
                } else {
                    "custom_${System.currentTimeMillis()}"
                }

            val updatedList = targetCurrentBadges.filterNot {
                it.id == finalId || it.label.equals(cleanLabel, ignoreCase = true)
            } + UserBadge(
                id = finalId,
                label = cleanLabel,
                colorHex = cleanHex,
                rare = rare,
                awardedBy = uid
            )
            require(updatedList.size <= 12) { "الحد الأقصى للشارات المخصصة هو 12 شارة" }

            val serialized = updatedList.map { b ->
                mapOf(
                    "id" to b.id,
                    "label" to b.label,
                    "colorHex" to b.colorHex,
                    "rare" to b.rare,
                    "awardedBy" to b.awardedBy.ifBlank { uid }
                )
            }
            db.collection("users").document(targetUserId).update(
                mapOf(
                    "customBadges" to serialized,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$targetUserId")
            Result.failure(e)
        }
    }

    suspend fun removeCustomBadge(
        targetUserId: String,
        targetCurrentBadges: List<UserBadge>,
        badgeId: String
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            val devSnap = withTimeout(10_000L) {
                db.collection("developers").document(uid).get().await()
            }
            check(devSnap.exists()) { "إزالة الشارات مقتصرة على المطور المعتمد فقط" }

            val serialized = targetCurrentBadges.filterNot { it.id == badgeId }.map { b ->
                mapOf(
                    "id" to b.id,
                    "label" to b.label,
                    "colorHex" to b.colorHex,
                    "rare" to b.rare,
                    "awardedBy" to b.awardedBy.ifBlank { uid }
                )
            }
            db.collection("users").document(targetUserId).update(
                mapOf(
                    "customBadges" to serialized,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$targetUserId")
            Result.failure(e)
        }
    }

    // --- READING PROGRESS TRACKING (50 Books -> متفاعل, 24 Hours -> قارئ) ---

    suspend fun recordBookOpened(bookId: String): Result<Boolean> {
        return try {
            val uid = requireUserId()
            if (bookId.isBlank()) return Result.success(false)
            val recordRef = db.collection("users").document(uid).collection("read_books").document(bookId)
            val snap = withTimeout(10_000L) { recordRef.get().await() }
            if (snap.exists()) return Result.success(false)

            val batch = db.batch()
            batch.set(
                recordRef,
                mapOf(
                    "userId" to uid,
                    "bookId" to bookId,
                    "openedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                db.collection("users").document(uid),
                mapOf(
                    "booksReadCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.success(false)
        }
    }

    suspend fun addReadingSeconds(deltaSeconds: Long): Result<Unit> {
        return try {
            val uid = requireUserId()
            val clamped = deltaSeconds.coerceIn(0L, 3600L)
            if (clamped <= 0L) return Result.success(Unit)
            db.collection("users").document(uid).update(
                mapOf(
                    "totalReadingSeconds" to FieldValue.increment(clamped),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.failure(IllegalStateException("تعذر حفظ وقت القراءة"))
        }
    }

    // --- PRIVATE CHAT (5-digit permanent privacy codes + Developer 7780) ---

    fun observeChatThreads(uid: String): Flow<List<ChatThread>> = flow {
        val path = "chats"
        emitAll(
            wrapFirestoreCatch(
                db.collection("chats")
                    .whereArrayContains("participants", uid)
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(ChatThread::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                    },
                uid,
                OperationType.LIST,
                path
            )
        )
    }

    fun observeChatMessages(chatId: String, uid: String): Flow<List<ChatMessage>> = flow {
        val path = "chats/$chatId/messages"
        emitAll(
            wrapFirestoreCatch(
                db.collection("chats").document(chatId).collection("messages")
                    .whereEqualTo("chatId", chatId)
                    .whereArrayContains("participants", uid)
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                    },
                uid,
                OperationType.LIST,
                path
            )
        )
    }

    suspend fun lookupChatCode(rawCode: String): Result<ChatCodeEntry?> {
        return try {
            requireUserId()
            val clean = rawCode.trim()
            if (!ChatCodeHelper.isValidLookupCode(clean)) {
                return Result.failure(IllegalArgumentException("أدخل رقماً مكوناً من 5 أرقام (أو 7780 للمطور)"))
            }
            val snap = withTimeout(10_000L) {
                db.collection("chat_codes").document(clean).get().await()
            }
            val entry = if (snap.exists()) {
                snap.toObject(ChatCodeEntry::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
            Result.success(entry)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "chat_codes/$rawCode")
            Result.failure(e)
        }
    }

    suspend fun openOrCreateChat(me: UserProfile, other: ChatCodeEntry): Result<ChatThread> {
        return try {
            val uid = requireUserId()
            require(other.userId.isNotBlank() && other.userId != uid) {
                "لا يمكنك مراسلة نفسك"
            }
            val myCode = me.chatCode?.takeIf { it.isNotBlank() } ?: ensureUserChatCode(me).getOrThrow()
            val chatId = ChatCodeHelper.buildChatId(uid, other.userId)
            val chatRef = db.collection("chats").document(chatId)
            val existing = withTimeout(10_000L) { chatRef.get().await() }
            if (existing.exists()) {
                val thread = existing.toObject(ChatThread::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                if (thread != null) return Result.success(thread)
            }

            val (firstId, secondId) = ChatCodeHelper.orderedPair(uid, other.userId)
            val isMeFirst = firstId == uid
            val userAName = if (isMeFirst) me.displayName else other.displayName
            val userAHandle = if (isMeFirst) me.handle else other.handle
            val userACode = if (isMeFirst) myCode else other.chatCode
            val userBName = if (isMeFirst) other.displayName else me.displayName
            val userBHandle = if (isMeFirst) other.handle else me.handle
            val userBCode = if (isMeFirst) other.chatCode else myCode

            val payload = mapOf(
                "participants" to listOf(firstId, secondId),
                "userAId" to firstId,
                "userAName" to userAName.take(50).ifBlank { "عضو" },
                "userAHandle" to userAHandle.take(35).ifBlank { "@user" },
                "userAChatCode" to userACode,
                "userBId" to secondId,
                "userBName" to userBName.take(50).ifBlank { "عضو" },
                "userBHandle" to userBHandle.take(35).ifBlank { "@user" },
                "userBChatCode" to userBCode,
                "lastMessageText" to "",
                "lastMessageSenderId" to "",
                "unreadFor" to emptyList<String>(),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            withTimeout(12_000L) { chatRef.set(payload).await() }
            val created = ChatThread(
                id = chatId,
                participants = listOf(firstId, secondId),
                userAId = firstId,
                userAName = userAName,
                userAHandle = userAHandle,
                userAChatCode = userACode,
                userBId = secondId,
                userBName = userBName,
                userBHandle = userBHandle,
                userBChatCode = userBCode
            )
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "chats")
            Result.failure(e)
        }
    }

    suspend fun sendChatMessage(
        chat: ChatThread,
        me: UserProfile,
        text: String,
        sharedPost: BookPost? = null
    ): Result<ChatMessage> {
        return try {
            val uid = requireUserId()
            val cleanText = text.trim()
            require(cleanText.isNotEmpty() || sharedPost != null) { "اكتب رسالة أو اختر كتاباً للمشاركة" }
            require(cleanText.length <= 1000) { "الرسالة طويلة جداً (الحد الأقصى 1000 حرف)" }

            val otherId = chat.otherUserId(uid)
            val chatRef = db.collection("chats").document(chat.id)
            val msgRef = chatRef.collection("messages").document()
            val preview = when {
                sharedPost != null && cleanText.isNotEmpty() -> "📚 ${sharedPost.title}: $cleanText"
                sharedPost != null -> "📚 شارك كتاب: ${sharedPost.title}"
                else -> cleanText
            }.take(1000)

            val msgPayload = mutableMapOf<String, Any>(
                "chatId" to chat.id,
                "participants" to chat.participants,
                "senderId" to uid,
                "senderName" to me.displayName.take(50),
                "senderHandle" to me.handle.take(35),
                "text" to cleanText,
                "createdAt" to FieldValue.serverTimestamp()
            )
            if (sharedPost != null) {
                msgPayload["sharedPostId"] = sharedPost.id
                msgPayload["sharedPostTitle"] = sharedPost.title.take(120)
                msgPayload["sharedPostAuthor"] = sharedPost.bookAuthor.take(80)
                msgPayload["sharedPostAttachmentType"] = sharedPost.attachmentType
            }

            val batch = db.batch()
            batch.set(msgRef, msgPayload)
            val threadUpdates = mutableMapOf<String, Any>(
                "lastMessageText" to preview,
                "lastMessageSenderId" to uid,
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "unreadFor" to listOf(otherId),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (chat.userAId == uid) {
                threadUpdates["userAName"] = me.displayName.take(50)
                threadUpdates["userAHandle"] = me.handle.take(35)
                if (!me.chatCode.isNullOrBlank()) threadUpdates["userAChatCode"] = me.chatCode
            } else {
                threadUpdates["userBName"] = me.displayName.take(50)
                threadUpdates["userBHandle"] = me.handle.take(35)
                if (!me.chatCode.isNullOrBlank()) threadUpdates["userBChatCode"] = me.chatCode
            }
            batch.update(chatRef, threadUpdates)
            withTimeout(12_000L) { batch.commit().await() }
            Result.success(
                ChatMessage(
                    id = msgRef.id,
                    chatId = chat.id,
                    participants = chat.participants,
                    senderId = uid,
                    senderName = me.displayName.take(50),
                    senderHandle = me.handle.take(35),
                    text = cleanText,
                    sharedPostId = sharedPost?.id,
                    sharedPostTitle = sharedPost?.title?.take(120),
                    sharedPostAuthor = sharedPost?.bookAuthor?.take(80),
                    sharedPostAttachmentType = sharedPost?.attachmentType,
                    createdAt = Timestamp.now()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "chats/${chat.id}/messages")
            Result.failure(e)
        }
    }

    /**
     * Deletes a private chat message from Firestore after the recipient has safely persisted it
     * in their device-local Room database so Firestore acts purely as a temporary relay.
     */
    suspend fun deleteDeliveredPrivateMessage(chatId: String, messageId: String): Result<Unit> {
        return try {
            requireUserId()
            db.collection("chats").document(chatId)
                .collection("messages").document(messageId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.failure(IllegalStateException("تعذر حذف الرسالة المؤقتة"))
        }
    }

    /**
     * Pulls any waiting private relay messages across all threads for [uid].
     * Caller MUST persist them locally before deleting delivered copies.
     */
    suspend fun fetchPendingPrivateMessages(uid: String, threadIds: List<String>): List<ChatMessage> {
        val collected = mutableListOf<ChatMessage>()
        for (chatId in threadIds.take(25)) {
            runCatching {
                val snap = db.collection("chats").document(chatId).collection("messages")
                    .whereEqualTo("chatId", chatId)
                    .whereArrayContains("participants", uid)
                    .get()
                    .await()
                collected.addAll(
                    snap.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                )
            }
        }
        return collected
    }

    suspend fun markChatRead(chat: ChatThread, uid: String): Result<Unit> {
        return try {
            if (!chat.unreadFor.contains(uid)) return Result.success(Unit)
            val remaining = chat.unreadFor.filterNot { it == uid }
            db.collection("chats").document(chat.id).update(
                mapOf(
                    "unreadFor" to remaining,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.failure(IllegalStateException("تعذر تحديث حالة القراءة"))
        }
    }

    // --- PUBLIC GROUP CHATS ---

    fun observePublicGroups(uid: String): Flow<List<PublicGroup>> = flow {
        val path = "public_groups"
        emitAll(
            wrapFirestoreCatch(
                db.collection(path)
                    .whereEqualTo("visibility", "PUBLIC")
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(PublicGroup::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                    },
                uid,
                OperationType.LIST,
                path
            )
        )
    }

    fun observePublicGroupMessages(groupId: String, uid: String): Flow<List<PublicGroupMessage>> = flow {
        val path = "public_groups/$groupId/messages"
        emitAll(
            wrapFirestoreCatch(
                db.collection("public_groups").document(groupId).collection("messages")
                    .whereEqualTo("groupId", groupId)
                    .snapshots()
                    .map { snap ->
                        snap.toObjects(PublicGroupMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            .sortedBy { it.createdAt ?: Timestamp(0, 0) }
                    },
                uid,
                OperationType.LIST,
                path
            )
        )
    }

    suspend fun createPublicGroup(
        creator: UserProfile,
        name: String,
        description: String,
        topic: String
    ): Result<PublicGroup> {
        return try {
            val uid = requireUserId()
            val cleanName = name.trim()
            val cleanDesc = description.trim()
            val cleanTopic = topic.trim().ifBlank { "عام" }
            require(cleanName.length in 2..60) { "اسم المجموعة يجب أن يكون بين حرفين و60 حرفاً" }
            require(cleanDesc.length <= 200) { "وصف المجموعة طويل جداً (الحد الأقصى 200 حرف)" }

            val groupRef = db.collection("public_groups").document()
            val payload = mapOf(
                "name" to cleanName,
                "description" to cleanDesc,
                "topic" to cleanTopic.take(40),
                "creatorId" to uid,
                "creatorName" to creator.displayName.take(50).ifBlank { "عضو" },
                "creatorHandle" to creator.handle.take(35).ifBlank { "@user" },
                "visibility" to "PUBLIC",
                "memberIds" to listOf(uid),
                "memberCount" to 1L,
                "lastMessageText" to "",
                "lastMessageSenderName" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            withTimeout(12_000L) { groupRef.set(payload).await() }
            Result.success(
                PublicGroup(
                    id = groupRef.id,
                    name = cleanName,
                    description = cleanDesc,
                    topic = cleanTopic,
                    creatorId = uid,
                    creatorName = creator.displayName,
                    creatorHandle = creator.handle,
                    memberIds = listOf(uid),
                    memberCount = 1L
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "public_groups")
            Result.failure(e)
        }
    }

    suspend fun joinPublicGroup(group: PublicGroup): Result<Unit> {
        return try {
            val uid = requireUserId()
            if (group.memberIds.contains(uid)) return Result.success(Unit)
            val newMembers = (group.memberIds + uid).distinct()
            withTimeout(12_000L) {
                db.collection("public_groups").document(group.id).update(
                    mapOf(
                        "memberIds" to newMembers,
                        "memberCount" to newMembers.size.toLong(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "public_groups/${group.id}")
            Result.failure(e)
        }
    }

    suspend fun leavePublicGroup(group: PublicGroup): Result<Unit> {
        return try {
            val uid = requireUserId()
            if (!group.memberIds.contains(uid)) return Result.success(Unit)
            val newMembers = group.memberIds.filterNot { it == uid }
            withTimeout(12_000L) {
                db.collection("public_groups").document(group.id).update(
                    mapOf(
                        "memberIds" to newMembers,
                        "memberCount" to newMembers.size.toLong(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "public_groups/${group.id}")
            Result.failure(e)
        }
    }

    suspend fun sendPublicGroupMessage(
        group: PublicGroup,
        me: UserProfile,
        text: String,
        sharedPost: BookPost? = null
    ): Result<PublicGroupMessage> {
        return try {
            val uid = requireUserId()
            val cleanText = text.trim()
            require(cleanText.isNotEmpty() || sharedPost != null) { "اكتب رسالة أو اختر كتاباً للمشاركة" }
            require(cleanText.length <= 1000) { "الرسالة طويلة جداً (الحد الأقصى 1000 حرف)" }

            val groupRef = db.collection("public_groups").document(group.id)
            val msgRef = groupRef.collection("messages").document()
            val preview = when {
                sharedPost != null && cleanText.isNotEmpty() -> "📚 ${sharedPost.title}: $cleanText"
                sharedPost != null -> "📚 شارك كتاب: ${sharedPost.title}"
                else -> cleanText
            }.take(1000)

            val expiresAtDate = java.util.Date(System.currentTimeMillis() + RELAY_GROUP_TTL_MS)
            val msgPayload = mutableMapOf<String, Any>(
                "groupId" to group.id,
                "senderId" to uid,
                "senderName" to me.displayName.take(50).ifBlank { "عضو" },
                "senderHandle" to me.handle.take(35).ifBlank { "@user" },
                "text" to cleanText,
                "createdAt" to FieldValue.serverTimestamp(),
                "expiresAt" to Timestamp(expiresAtDate)
            )
            if (sharedPost != null) {
                msgPayload["sharedPostId"] = sharedPost.id
                msgPayload["sharedPostTitle"] = sharedPost.title.take(120)
                msgPayload["sharedPostAuthor"] = sharedPost.bookAuthor.take(80)
                msgPayload["sharedPostAttachmentType"] = sharedPost.attachmentType
            }

            val batch = db.batch()
            batch.set(msgRef, msgPayload)
            batch.update(
                groupRef,
                mapOf(
                    "lastMessageText" to preview,
                    "lastMessageSenderName" to me.displayName.take(50),
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            withTimeout(12_000L) { batch.commit().await() }
            Result.success(
                PublicGroupMessage(
                    id = msgRef.id,
                    groupId = group.id,
                    senderId = uid,
                    senderName = me.displayName.take(50).ifBlank { "عضو" },
                    senderHandle = me.handle.take(35).ifBlank { "@user" },
                    text = cleanText,
                    sharedPostId = sharedPost?.id,
                    sharedPostTitle = sharedPost?.title?.take(120),
                    sharedPostAuthor = sharedPost?.bookAuthor?.take(80),
                    sharedPostAttachmentType = sharedPost?.attachmentType,
                    createdAt = Timestamp.now()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "public_groups/${group.id}/messages")
            Result.failure(e)
        }
    }

    suspend fun deletePublicGroupRelayMessage(groupId: String, messageId: String): Result<Unit> {
        return try {
            requireUserId()
            db.collection("public_groups").document(groupId)
                .collection("messages").document(messageId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.failure(IllegalStateException("تعذر حذف الرسالة القديمة من الوسيط"))
        }
    }

    suspend fun deletePublicGroup(groupId: String): Result<Unit> {
        return try {
            requireUserId()
            withTimeout(12_000L) {
                db.collection("public_groups").document(groupId).delete().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "public_groups/$groupId")
            Result.failure(e)
        }
    }

    companion object {
        // 7-day temporary relay retention for public group messages (older copies remain locally on devices)
        const val RELAY_GROUP_TTL_MS = 7L * 24L * 60L * 60L * 1000L
        const val RELAY_GROUP_MAX_KEEP = 50
    }
}

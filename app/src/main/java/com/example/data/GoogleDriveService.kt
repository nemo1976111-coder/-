package com.example.data

import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

data class DriveDownloadResult(
    val file: File,
    val fileName: String?,
    val fileSizeBytes: Long
)

data class DriveProbeResult(
    val fileId: String,
    val fileName: String?,
    val fileSizeBytes: Long?,
    val isDjvu: Boolean?,
    val coverPreviewBase64: String? = null
)

object GoogleDriveService {
    private const val IO_BUFFER_SIZE = 512 * 1024
    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val FILE_PATH_REGEX = Regex(
        """https?://(?:drive|docs)\.google\.com/(?:u/\d+/)?(?:file/)?d/([a-zA-Z0-9_-]{5,150})(?:[/?#]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val ID_QUERY_REGEX = Regex(
        """https?://(?:drive|docs|drive\.usercontent)\.google\.com/[^?\s]*\?(?:[^#\s]*&)?(?:id|srcid)=([a-zA-Z0-9_-]{5,150})(?:&|#|$)""",
        RegexOption.IGNORE_CASE
    )
    private val ENCODED_ID_REGEX = Regex(
        """https?://(?:drive|docs)\.google\.com/[^\s]*(?:id%3D|srcid%3D|%2Fd%2F)([a-zA-Z0-9_-]{5,150})""",
        RegexOption.IGNORE_CASE
    )
    private val VALID_ID_REGEX = Regex("""^[a-zA-Z0-9_-]{5,150}$""")

    private val sessionCookieJar = object : CookieJar {
        private val store = ConcurrentHashMap<String, List<Cookie>>()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val hostKey = url.host.lowercase()
            val merged = (store[hostKey].orEmpty() + cookies)
                .associateBy { "${it.name}|${it.path}" }
                .values
                .filter { it.expiresAt > System.currentTimeMillis() }
            store[hostKey] = merged
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val host = url.host.lowercase()
            val now = System.currentTimeMillis()
            val matching = mutableListOf<Cookie>()
            store.forEach { (storedHost, cookies) ->
                if (host == storedHost || host.endsWith(".$storedHost") ||
                    (storedHost.endsWith(".google.com") && host.endsWith(".google.com"))
                ) {
                    matching += cookies.filter { it.expiresAt > now }
                }
            }
            return matching.distinctBy { it.name }
        }
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(sessionCookieJar)
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun isDriveFolderUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val lower = rawUrl.trim().lowercase()
        return lower.contains("/folders/") || lower.contains("folderview")
    }

    fun isFolderUrl(rawUrl: String?): Boolean = isDriveFolderUrl(rawUrl)

    fun isGoogleDriveUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val lower = rawUrl.trim().lowercase()
        return lower.contains("drive.google.com") ||
            lower.contains("drive.usercontent.google.com") ||
            lower.contains("docs.google.com")
    }

    fun toCanonicalDriveUrl(driveFileId: String): String {
        return "https://drive.google.com/file/d/$driveFileId/view"
    }

    fun normalizeExternalBookUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.contains("dropbox.com", ignoreCase = true)) {
            return when {
                trimmed.contains("dl=0", ignoreCase = true) -> trimmed.replace("dl=0", "dl=1", ignoreCase = true)
                trimmed.contains("dl=1", ignoreCase = true) -> trimmed
                trimmed.contains("?") -> "$trimmed&dl=1"
                else -> "$trimmed?dl=1"
            }
        }
        return trimmed
    }

    fun extractDriveFileId(rawUrl: String?): String? {
        if (rawUrl.isNullOrBlank()) return null
        val trimmed = rawUrl.trim()
        if (isDriveFolderUrl(trimmed)) return null

        val fromPath = FILE_PATH_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        if (fromPath != null && VALID_ID_REGEX.matches(fromPath)) return fromPath

        val fromQuery = ID_QUERY_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        if (fromQuery != null && VALID_ID_REGEX.matches(fromQuery)) return fromQuery

        val fromEncoded = ENCODED_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)
        if (fromEncoded != null && VALID_ID_REGEX.matches(fromEncoded)) return fromEncoded

        return null
    }

    suspend fun probeDriveFileInfo(driveFileId: String): Result<DriveProbeResult> = withContext(Dispatchers.IO) {
        val probeUrls = listOf(
            "https://drive.usercontent.google.com/download?id=$driveFileId&export=download&confirm=t",
            "https://drive.google.com/uc?export=download&id=$driveFileId&confirm=t",
            "https://drive.google.com/uc?export=download&id=$driveFileId"
        )

        var lastError: Exception? = null
        for (url in probeUrls) {
            try {
                val result = probeUrlOnce(driveFileId, url, remainingHtmlRetries = 2)
                if (result != null) {
                    val coverB64 = fetchDriveThumbnailBase64(driveFileId)
                    return@withContext Result.success(result.copy(coverPreviewBase64 = coverB64))
                }
            } catch (e: SocketTimeoutException) {
                lastError = IllegalStateException("انتهت مهلة الاتصال أثناء فحص رابط Google Drive")
            } catch (e: Exception) {
                lastError = e
            }
        }
        Result.failure(lastError ?: IllegalStateException("تعذر التحقق من رابط Google Drive"))
    }

    private fun probeUrlOnce(
        driveFileId: String,
        url: String,
        remainingHtmlRetries: Int
    ): DriveProbeResult? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "*/*")
            .header("Range", "bytes=0-65535")
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) {
                val msg = when (resp.code) {
                    401, 403 -> "الملف مقفول أو خاص في Google Drive — فعّل خيار «أي شخص لديه الرابط»"
                    404 -> "الملف غير موجود أو تم حذفه من Google Drive (404)"
                    429 -> "تم تجاوز حد التنزيل المؤقت من Google Drive، جرّب بعد قليل"
                    else -> "تعذر فحص ملف Google Drive (رمز ${resp.code})"
                }
                throw IllegalStateException(msg)
            }

            val contentType = resp.header("Content-Type").orEmpty().lowercase()
            if (contentType.contains("text/html")) {
                val html = resp.body?.string().orEmpty()
                classifyHtmlAccessProblem(html)?.let { problem ->
                    throw IllegalStateException(problem)
                }
                val (metaName, metaSize) = parseHtmlConfirmMetadata(html)
                if (remainingHtmlRetries > 0) {
                    val confirmUrl = extractVirusScanConfirmUrl(html)
                    if (confirmUrl != null) {
                        val confirmed = runCatching {
                            probeUrlOnce(driveFileId, confirmUrl, remainingHtmlRetries - 1)
                        }.getOrNull()
                        if (confirmed != null) {
                            return confirmed.copy(
                                fileName = confirmed.fileName ?: metaName,
                                fileSizeBytes = confirmed.fileSizeBytes ?: metaSize,
                                isDjvu = confirmed.isDjvu ?: inferIsDjvuFromFileName(metaName)
                            )
                        }
                    }
                }
                if (metaName != null || metaSize != null) {
                    return DriveProbeResult(
                        fileId = driveFileId,
                        fileName = metaName,
                        fileSizeBytes = metaSize,
                        isDjvu = inferIsDjvuFromFileName(metaName)
                    )
                }
                return null
            }

            val fileName = parseContentDispositionFileName(resp.header("Content-Disposition"))
            val totalSize = parseTotalSizeFromContentRange(resp.header("Content-Range"))
                ?: resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }

            val bodyBytes = ByteArray(4096)
            var readCount = 0
            resp.body?.byteStream()?.use { stream ->
                while (readCount < bodyBytes.size) {
                    val n = stream.read(bodyBytes, readCount, bodyBytes.size - readCount)
                    if (n <= 0) break
                    readCount += n
                }
            }

            val isDjvuHeader = MediaUtils.isDjvuHeader(bodyBytes, readCount)
            val isPdfHeader = MediaUtils.isPdfHeader(bodyBytes, readCount)
            val inferredFormat = when {
                isDjvuHeader -> true
                isPdfHeader -> false
                else -> inferIsDjvuFromFileName(fileName)
            }
            if (!isDjvuHeader && !isPdfHeader && inferredFormat == null) {
                return null
            }

            return DriveProbeResult(
                fileId = driveFileId,
                fileName = fileName,
                fileSizeBytes = totalSize,
                isDjvu = inferredFormat
            )
        }
    }

    private fun fetchDriveThumbnailBase64(driveFileId: String): String? {
        return try {
            val thumbReq = Request.Builder()
                .url("https://drive.google.com/thumbnail?id=$driveFileId&sz=w800")
                .header("User-Agent", BROWSER_USER_AGENT)
                .get()
                .build()
            client.newCall(thumbReq).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (!ct.startsWith("image/")) return null
                val bytes = resp.body?.bytes() ?: return null
                if (bytes.size < 128 || bytes.size > 4 * 1024 * 1024) return null
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                try {
                    MediaUtils.encodeBitmapToCoverBase64(bmp)
                } finally {
                    bmp.recycle()
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun inferIsDjvuFromFileName(fileName: String?): Boolean? {
        val lower = fileName?.trim()?.lowercase() ?: return null
        return when {
            lower.endsWith(".djvu") || lower.endsWith(".djv") -> true
            lower.endsWith(".pdf") -> false
            else -> null
        }
    }

    suspend fun downloadPublicDrivePdf(
        driveFileId: String,
        destFile: File,
        onProgress: (Float?) -> Unit = {}
    ): Result<File> =
        downloadPublicDriveBook(driveFileId, destFile, onProgress).map { it.file }

    suspend fun downloadPublicDriveBook(
        driveFileId: String,
        destFile: File,
        onProgress: (Float?) -> Unit = {}
    ): Result<DriveDownloadResult> = withContext(Dispatchers.IO) {
        val attempts = listOf(
            "https://drive.usercontent.google.com/download?id=$driveFileId&export=download&confirm=t",
            "https://drive.usercontent.google.com/download?id=$driveFileId&export=download&authuser=0&confirm=t",
            "https://drive.google.com/uc?export=download&id=$driveFileId&confirm=t",
            "https://drive.google.com/uc?export=download&id=$driveFileId"
        )

        var lastError: Exception? = null
        for (url in attempts) {
            try {
                val downloaded = executeDownload(url, destFile, onProgress)
                if (downloaded != null) {
                    return@withContext Result.success(downloaded)
                }
                destFile.delete()
                lastError = IllegalStateException("الملف المحمّل من Google Drive ليس بصيغة PDF أو DjVu صالحة")
            } catch (e: SocketTimeoutException) {
                destFile.delete()
                lastError = IllegalStateException("انتهت مهلة الاتصال أثناء تنزيل الملف من Google Drive")
            } catch (e: Exception) {
                destFile.delete()
                lastError = e
            }
        }
        Result.failure(lastError ?: IllegalStateException("تعذر تنزيل الكتاب من Google Drive"))
    }

    suspend fun downloadDirectBookUrl(
        rawUrl: String,
        destFile: File,
        onProgress: (Float?) -> Unit = {}
    ): Result<DriveDownloadResult> = withContext(Dispatchers.IO) {
        val driveId = extractDriveFileId(rawUrl)
        if (driveId != null) {
            return@withContext downloadPublicDriveBook(driveId, destFile, onProgress)
        }
        val normalized = normalizeExternalBookUrl(rawUrl)
        try {
            val downloaded = executeDownload(normalized, destFile, onProgress)
            if (downloaded != null) {
                Result.success(downloaded)
            } else {
                destFile.delete()
                Result.failure(IllegalStateException("الرابط لا يشير إلى ملف PDF أو DjVu مباشر صالح"))
            }
        } catch (e: Exception) {
            destFile.delete()
            Result.failure(e)
        }
    }

    suspend fun probeDriveVideoInfo(driveFileId: String): Result<DriveProbeResult> = withContext(Dispatchers.IO) {
        val probeUrls = listOf(
            "https://drive.usercontent.google.com/download?id=$driveFileId&export=download&confirm=t",
            "https://drive.google.com/uc?export=download&id=$driveFileId&confirm=t",
            "https://drive.google.com/uc?export=download&id=$driveFileId"
        )
        var lastError: Exception? = null
        for (url in probeUrls) {
            try {
                val result = probeVideoUrlOnce(driveFileId, url, remainingHtmlRetries = 2)
                if (result != null) {
                    val coverB64 = fetchDriveThumbnailBase64(driveFileId)
                    return@withContext Result.success(result.copy(coverPreviewBase64 = coverB64))
                }
            } catch (e: SocketTimeoutException) {
                lastError = IllegalStateException("انتهت مهلة الاتصال أثناء فحص رابط Google Drive")
            } catch (e: Exception) {
                lastError = e
            }
        }
        Result.failure(lastError ?: IllegalStateException("تعذر التحقق من رابط فيديو Google Drive"))
    }

    private fun probeVideoUrlOnce(
        driveFileId: String,
        url: String,
        remainingHtmlRetries: Int
    ): DriveProbeResult? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "*/*")
            .header("Range", "bytes=0-65535")
            .get()
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) {
                val msg = when (resp.code) {
                    401, 403 -> "الفيديو مقفول أو خاص في Google Drive — فعّل خيار «أي شخص لديه الرابط»"
                    404 -> "الفيديو غير موجود أو تم حذفه من Google Drive (404)"
                    429 -> "تم تجاوز حد التنزيل المؤقت من Google Drive، جرّب بعد قليل"
                    else -> "تعذر فحص فيديو Google Drive (رمز ${resp.code})"
                }
                throw IllegalStateException(msg)
            }

            val contentType = resp.header("Content-Type").orEmpty().lowercase()
            if (contentType.contains("text/html")) {
                val html = resp.body?.string().orEmpty()
                classifyHtmlAccessProblem(html)?.let { problem ->
                    throw IllegalStateException(problem)
                }
                val (metaName, metaSize) = parseHtmlConfirmMetadata(html)
                if (remainingHtmlRetries > 0) {
                    val confirmUrl = extractVirusScanConfirmUrl(html)
                    if (confirmUrl != null) {
                        val confirmed = runCatching {
                            probeVideoUrlOnce(driveFileId, confirmUrl, remainingHtmlRetries - 1)
                        }.getOrNull()
                        if (confirmed != null) {
                            return confirmed.copy(
                                fileName = confirmed.fileName ?: metaName,
                                fileSizeBytes = confirmed.fileSizeBytes ?: metaSize
                            )
                        }
                    }
                }
                if (metaName != null || metaSize != null) {
                    return DriveProbeResult(
                        fileId = driveFileId,
                        fileName = metaName,
                        fileSizeBytes = metaSize,
                        isDjvu = null
                    )
                }
                return null
            }

            val fileName = parseContentDispositionFileName(resp.header("Content-Disposition"))
            val totalSize = parseTotalSizeFromContentRange(resp.header("Content-Range"))
                ?: resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }

            val bodyBytes = ByteArray(4096)
            var readCount = 0
            resp.body?.byteStream()?.use { stream ->
                while (readCount < bodyBytes.size) {
                    val n = stream.read(bodyBytes, readCount, bodyBytes.size - readCount)
                    if (n <= 0) break
                    readCount += n
                }
            }

            val isVideo = MediaUtils.looksLikeVideoBytes(bodyBytes, readCount) || contentType.startsWith("video/")
            if (!isVideo && fileName.isNullOrBlank()) return null

            return DriveProbeResult(
                fileId = driveFileId,
                fileName = fileName,
                fileSizeBytes = totalSize,
                isDjvu = null
            )
        }
    }

    suspend fun downloadPublicDriveVideo(
        driveFileId: String,
        destFile: File,
        onProgress: (Float?) -> Unit = {}
    ): Result<DriveDownloadResult> = withContext(Dispatchers.IO) {
        val attempts = listOf(
            "https://drive.usercontent.google.com/download?id=$driveFileId&export=download&confirm=t",
            "https://drive.usercontent.google.com/download?id=$driveFileId&export=download&authuser=0&confirm=t",
            "https://drive.google.com/uc?export=download&id=$driveFileId&confirm=t",
            "https://drive.google.com/uc?export=download&id=$driveFileId"
        )
        var lastError: Exception? = null
        for (url in attempts) {
            try {
                val downloaded = executeDownload(url, destFile, onProgress, acceptVideo = true)
                if (downloaded != null) {
                    return@withContext Result.success(downloaded)
                }
                destFile.delete()
                lastError = IllegalStateException("الملف المحمّل من Google Drive ليس بصيغة فيديو صالحة")
            } catch (e: SocketTimeoutException) {
                destFile.delete()
                lastError = IllegalStateException("انتهت مهلة الاتصال أثناء تنزيل الفيديو من Google Drive")
            } catch (e: Exception) {
                destFile.delete()
                lastError = e
            }
        }
        Result.failure(lastError ?: IllegalStateException("تعذر تنزيل الفيديو من Google Drive"))
    }

    suspend fun downloadDirectVideoUrl(
        rawUrl: String,
        destFile: File,
        onProgress: (Float?) -> Unit = {}
    ): Result<DriveDownloadResult> = withContext(Dispatchers.IO) {
        val driveId = extractDriveFileId(rawUrl)
        if (driveId != null) {
            return@withContext downloadPublicDriveVideo(driveId, destFile, onProgress)
        }
        val normalized = normalizeExternalBookUrl(rawUrl)
        try {
            val downloaded = executeDownload(normalized, destFile, onProgress, acceptVideo = true)
            if (downloaded != null) {
                Result.success(downloaded)
            } else {
                destFile.delete()
                Result.failure(IllegalStateException("الرابط لا يشير إلى ملف فيديو مباشر صالح"))
            }
        } catch (e: Exception) {
            destFile.delete()
            Result.failure(e)
        }
    }

    private fun executeDownload(
        url: String,
        destFile: File,
        onProgress: (Float?) -> Unit,
        remainingHtmlRetries: Int = 2,
        acceptVideo: Boolean = false
    ): DriveDownloadResult? {
        destFile.delete()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_USER_AGENT)
            .header("Accept", "*/*")
            .get()
            .build()

        var parsedFileName: String? = null
        var responseContentType: String? = null
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                val msg = when (resp.code) {
                    401, 403 -> "الملف مقفول أو خاص في Google Drive — فعّل خيار «أي شخص لديه الرابط»"
                    404 -> "الملف غير موجود أو تم حذفه من Google Drive (404)"
                    429 -> "تم تجاوز حد التنزيل المؤقت من Google Drive، جرّب بعد قليل"
                    else -> "تعذر تنزيل الكتاب من Google Drive (رمز ${resp.code})"
                }
                throw IllegalStateException(msg)
            }

            val contentType = resp.header("Content-Type").orEmpty().lowercase()
            responseContentType = contentType
            if (contentType.contains("text/html")) {
                val html = resp.body?.string().orEmpty()
                if (remainingHtmlRetries > 0) {
                    val confirmUrl = extractVirusScanConfirmUrl(html)
                    if (confirmUrl != null) {
                        return executeDownload(confirmUrl, destFile, onProgress, remainingHtmlRetries - 1, acceptVideo)
                    }
                }
                throw IllegalStateException(classifyDriveHtmlError(html))
            }

            parsedFileName = parseContentDispositionFileName(resp.header("Content-Disposition"))
            val body = resp.body ?: throw IllegalStateException("استجابة فارغة من الخادم")
            val totalLen = body.contentLength()
            var downloaded = 0L
            body.byteStream().use { input ->
                BufferedOutputStream(FileOutputStream(destFile), IO_BUFFER_SIZE).use { output ->
                    val buf = ByteArray(IO_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        output.write(buf, 0, read)
                        downloaded += read
                        if (totalLen > 0L) {
                            onProgress((downloaded.toFloat() / totalLen.toFloat()).coerceIn(0f, 1f))
                        } else {
                            onProgress(null)
                        }
                    }
                    output.flush()
                }
            }
        }

        val valid = if (acceptVideo) {
            MediaUtils.isVideoFile(destFile, responseContentType, parsedFileName)
        } else {
            looksLikeBookDocument(destFile)
        }
        if (!valid) {
            return null
        }

        return DriveDownloadResult(
            file = destFile,
            fileName = parsedFileName,
            fileSizeBytes = destFile.length()
        )
    }

    internal fun classifyHtmlAccessProblem(html: String): String? {
        val lower = html.lowercase()
        return when {
            lower.contains("too many users have viewed") || lower.contains("quota exceeded") ->
                "تجاوز الملف حد التنزيل المؤقت من Google Drive، جرّب لاحقاً أو انسخ نسخة إلى Drive آخر"
            lower.contains("sorry, the file you have requested does not exist") ||
                lower.contains("error 404") ||
                lower.contains(">404<") ->
                "الملف غير موجود أو تم حذفه من Google Drive"
            lower.contains("accounts.google.com") ||
                lower.contains("servicelogin") ||
                lower.contains("you need access") ||
                lower.contains("request access") ->
                "الملف مقفول أو خاص في Google Drive — تأكد من تفعيل مشاركة «أي شخص لديه الرابط»"
            else -> null
        }
    }

    internal fun classifyDriveHtmlError(html: String): String {
        return classifyHtmlAccessProblem(html)
            ?: "تأكد من تفعيل مشاركة «أي شخص لديه الرابط» لملف Google Drive أو أن الرابط لملف PDF/DjVu مباشر"
    }

    internal fun parseTotalSizeFromContentRange(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val slashPart = header.substringAfter('/', "").trim()
        return slashPart.toLongOrNull()?.takeIf { it > 0L }
    }

    internal fun parseHtmlConfirmMetadata(html: String): Pair<String?, Long?> {
        val nameSizeMatch = Regex(
            """class\s*=\s*["']uc-name-size["'][^>]*>\s*<a[^>]*>([^<]+)</a>\s*\(([^)]+)\)""",
            RegexOption.IGNORE_CASE
        ).find(html)

        val rawName = nameSizeMatch?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
            ?: Regex("""<span\s+class\s*=\s*["']uc-name-size["'][^>]*>\s*<a[^>]*>([^<]+)</a>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }

        val rawSizeStr = nameSizeMatch?.groupValues?.getOrNull(2)?.trim()
        val parsedSize = parseHumanReadableSizeBytes(rawSizeStr)
        return rawName to parsedSize
    }

    private fun parseHumanReadableSizeBytes(rawSize: String?): Long? {
        if (rawSize.isNullOrBlank()) return null
        val match = Regex("""([0-9]+(?:\.[0-9]+)?)\s*(KB|MB|GB|TB|K|M|G|T|B)""", RegexOption.IGNORE_CASE)
            .find(rawSize.trim()) ?: return null
        val num = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = match.groupValues[2].uppercase()
        val multiplier = when (unit) {
            "B" -> 1.0
            "K", "KB" -> 1024.0
            "M", "MB" -> 1024.0 * 1024.0
            "G", "GB" -> 1024.0 * 1024.0 * 1024.0
            "T", "TB" -> 1024.0 * 1024.0 * 1024.0 * 1024.0
            else -> return null
        }
        return (num * multiplier).roundToLong().takeIf { it > 0L }
    }

    internal fun parseContentDispositionFileName(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8Match = Regex("""filename\*\s*=\s*(?:UTF-8''|utf-8'')([^;]+)""")
            .find(header)?.groupValues?.getOrNull(1)?.trim()?.trim('"')
        if (!utf8Match.isNullOrBlank()) {
            return runCatching { URLDecoder.decode(utf8Match, "UTF-8") }.getOrDefault(utf8Match)
        }
        val plainMatch = Regex("""filename\s*=\s*"([^"]+)"""")
            .find(header)?.groupValues?.getOrNull(1)?.trim()
            ?: Regex("""filename\s*=\s*([^;\s]+)""")
                .find(header)?.groupValues?.getOrNull(1)?.trim()
        return plainMatch?.takeIf { it.isNotBlank() }
    }

    internal fun extractVirusScanConfirmUrl(html: String): String? {
        val actionMatch = Regex("""action\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)
            ?.replace("&amp;", "&")

        if (actionMatch != null && (actionMatch.startsWith("https://drive") || actionMatch.startsWith("/"))) {
            val baseAction = if (actionMatch.startsWith("/")) "https://drive.google.com$actionMatch" else actionMatch
            val params = linkedMapOf<String, String>()
            val inputTags = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html)
            for (tagMatch in inputTags) {
                val tag = tagMatch.value
                if (!tag.contains("hidden", ignoreCase = true) && !tag.contains("name=", ignoreCase = true)) continue
                val name = Regex("""name\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .find(tag)?.groupValues?.getOrNull(1) ?: continue
                val value = Regex("""value\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
                    .find(tag)?.groupValues?.getOrNull(1).orEmpty()
                params[name] = value
            }
            if (params.isNotEmpty()) {
                val sep = if (baseAction.contains("?")) "&" else "?"
                val query = params.entries.joinToString("&") { (k, v) -> "$k=$v" }
                return "$baseAction$sep$query"
            }
        }

        val linkMatch = Regex("""id\s*=\s*["']uc-download-link["'][^>]*href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)
            ?.replace("&amp;", "&")
        if (!linkMatch.isNullOrBlank()) {
            return if (linkMatch.startsWith("/")) "https://drive.google.com$linkMatch" else linkMatch
        }

        val confirmToken = Regex("""confirm=([0-9A-Za-z_-]+)""").find(html)?.groupValues?.getOrNull(1)
        val idToken = Regex("""(?:[?&]id=|name=["']id["']\s+value=["'])([a-zA-Z0-9_-]{5,150})""")
            .find(html)?.groupValues?.getOrNull(1)
        if (confirmToken != null && idToken != null) {
            return "https://drive.usercontent.google.com/download?id=$idToken&export=download&confirm=$confirmToken"
        }

        return null
    }

    fun looksLikeBookHeaderBytes(header: ByteArray, length: Int = header.size): Boolean {
        if (length < 5) return false
        val text = String(header, 0, length.coerceAtMost(header.size), Charsets.US_ASCII)
        return text.startsWith("AT&TFORM") || text.contains("%PDF-")
    }

    private fun looksLikeBookDocument(file: File): Boolean {
        if (!file.exists() || file.length() < 8) return false
        FileInputStream(file).use { fis ->
            val header = ByteArray(1024)
            val n = fis.read(header)
            return looksLikeBookHeaderBytes(header, n)
        }
    }
}

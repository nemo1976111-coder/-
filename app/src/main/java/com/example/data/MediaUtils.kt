package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Base64
import com.t8rin.djvu_coder.DJVUDecoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class BookFormat {
    DJVU,
    PDF,
    UNKNOWN
}

data class DjvuInspectInfo(
    val pageCount: Int,
    val fileSizeBytes: Long,
    val isBundledMultiPage: Boolean = false,
    val hasSharedDict: Boolean = false,
    val hasThumbnails: Boolean = false,
    val hasJb2Layer: Boolean = false,
    val hasIw44Layer: Boolean = false,
    val hasTextLayer: Boolean = false
) {
    val avgKbPerPage: Int
        get() = if (pageCount <= 0) 0 else ((fileSizeBytes / 1024L) / pageCount).toInt().coerceAtLeast(1)
}

enum class DjvuRenderTier(val dpi: Int, val maxDimPx: Int, val minDimPx: Int = 0) {
    FAST_PREVIEW(110, 1000, 0),
    BOOSTED_200(200, 1600, 1440)
}

data class ProcessedPdf(
    val fileName: String,
    val pageCount: Int,
    val previewBase64: String,
    val chunkCount: Int,
    val tempFile: File,
    val fileSizeBytes: Long,
    val djvuInfo: DjvuInspectInfo? = null,
    val format: BookFormat = if (djvuInfo != null) BookFormat.DJVU else BookFormat.PDF
)

data class ProcessedVideo(
    val fileName: String,
    val durationSeconds: Long,
    val thumbnailBase64: String,
    val chunkCount: Int,
    val tempFile: File,
    val fileSizeBytes: Long
)

object MediaUtils {
    private const val MAX_IMAGE_DIM = 960
    private const val MAX_PREVIEW_BASE64_LEN = 400_000
    const val MAX_PDF_BYTES = 150L * 1024L * 1024L // 150 MB streaming upload ceiling
    const val RAW_CHUNK_BYTES = 555_000 // Divisible by 3 -> 740,000 Base64 chars (<= 750,000 Firestore rule limit)
    private const val MAX_CHUNKS = 319
    private const val IO_BUFFER_BYTES = 512 * 1024

    suspend fun encodeImageUriToBase64(context: Context, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val resolver = context.contentResolver
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                } ?: return@withContext Result.failure(IllegalArgumentException("تعذر قراءة الصورة المختارة"))

                val maxSide = max(bounds.outWidth, bounds.outHeight)
                var sampleSize = 1
                while (maxSide / sampleSize > MAX_IMAGE_DIM * 2) {
                    sampleSize *= 2
                }

                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val decoded = resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                } ?: return@withContext Result.failure(IllegalArgumentException("تعذر فك تشفير الصورة"))

                var bitmap = scaleBitmapIfNeeded(decoded, MAX_IMAGE_DIM)
                if (bitmap !== decoded) decoded.recycle()

                var quality = 78
                var base64 = compressToBase64(bitmap, quality)
                while (base64.length > MAX_PREVIEW_BASE64_LEN && quality > 35) {
                    quality -= 12
                    base64 = compressToBase64(bitmap, quality)
                }
                if (base64.length > MAX_PREVIEW_BASE64_LEN) {
                    val smaller = scaleBitmapIfNeeded(bitmap, 640)
                    if (smaller !== bitmap) bitmap.recycle()
                    bitmap = smaller
                    base64 = compressToBase64(bitmap, 55)
                }
                bitmap.recycle()
                if (base64.length > MAX_PREVIEW_BASE64_LEN) {
                    Result.failure(IllegalArgumentException("حجم الصورة كبير جداً بعد الضغط"))
                } else {
                    Result.success(base64)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun isDjvuHeader(header: ByteArray, length: Int = header.size): Boolean {
        if (length < 16) return false
        val magic = String(header, 0, 8, Charsets.US_ASCII)
        return magic == "AT&TFORM"
    }

    fun isPdfHeader(header: ByteArray, length: Int = header.size): Boolean {
        if (length < 5) return false
        val probeLen = length.coerceAtMost(header.size).coerceAtMost(1024)
        val text = String(header, 0, probeLen, Charsets.US_ASCII)
        return text.contains("%PDF-")
    }

    fun isDjvuFile(file: File): Boolean {
        if (!file.exists() || file.length() < 16L) return false
        return try {
            FileInputStream(file).use { fis ->
                val header = ByteArray(16)
                val read = fis.read(header)
                isDjvuHeader(header, read)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun isPdfFile(file: File): Boolean {
        if (!file.exists() || file.length() < 5L) return false
        return try {
            FileInputStream(file).use { fis ->
                val header = ByteArray(1024)
                val read = fis.read(header)
                isPdfHeader(header, read)
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Inspects a DjVu EA-IFF85 container in O(pages) seeks without decompressing payloads,
     * extracting exact page count and DjVu layer capabilities (JB2, IW44, DJVI, THUM, TXTz).
     */
    fun inspectDjvuContainer(file: File): DjvuInspectInfo {
        val fileLen = if (file.exists()) file.length() else 0L
        if (fileLen < 16L) return DjvuInspectInfo(pageCount = 1, fileSizeBytes = fileLen)

        return try {
            RandomAccessFile(file, "r").use { raf ->
                val header = ByteArray(16)
                if (raf.read(header) < 16 || !isDjvuHeader(header, 16)) {
                    return DjvuInspectInfo(pageCount = 1, fileSizeBytes = fileLen)
                }

                val formType = String(header, 12, 4, Charsets.US_ASCII)
                var hasSharedDict = false
                var hasThumbnails = false
                var hasJb2Layer = false
                var hasIw44Layer = false
                var hasTextLayer = false
                val chunkHeader = ByteArray(8)
                val subTypeBuf = ByteArray(4)

                fun readUint32(buf: ByteArray, pos: Int): Long {
                    return ((buf[pos].toInt() and 0xFF).toLong() shl 24) or
                        ((buf[pos + 1].toInt() and 0xFF).toLong() shl 16) or
                        ((buf[pos + 2].toInt() and 0xFF).toLong() shl 8) or
                        (buf[pos + 3].toInt() and 0xFF).toLong()
                }

                fun scanPageSubChunks(startOffset: Long, endOffset: Long) {
                    var pos = startOffset
                    var steps = 0
                    while (pos + 8L <= endOffset && steps < 48) {
                        steps++
                        raf.seek(pos)
                        if (raf.read(chunkHeader) < 8) break
                        val subId = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                        val subSize = readUint32(chunkHeader, 4)
                        if (subSize < 0L) break
                        when (subId) {
                            "Sjbz", "Djbz" -> hasJb2Layer = true
                            "BG44", "FG44", "PM44", "BM44" -> hasIw44Layer = true
                            "TXTz", "TXTa" -> hasTextLayer = true
                        }
                        val nextPos = pos + 8L + subSize + (subSize and 1L)
                        if (nextPos <= pos) break
                        pos = nextPos
                    }
                }

                if (formType == "DJVU") {
                    scanPageSubChunks(16L, fileLen)
                    return DjvuInspectInfo(
                        pageCount = 1,
                        fileSizeBytes = fileLen,
                        isBundledMultiPage = false,
                        hasJb2Layer = hasJb2Layer,
                        hasIw44Layer = hasIw44Layer,
                        hasTextLayer = hasTextLayer
                    )
                }
                if (formType == "PM44" || formType == "BM44") {
                    return DjvuInspectInfo(
                        pageCount = 1,
                        fileSizeBytes = fileLen,
                        isBundledMultiPage = false,
                        hasIw44Layer = true
                    )
                }
                if (formType != "DJVM") {
                    return DjvuInspectInfo(pageCount = 1, fileSizeBytes = fileLen)
                }

                var offset = 16L
                var formDjvuCount = 0
                var dirmNFiles = 0

                while (offset + 8L <= fileLen) {
                    raf.seek(offset)
                    if (raf.read(chunkHeader) < 8) break
                    val chunkId = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                    val chunkSize = readUint32(chunkHeader, 4)
                    if (chunkSize < 0L) break

                    if (chunkId == "FORM" && chunkSize >= 4L && offset + 12L <= fileLen) {
                        if (raf.read(subTypeBuf) == 4) {
                            when (String(subTypeBuf, 0, 4, Charsets.US_ASCII)) {
                                "DJVU" -> {
                                    formDjvuCount++
                                    if (formDjvuCount == 1) {
                                        val endOfForm = min(fileLen, offset + 8L + chunkSize)
                                        scanPageSubChunks(offset + 12L, endOfForm)
                                    }
                                }
                                "DJVI" -> {
                                    hasSharedDict = true
                                    hasJb2Layer = true
                                }
                                "THUM" -> hasThumbnails = true
                            }
                        }
                    } else if (chunkId == "DIRM" && chunkSize >= 3L && offset + 11L <= fileLen) {
                        val dirmBuf = ByteArray(3)
                        if (raf.read(dirmBuf) == 3) {
                            dirmNFiles = ((dirmBuf[1].toInt() and 0xFF) shl 8) or
                                (dirmBuf[2].toInt() and 0xFF)
                        }
                    }

                    val paddedSize = chunkSize + (chunkSize and 1L)
                    val nextOffset = offset + 8L + paddedSize
                    if (nextOffset <= offset) break
                    offset = nextOffset
                }

                val pages = when {
                    formDjvuCount > 0 -> formDjvuCount
                    dirmNFiles > 0 -> dirmNFiles
                    else -> 1
                }
                DjvuInspectInfo(
                    pageCount = pages,
                    fileSizeBytes = fileLen,
                    isBundledMultiPage = true,
                    hasSharedDict = hasSharedDict,
                    hasThumbnails = hasThumbnails,
                    hasJb2Layer = hasJb2Layer,
                    hasIw44Layer = hasIw44Layer,
                    hasTextLayer = hasTextLayer
                )
            }
        } catch (_: Exception) {
            DjvuInspectInfo(pageCount = 1, fileSizeBytes = fileLen)
        }
    }

    fun countDjvuPages(file: File): Int = inspectDjvuContainer(file).pageCount

    suspend fun processDjvuUri(
        context: Context,
        uri: Uri,
        enforceCloudLimit: Boolean = true
    ): Result<ProcessedPdf> = processDocumentUri(context, uri, enforceCloudLimit)

    suspend fun processDocumentUri(
        context: Context,
        uri: Uri,
        enforceCloudLimit: Boolean = true
    ): Result<ProcessedPdf> =
        withContext(Dispatchers.IO) {
            val rawTempFile = File(context.cacheDir, "upload_${System.currentTimeMillis()}.tmp")
            var finalTempFile: File? = null
            try {
                val resolver = context.contentResolver
                val rawDisplayName = queryFileName(context, uri)

                var totalBytes = 0L
                resolver.openInputStream(uri)?.use { rawInput ->
                    BufferedInputStream(rawInput, IO_BUFFER_BYTES).use { input ->
                        BufferedOutputStream(FileOutputStream(rawTempFile), IO_BUFFER_BYTES).use { output ->
                            val buffer = ByteArray(IO_BUFFER_BYTES)
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                totalBytes += read
                                if (enforceCloudLimit && totalBytes > MAX_PDF_BYTES) {
                                    rawTempFile.delete()
                                    return@withContext Result.failure(
                                        IllegalArgumentException(
                                            "حجم الملف يتجاوز حد الرفع المباشر (150 ميجابايت). اختر \"رابط Google Drive (بلا حدود)\"."
                                        )
                                    )
                                }
                                output.write(buffer, 0, read)
                            }
                            output.flush()
                        }
                    }
                } ?: run {
                    rawTempFile.delete()
                    return@withContext Result.failure(IllegalArgumentException("تعذر قراءة الملف المختار"))
                }

                if (totalBytes <= 0L) {
                    rawTempFile.delete()
                    return@withContext Result.failure(IllegalArgumentException("الملف المختار فارغ"))
                }

                val isDjvu = isDjvuFile(rawTempFile)
                val isPdf = !isDjvu && isPdfFile(rawTempFile)
                if (!isDjvu && !isPdf) {
                    rawTempFile.delete()
                    return@withContext Result.failure(
                        IllegalArgumentException("الملف المختار ليس بصيغة PDF أو DjVu صالحة")
                    )
                }

                val chunkCount = if (enforceCloudLimit) {
                    val count = ((totalBytes + RAW_CHUNK_BYTES - 1) / RAW_CHUNK_BYTES).toInt()
                    if (count > MAX_CHUNKS) {
                        rawTempFile.delete()
                        return@withContext Result.failure(
                            IllegalArgumentException("حجم الملف كبير جداً على الرفع المباشر (الحد 150 ميجابايت)")
                        )
                    }
                    count
                } else {
                    0
                }

                val ext = if (isDjvu) "djvu" else "pdf"
                val typedFile = File(context.cacheDir, "upload_${System.currentTimeMillis()}.$ext")
                if (!rawTempFile.renameTo(typedFile)) {
                    rawTempFile.copyTo(typedFile, overwrite = true)
                    rawTempFile.delete()
                }
                finalTempFile = typedFile

                val normalizedFileName = ensureDocumentExtension(
                    rawName = rawDisplayName ?: "book.$ext",
                    isDjvu = isDjvu
                )

                val result = inspectDownloadedBookFile(
                    file = typedFile,
                    fallbackFileName = normalizedFileName,
                    chunkCount = chunkCount
                )
                Result.success(result)
            } catch (e: Exception) {
                rawTempFile.delete()
                finalTempFile?.delete()
                Result.failure(e)
            }
        }

    fun inspectDownloadedBookFile(
        file: File,
        fallbackFileName: String,
        chunkCount: Int = 0
    ): ProcessedPdf {
        val isDjvu = isDjvuFile(file)
        val isPdf = !isDjvu && isPdfFile(file)
        require(isDjvu || isPdf) { "الملف ليس بصيغة PDF أو DjVu صالحة" }

        val totalBytes = file.length()
        val normalizedFileName = ensureDocumentExtension(fallbackFileName, isDjvu)

        return if (isDjvu) {
            val djvuInfo = inspectDjvuContainer(file)
            val pageCount = djvuInfo.pageCount.coerceAtLeast(1)
            val decoder = DJVUDecoder(file)
            val rawPreview = decoder.decode(0, 96) ?: decoder.decode(0, 72)
                ?: throw IllegalArgumentException("تعذر قراءة الصفحة الأولى من ملف DjVu")
            val encoded = encodeBitmapToCoverBase64(rawPreview)
            rawPreview.recycle()
            ProcessedPdf(
                fileName = normalizedFileName.take(140),
                pageCount = pageCount,
                previewBase64 = encoded,
                chunkCount = chunkCount,
                tempFile = file,
                fileSizeBytes = totalBytes,
                djvuInfo = djvuInfo
            )
        } else {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val pageCount = renderer.pageCount.coerceAtLeast(1)
                    val encoded = renderer.openPage(0).use { page ->
                        val maxSide = max(page.width, page.height).coerceAtLeast(1)
                        val scale = 720f / maxSide.toFloat()
                        val w = max(1, (page.width * scale).roundToInt())
                        val h = max(1, (page.height * scale).roundToInt())
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        try {
                            Canvas(bmp).drawColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            encodeBitmapToCoverBase64(bmp)
                        } finally {
                            bmp.recycle()
                        }
                    }
                    ProcessedPdf(
                        fileName = normalizedFileName.take(140),
                        pageCount = pageCount,
                        previewBase64 = encoded,
                        chunkCount = chunkCount,
                        tempFile = file,
                        fileSizeBytes = totalBytes,
                        djvuInfo = null
                    )
                }
            }
        }
    }

    fun ensureDocumentExtension(rawName: String, isDjvu: Boolean): String {
        val trimmed = rawName.trim().ifEmpty { if (isDjvu) "book.djvu" else "book.pdf" }
        val lower = trimmed.lowercase()
        return when {
            isDjvu && (lower.endsWith(".djvu") || lower.endsWith(".djv")) -> trimmed
            !isDjvu && lower.endsWith(".pdf") -> trimmed
            else -> "$trimmed.${if (isDjvu) "djvu" else "pdf"}"
        }
    }

    fun encodeBitmapToCoverBase64(source: Bitmap): String {
        val bmp = scaleBitmapIfNeeded(source, 720)
        try {
            var q = 78
            var encoded = compressToBase64(bmp, q)
            while (encoded.length > MAX_PREVIEW_BASE64_LEN && q > 35) {
                q -= 15
                encoded = compressToBase64(bmp, q)
            }
            return encoded
        } finally {
            if (bmp !== source) bmp.recycle()
        }
    }

    fun generateBookCoverPreviewBase64(
        title: String,
        author: String,
        formatLabel: String
    ): String {
        val w = 640
        val h = 400
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            val bgPaint = android.graphics.Paint().apply {
                shader = android.graphics.LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(0xFF0B4F41.toInt(), 0xFF156958.toInt(), 0xFF284B63.toInt()),
                    null,
                    android.graphics.Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

            val borderPaint = android.graphics.Paint().apply {
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 4f
                color = 0x55E2B76B
                isAntiAlias = true
            }
            canvas.drawRoundRect(18f, 18f, (w - 18).toFloat(), (h - 18).toFloat(), 24f, 24f, borderPaint)

            val badgePaint = android.graphics.Paint().apply {
                color = 0xFFE2B76B.toInt()
                isAntiAlias = true
            }
            canvas.drawRoundRect(40f, 38f, 210f, 82f, 22f, 22f, badgePaint)

            val badgeTextPaint = android.graphics.Paint().apply {
                color = 0xFF0A2E26.toInt()
                textSize = 24f
                isFakeBoldText = true
                textAlign = android.graphics.Paint.Align.CENTER
                isAntiAlias = true
            }
            canvas.drawText(formatLabel.take(16), 125f, 69f, badgeTextPaint)

            val titlePaint = android.graphics.Paint().apply {
                color = Color.WHITE
                textSize = 36f
                isFakeBoldText = true
                textAlign = android.graphics.Paint.Align.CENTER
                isAntiAlias = true
            }
            val displayTitle = title.trim().ifEmpty { "كتاب مكتبتي" }.take(32)
            canvas.drawText(displayTitle, w / 2f, h * 0.54f, titlePaint)

            val authorPaint = android.graphics.Paint().apply {
                color = 0xFFD9ECE7.toInt()
                textSize = 24f
                textAlign = android.graphics.Paint.Align.CENTER
                isAntiAlias = true
            }
            val displayAuthor = author.trim().ifEmpty { "Google Drive" }.take(36)
            canvas.drawText(displayAuthor, w / 2f, h * 0.70f, authorPaint)

            return compressToBase64(bmp, 82)
        } finally {
            bmp.recycle()
        }
    }

    /**
     * Sliding-window streaming upload pipeline:
     * Streams lightweight 2-chunk (~1.1 MB) batches across 3 parallel workers so Firestore
     * SQLite & gRPC streams never saturate or hang while maintaining high uplink speed.
     */
    suspend fun streamPdfChunksInBatches(
        file: File,
        batchSize: Int = 2,
        parallelWorkers: Int = 3,
        totalChunks: Int = 0,
        onProgress: (Float) -> Unit = {},
        onBatch: suspend (List<Pair<Int, String>>) -> Unit
    ) = withContext(Dispatchers.IO) {
        val estimatedTotal = if (totalChunks > 0) {
            totalChunks
        } else {
            ((file.length() + RAW_CHUNK_BYTES - 1L) / RAW_CHUNK_BYTES).toInt().coerceAtLeast(1)
        }
        val workerCount = parallelWorkers.coerceAtLeast(1)
        val channel = Channel<List<Pair<Int, String>>>(capacity = workerCount * 2)
        val uploadedChunks = AtomicInteger(0)

        coroutineScope {
            val producer = launch {
                try {
                    BufferedInputStream(FileInputStream(file), IO_BUFFER_BYTES).use { fis ->
                        val chunkBuf = ByteArray(RAW_CHUNK_BYTES)
                        val currentBatch = ArrayList<Pair<Int, String>>(batchSize)
                        var chunkIndex = 0

                        while (true) {
                            var offset = 0
                            while (offset < RAW_CHUNK_BYTES) {
                                val read = fis.read(chunkBuf, offset, RAW_CHUNK_BYTES - offset)
                                if (read <= 0) break
                                offset += read
                            }
                            if (offset <= 0) break
                            val encodedChunk = Base64.encodeToString(chunkBuf, 0, offset, Base64.NO_WRAP)
                            currentBatch.add(chunkIndex to encodedChunk)
                            chunkIndex++
                            if (currentBatch.size >= batchSize) {
                                channel.send(currentBatch.toList())
                                currentBatch.clear()
                            }
                        }
                        if (currentBatch.isNotEmpty()) {
                            channel.send(currentBatch.toList())
                            currentBatch.clear()
                        }
                    }
                } finally {
                    channel.close()
                }
            }

            val workers = List(workerCount) {
                launch {
                    for (batch in channel) {
                        onBatch(batch)
                        val done = uploadedChunks.addAndGet(batch.size)
                        onProgress((done.toFloat() / estimatedTotal.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }

            producer.join()
            workers.forEach { it.join() }
        }
    }

    interface BookPageRenderer : Closeable {
        val pageCount: Int
        val isDjvuDocument: Boolean get() = true
        val inspectInfo: DjvuInspectInfo? get() = null
        suspend fun renderPage(pageIndex: Int): Bitmap?
        suspend fun renderPage(pageIndex: Int, tier: DjvuRenderTier): Bitmap? = renderPage(pageIndex)
    }

    /**
     * Memory-managed built-in page reader:
     * Renders active DjVu pages boosted cleanly to 200 DPI in RGB_565 (50% less RAM) with
     * subtle ink/contrast crisping, while keeping neighbor previews lightweight at 110 DPI.
     */
    class BookPageSession(file: File) : BookPageRenderer {
        override val isDjvuDocument: Boolean = isDjvuFile(file)
        override val inspectInfo: DjvuInspectInfo? = if (isDjvuDocument) inspectDjvuContainer(file) else null
        private val djvuDecoder: DJVUDecoder? = if (isDjvuDocument) DJVUDecoder(file) else null
        private val pfd: ParcelFileDescriptor? = if (!isDjvuDocument) {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        } else null
        private val pdfRenderer: PdfRenderer? = pfd?.let { PdfRenderer(it) }
        private val mutex = Mutex()

        override val pageCount: Int = if (isDjvuDocument) {
            (inspectInfo?.pageCount ?: 1).coerceAtLeast(1)
        } else {
            pdfRenderer?.pageCount ?: 1
        }

        override suspend fun renderPage(pageIndex: Int): Bitmap? =
            renderPage(pageIndex, DjvuRenderTier.BOOSTED_200)

        override suspend fun renderPage(pageIndex: Int, tier: DjvuRenderTier): Bitmap? =
            withContext(Dispatchers.IO) {
                try {
                    mutex.withLock {
                        if (pageIndex < 0 || pageIndex >= pageCount) return@withContext null
                        if (isDjvuDocument) {
                            val decoder = djvuDecoder ?: return@withContext null
                            val raw = decoder.decode(pageIndex, tier.dpi)
                                ?: decoder.decode(pageIndex, 120)
                                ?: decoder.decode(pageIndex, 80)
                                ?: return@withContext null
                            val packed = enhanceAndPackForMemory(
                                source = raw,
                                maxDim = tier.maxDimPx,
                                applyCrispBoost = (tier == DjvuRenderTier.BOOSTED_200),
                                minDim = tier.minDimPx
                            )
                            if (packed !== raw) raw.recycle()
                            packed
                        } else {
                            val renderer = pdfRenderer ?: return@withContext null
                            if (pageIndex >= renderer.pageCount) return@withContext null
                            renderer.openPage(pageIndex).use { page ->
                                val targetMaxSide = tier.maxDimPx.coerceIn(720, 1600)
                                val scale = targetMaxSide.toFloat() / max(page.width, page.height).coerceAtLeast(1).toFloat()
                                val targetW = max(1, (page.width * scale).roundToInt())
                                val targetH = max(1, (page.height * scale).roundToInt())
                                val rawBmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                                try {
                                    Canvas(rawBmp).drawColor(Color.WHITE)
                                    page.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    val packed = enhanceAndPackForMemory(
                                        source = rawBmp,
                                        maxDim = tier.maxDimPx,
                                        applyCrispBoost = (tier == DjvuRenderTier.BOOSTED_200)
                                    )
                                    packed
                                } finally {
                                    if (!rawBmp.isRecycled) rawBmp.recycle()
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    null
                }
            }

        override fun close() {
            try { pdfRenderer?.close() } catch (_: Exception) {}
            try { pfd?.close() } catch (_: Exception) {}
        }
    }

    /**
     * Purely on-device hardware booster & memory packer (0 bytes stored in Firestore):
     * - Upscales low-DPI (50/100 DPI) decoded DjVu pages on the device up to [minDim] (1440px+)
     *   while capping giant pages at [maxDim] (1600px).
     * - Applies ink/paper contrast enhancement plus a fast 4-neighbor edge sharpen when upscaling.
     * - Packs the final frame into compact RGB_565 (50% less RAM vs ARGB_8888).
     */
    internal fun enhanceAndPackForMemory(
        source: Bitmap,
        maxDim: Int,
        applyCrispBoost: Boolean,
        minDim: Int = 0
    ): Bitmap {
        val w = max(1, source.width)
        val h = max(1, source.height)
        val maxSide = max(w, h)
        val scale = when {
            maxSide > maxDim -> maxDim.toFloat() / maxSide.toFloat()
            minDim > 0 && maxSide < minDim -> minDim.toFloat() / maxSide.toFloat()
            else -> 1f
        }
        val newW = max(1, (w * scale).roundToInt())
        val newH = max(1, (h * scale).roundToInt())
        val wasUpscaled = scale > 1.05f

        val paint = android.graphics.Paint(
            android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG
        )
        if (applyCrispBoost) {
            val contrast = 1.18f
            val translate = (-0.5f * contrast + 0.5f) * 255f + 6f
            paint.colorFilter = android.graphics.ColorMatrixColorFilter(
                android.graphics.ColorMatrix(
                    floatArrayOf(
                        contrast, 0f, 0f, 0f, translate,
                        0f, contrast, 0f, 0f, translate,
                        0f, 0f, contrast, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }

        val destRect = android.graphics.Rect(0, 0, newW, newH)

        if (applyCrispBoost && wasUpscaled && newW >= 3 && newH >= 3) {
            var tempArgb: Bitmap? = null
            try {
                tempArgb = Bitmap.createBitmap(newW, newH, Bitmap.Config.ARGB_8888)
                Canvas(tempArgb).drawBitmap(source, null, destRect, paint)
                applyEdgeSharpenInPlace(tempArgb)

                val packed = Bitmap.createBitmap(newW, newH, Bitmap.Config.RGB_565)
                val copyPaint = android.graphics.Paint(android.graphics.Paint.DITHER_FLAG)
                Canvas(packed).drawBitmap(tempArgb, 0f, 0f, copyPaint)
                return packed
            } catch (_: OutOfMemoryError) {
                // Fall back directly to compact RGB_565 path under tight device RAM
            } finally {
                tempArgb?.recycle()
            }
        }

        val out = Bitmap.createBitmap(newW, newH, Bitmap.Config.RGB_565)
        Canvas(out).drawBitmap(source, null, destRect, paint)
        return out
    }

    /**
     * Lightweight on-device CPU 4-neighbor Laplacian sharpen pass (integer arithmetic)
     * that restores crisp text edges on upscaled 50/100 DPI DjVu scans.
     */
    private fun applyEdgeSharpenInPlace(bmp: Bitmap) {
        val w = bmp.width
        val h = bmp.height
        if (w < 3 || h < 3) return
        val src = IntArray(w * h)
        val outRow = IntArray(w)
        bmp.getPixels(src, 0, w, 0, 0, w, h)

        for (y in 1 until h - 1) {
            val row = y * w
            outRow[0] = src[row]
            outRow[w - 1] = src[row + w - 1]
            for (x in 1 until w - 1) {
                val idx = row + x
                val c = src[idx]
                val n = src[idx - w]
                val s = src[idx + w]
                val l = src[idx - 1]
                val r = src[idx + 1]

                val cr = (c ushr 16) and 0xFF
                val cg = (c ushr 8) and 0xFF
                val cb = c and 0xFF

                val nr = (n ushr 16) and 0xFF
                val ng = (n ushr 8) and 0xFF
                val nb = n and 0xFF

                val sr = (s ushr 16) and 0xFF
                val sg = (s ushr 8) and 0xFF
                val sb = s and 0xFF

                val lr = (l ushr 16) and 0xFF
                val lg = (l ushr 8) and 0xFF
                val lb = l and 0xFF

                val rr = (r ushr 16) and 0xFF
                val rg = (r ushr 8) and 0xFF
                val rb = r and 0xFF

                val outR = (cr + (((cr shl 2) - nr - sr - lr - rr) / 3)).coerceIn(0, 255)
                val outG = (cg + (((cg shl 2) - ng - sg - lg - rg) / 3)).coerceIn(0, 255)
                val outB = (cb + (((cb shl 2) - nb - sb - lb - rb) / 3)).coerceIn(0, 255)

                outRow[x] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
            bmp.setPixels(outRow, 0, w, 0, y, w, 1)
        }
    }

    fun decodeBase64ToBitmap(base64: String): Bitmap? {
        if (base64.isBlank()) return null
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    private fun scaleBitmapIfNeeded(source: Bitmap, maxDim: Int): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= maxDim && h <= maxDim) return source
        val scale = maxDim.toFloat() / max(w, h).toFloat()
        val newW = max(1, (w * scale).roundToInt())
        val newH = max(1, (h * scale).roundToInt())
        return Bitmap.createScaledBitmap(source, newW, newH, true)
    }

    private fun compressToBase64(bitmap: Bitmap, quality: Int): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun queryFileName(context: Context, uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return null
    }

    fun looksLikeVideoBytes(header: ByteArray, length: Int = header.size): Boolean {
        if (length < 8) return false
        val asciiHeader = String(header, 0, length.coerceAtMost(64), Charsets.US_ASCII)
        val trimmed = asciiHeader.trimStart().lowercase()
        if (trimmed.startsWith("<!doctype") || trimmed.startsWith("<html") || trimmed.startsWith("<?xml")) {
            return false
        }
        // MP4 / M4V / MOV / 3GP ("ftyp" at offset 4)
        if (length >= 8 && header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()
        ) {
            return true
        }
        // Matroska / WebM EBML header (0x1A 0x45 0xDF 0xA3)
        if (length >= 4 && header[0] == 0x1A.toByte() && header[1] == 0x45.toByte() &&
            header[2] == 0xDF.toByte() && header[3] == 0xA3.toByte()
        ) {
            return true
        }
        // AVI ("RIFF....AVI ")
        if (length >= 12 && asciiHeader.startsWith("RIFF") && asciiHeader.substring(8, 11) == "AVI") {
            return true
        }
        // Ogg video
        if (asciiHeader.startsWith("OggS")) return true
        // FLV
        if (asciiHeader.startsWith("FLV")) return true
        // MPEG-TS sync byte 0x47
        if (header[0] == 0x47.toByte() && length > 188 && header[188] == 0x47.toByte()) return true
        return false
    }

    fun isVideoFile(file: File, contentTypeHint: String? = null, fileNameHint: String? = null): Boolean {
        if (!file.exists() || file.length() < 16L) return false
        return try {
            FileInputStream(file).use { fis ->
                val header = ByteArray(1024)
                val read = fis.read(header)
                if (looksLikeVideoBytes(header, read)) return true
                val textHead = String(header, 0, read.coerceAtLeast(0), Charsets.US_ASCII).trimStart().lowercase()
                if (textHead.startsWith("<!doctype") || textHead.startsWith("<html")) return false
                val ct = contentTypeHint?.lowercase().orEmpty()
                val fn = fileNameHint?.lowercase().orEmpty()
                ct.startsWith("video/") ||
                    fn.endsWith(".mp4") || fn.endsWith(".mov") || fn.endsWith(".mkv") ||
                    fn.endsWith(".webm") || fn.endsWith(".m4v") || fn.endsWith(".3gp") || fn.endsWith(".avi")
            }
        } catch (_: Exception) {
            false
        }
    }

    fun formatDurationSeconds(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, mins, secs)
        } else {
            "%02d:%02d".format(mins, secs)
        }
    }

    fun generateActivityVideoCoverBase64(title: String, tagLabel: String): String {
        val w = 640
        val h = 360
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bmp)
            val bgPaint = android.graphics.Paint().apply {
                shader = android.graphics.LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    intArrayOf(0xFF103742.toInt(), 0xFF1B5E6E.toInt(), 0xFF0E4B3E.toInt()),
                    null,
                    android.graphics.Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

            val circlePaint = android.graphics.Paint().apply {
                color = 0x33FFFFFF
                isAntiAlias = true
            }
            canvas.drawCircle(w / 2f, h * 0.40f, 54f, circlePaint)

            val trianglePath = android.graphics.Path().apply {
                moveTo(w / 2f - 14f, h * 0.40f - 22f)
                lineTo(w / 2f - 14f, h * 0.40f + 22f)
                lineTo(w / 2f + 24f, h * 0.40f)
                close()
            }
            val trianglePaint = android.graphics.Paint().apply {
                color = 0xFFE2B76B.toInt()
                isAntiAlias = true
            }
            canvas.drawPath(trianglePath, trianglePaint)

            val badgePaint = android.graphics.Paint().apply {
                color = 0xFFE2B76B.toInt()
                isAntiAlias = true
            }
            canvas.drawRoundRect(28f, 24f, 198f, 64f, 18f, 18f, badgePaint)
            val badgeTextPaint = android.graphics.Paint().apply {
                color = 0xFF0A2E26.toInt()
                textSize = 21f
                isFakeBoldText = true
                textAlign = android.graphics.Paint.Align.CENTER
                isAntiAlias = true
            }
            canvas.drawText(tagLabel.ifBlank { "النشاطات" }.take(14), 113f, 51f, badgeTextPaint)

            val titlePaint = android.graphics.Paint().apply {
                color = Color.WHITE
                textSize = 31f
                isFakeBoldText = true
                textAlign = android.graphics.Paint.Align.CENTER
                isAntiAlias = true
            }
            canvas.drawText(title.trim().ifEmpty { "فيديو النشاط" }.take(32), w / 2f, h * 0.78f, titlePaint)
            return compressToBase64(bmp, 82)
        } finally {
            bmp.recycle()
        }
    }

    suspend fun processVideoUri(context: Context, uri: Uri): Result<ProcessedVideo> =
        withContext(Dispatchers.IO) {
            val tempFile = File(context.applicationContext.cacheDir, "activity_vid_${System.currentTimeMillis()}.mp4")
            try {
                val resolver = context.contentResolver
                val rawName = queryFileName(context, uri) ?: "activity_${System.currentTimeMillis()}.mp4"
                val fileName = if (rawName.contains('.')) rawName else "$rawName.mp4"

                var totalBytes = 0L
                resolver.openInputStream(uri)?.use { input ->
                    BufferedOutputStream(FileOutputStream(tempFile), IO_BUFFER_BYTES).use { output ->
                        val buffer = ByteArray(IO_BUFFER_BYTES)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            totalBytes += read
                            if (totalBytes > MAX_PDF_BYTES) {
                                tempFile.delete()
                                return@withContext Result.failure(
                                    IllegalArgumentException("حجم الفيديو يتجاوز 150 ميجابايت للرفع المباشر؛ استخدم رابط Google Drive للملفات الأكبر")
                                )
                            }
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                } ?: return@withContext Result.failure(IllegalArgumentException("تعذر فتح ملف الفيديو"))

                if (totalBytes < 64L) {
                    tempFile.delete()
                    return@withContext Result.failure(IllegalArgumentException("ملف الفيديو فارغ أو غير صالح"))
                }

                val chunkCount = ((totalBytes + RAW_CHUNK_BYTES - 1L) / RAW_CHUNK_BYTES).toInt()
                if (chunkCount > MAX_CHUNKS) {
                    tempFile.delete()
                    return@withContext Result.failure(
                        IllegalArgumentException("الفيديو كبير جداً للرفع المباشر؛ استخدم رابط Google Drive")
                    )
                }

                val retriever = MediaMetadataRetriever()
                var durationSeconds = 0L
                var thumbBase64 = ""
                try {
                    retriever.setDataSource(tempFile.absolutePath)
                    val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    durationSeconds = (durationMs / 1000L).coerceIn(0L, 36_000L)
                    val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(0L)
                    if (frame != null) {
                        thumbBase64 = encodeBitmapToCoverBase64(frame)
                        frame.recycle()
                    }
                } catch (_: Exception) {
                    // Fallback thumbnail generated below
                } finally {
                    runCatching { retriever.release() }
                }

                if (thumbBase64.isBlank()) {
                    thumbBase64 = generateActivityVideoCoverBase64(
                        title = fileName.substringBeforeLast('.'),
                        tagLabel = "فيديو نشاط"
                    )
                }

                Result.success(
                    ProcessedVideo(
                        fileName = fileName.take(140),
                        durationSeconds = durationSeconds,
                        thumbnailBase64 = thumbBase64,
                        chunkCount = chunkCount,
                        tempFile = tempFile,
                        fileSizeBytes = totalBytes
                    )
                )
            } catch (e: Exception) {
                tempFile.delete()
                Result.failure(e)
            }
        }
}

package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Publish
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DjvuInspectInfo
import com.example.data.DriveProbeResult
import com.example.data.GoogleDriveService
import com.example.data.MediaUtils
import com.example.model.AttachmentType
import com.example.model.BookCategory
import com.example.model.UserProfile
import com.example.ui.components.Base64Image
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.max

private enum class PublishMode(val labelAr: String) {
    DIRECT_PDF("PDF / DjVu مباشر (150MB)"),
    DRIVE_LINK("رابط Google Drive (بلا حدود)"),
    IMAGE("صورة كتاب")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PublishPostScreen(
    currentUserProfile: UserProfile,
    isBusy: Boolean,
    uploadProgress: Float? = null,
    onBack: () -> Unit,
    onPublish: (
        title: String,
        bookAuthor: String,
        category: String,
        synopsis: String,
        attachmentType: AttachmentType,
        previewBase64: String,
        pdfFileName: String?,
        pdfPageCount: Int?,
        pdfChunkCount: Int,
        pdfTempFile: File?,
        externalPdfUrl: String?,
        fileSizeBytes: Long?
    ) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var publishMode by remember { mutableStateOf(PublishMode.DIRECT_PDF) }
    var title by remember { mutableStateOf("") }
    var bookAuthor by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(BookCategory.SCIENCE_PHYSICS) }
    var synopsis by remember { mutableStateOf("") }
    var externalUrl by remember { mutableStateOf("") }

    var previewBase64 by remember { mutableStateOf<String?>(null) }
    var pdfFileName by remember { mutableStateOf<String?>(null) }
    var pdfPageCount by remember { mutableStateOf<Int?>(null) }
    var pdfChunkCount by remember { mutableIntStateOf(0) }
    var pdfTempFile by remember { mutableStateOf<File?>(null) }
    var pdfFileSizeBytes by remember { mutableLongStateOf(0L) }
    var djvuInfo by remember { mutableStateOf<DjvuInspectInfo?>(null) }
    var hasSubmittedPublish by remember { mutableStateOf(false) }
    var mediaProcessing by remember { mutableStateOf(false) }
    var mediaError by remember { mutableStateOf<String?>(null) }
    var uploadStartMs by remember { mutableLongStateOf(0L) }
    var driveProbing by remember { mutableStateOf(false) }
    var driveProbeResult by remember { mutableStateOf<DriveProbeResult?>(null) }
    var driveFetchingFullFile by remember { mutableStateOf(false) }
    var hasCustomGalleryCover by remember { mutableStateOf(false) }
    var lastProbedDriveId by remember { mutableStateOf<String?>(null) }

    val isUploadingActive = uploadProgress != null
    LaunchedEffect(isUploadingActive) {
        uploadStartMs = if (isUploadingActive) SystemClock.elapsedRealtime() else 0L
    }

    val isDriveFolder = remember(externalUrl) {
        GoogleDriveService.isDriveFolderUrl(externalUrl)
    }
    val detectedDriveId = remember(externalUrl) {
        GoogleDriveService.extractDriveFileId(externalUrl)
    }

    LaunchedEffect(publishMode, detectedDriveId) {
        if (publishMode != PublishMode.DRIVE_LINK || detectedDriveId == null) {
            if (publishMode == PublishMode.DRIVE_LINK && externalUrl.isBlank()) {
                driveProbeResult = null
                lastProbedDriveId = null
                mediaError = null
            }
            return@LaunchedEffect
        }
        if (lastProbedDriveId == detectedDriveId) return@LaunchedEffect
        mediaError = null
        driveProbeResult = null
        pdfFileName = null
        pdfPageCount = null
        pdfFileSizeBytes = 0L
        djvuInfo = null
        if (!hasCustomGalleryCover) {
            previewBase64 = null
        }
        delay(350)
        driveProbing = true
        val probeRes = GoogleDriveService.probeDriveFileInfo(detectedDriveId)
        driveProbing = false
        probeRes.onSuccess { probe ->
            lastProbedDriveId = detectedDriveId
            driveProbeResult = probe
            if (!probe.fileName.isNullOrBlank()) {
                pdfFileName = probe.fileName
                if (title.isBlank()) {
                    title = suggestBookTitleFromFileName(probe.fileName)
                }
            }
            if (probe.fileSizeBytes != null && probe.fileSizeBytes > 0L) {
                pdfFileSizeBytes = probe.fileSizeBytes
            }
            if (!hasCustomGalleryCover && !probe.coverPreviewBase64.isNullOrBlank()) {
                previewBase64 = probe.coverPreviewBase64
            }
        }.onFailure { err ->
            lastProbedDriveId = detectedDriveId
            mediaError = err.localizedMessage ?: "تعذر فحص رابط Google Drive"
        }
    }

    BackHandler(enabled = !isBusy) {
        if (!hasSubmittedPublish) {
            pdfTempFile?.delete()
            pdfTempFile = null
        }
        onBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            if (!hasSubmittedPublish) {
                pdfTempFile?.delete()
            }
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            mediaProcessing = true
            mediaError = null
            scope.launch {
                val res = MediaUtils.encodeImageUriToBase64(context, uri)
                mediaProcessing = false
                res.onSuccess { b64 ->
                    previewBase64 = b64
                    hasCustomGalleryCover = true
                    if (publishMode == PublishMode.IMAGE) {
                        pdfTempFile?.delete()
                        pdfTempFile = null
                        pdfFileName = null
                        pdfPageCount = null
                        pdfChunkCount = 0
                        pdfFileSizeBytes = 0L
                        djvuInfo = null
                    }
                }.onFailure { err ->
                    mediaError = err.localizedMessage ?: "تعذر معالجة الصورة"
                }
            }
        }
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            mediaProcessing = true
            mediaError = null
            scope.launch {
                val res = MediaUtils.processDocumentUri(context, uri, enforceCloudLimit = true)
                mediaProcessing = false
                res.onSuccess { processed ->
                    pdfTempFile?.delete()
                    previewBase64 = processed.previewBase64
                    pdfFileName = processed.fileName
                    pdfPageCount = processed.pageCount
                    pdfChunkCount = processed.chunkCount
                    pdfTempFile = processed.tempFile
                    pdfFileSizeBytes = processed.fileSizeBytes
                    djvuInfo = processed.djvuInfo
                    if (title.isBlank()) {
                        title = suggestBookTitleFromFileName(processed.fileName)
                    }
                }.onFailure { err ->
                    mediaError = err.localizedMessage ?: "تعذر معالجة ملف PDF أو DjVu"
                }
            }
        }
    }

    val isExternalUrlValid = publishMode != PublishMode.DRIVE_LINK ||
        (!isDriveFolder && (externalUrl.trim().startsWith("https://") || externalUrl.trim().startsWith("http://")))

    val hasValidPdf = publishMode != PublishMode.DIRECT_PDF ||
        (pdfChunkCount > 0 && pdfTempFile != null)

    val hasCoverOrAutoDriveCover = !previewBase64.isNullOrBlank() ||
        (publishMode == PublishMode.DRIVE_LINK && isExternalUrlValid && detectedDriveId != null)

    val canSubmit = !isBusy && !mediaProcessing && !driveFetchingFullFile &&
        title.trim().isNotEmpty() &&
        bookAuthor.trim().isNotEmpty() &&
        synopsis.trim().isNotEmpty() &&
        hasCoverOrAutoDriveCover &&
        hasValidPdf &&
        isExternalUrlValid &&
        (publishMode != PublishMode.DRIVE_LINK || externalUrl.trim().length in 8..500)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("نشر كتاب جديد للجميع") },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (!isBusy) {
                                if (!hasSubmittedPublish) {
                                    pdfTempFile?.delete()
                                    pdfTempFile = null
                                }
                                onBack()
                            }
                        },
                        modifier = Modifier.testTag("publish_back_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Attachment Mode Selector
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                PublishMode.entries.forEach { mode ->
                    val icon = when (mode) {
                        PublishMode.DIRECT_PDF -> Icons.Default.PictureAsPdf
                        PublishMode.DRIVE_LINK -> Icons.Default.Link
                        PublishMode.IMAGE -> Icons.Default.Image
                    }
                    FilterChip(
                        selected = publishMode == mode,
                        enabled = !isBusy,
                        onClick = {
                            if (publishMode != mode) {
                                publishMode = mode
                                mediaError = null
                                previewBase64 = null
                                hasCustomGalleryCover = false
                                driveProbing = false
                                driveProbeResult = null
                                driveFetchingFullFile = false
                                lastProbedDriveId = null
                                pdfTempFile?.delete()
                                pdfTempFile = null
                                pdfFileName = null
                                pdfPageCount = null
                                pdfChunkCount = 0
                                pdfFileSizeBytes = 0L
                                djvuInfo = null
                                if (mode != PublishMode.DRIVE_LINK) {
                                    externalUrl = ""
                                }
                            }
                        },
                        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(mode.labelAr) }
                    )
                }
            }

            // Media Picker Card
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (publishMode == PublishMode.DRIVE_LINK) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = "للكتب الكبيرة أو النشر السريع من Google Drive: ارفع ملف PDF أو DjVu وفعّل «أي شخص لديه الرابط»، ثم ألصق الرابط هنا — سيتعرف التطبيق على الاسم والصيغة والحجم والغلاف تلقائياً ويفتحه للقراء بدون حدود.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = {
                                        try {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse("https://drive.google.com"))
                                            )
                                        } catch (_: Exception) {
                                            mediaError = "افتح تطبيق Google Drive على جهازك لرفع الملف ونسخ رابطه"
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("فتح Google Drive لرفع الملف")
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = externalUrl,
                            onValueChange = { if (it.length <= 500) externalUrl = it },
                            label = { Text("رابط Google Drive (PDF أو DjVu) أو رابط مباشر") },
                            placeholder = { Text("https://drive.google.com/file/d/.../view") },
                            leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
                            isError = externalUrl.isNotEmpty() && !isExternalUrlValid,
                            supportingText = when {
                                isDriveFolder -> {
                                    { Text("هذا رابط مجلد Drive! يرجى نسخ رابط ملف PDF أو DjVu مباشر.") }
                                }
                                externalUrl.isNotEmpty() && !isExternalUrlValid -> {
                                    { Text("يجب أن يبدأ الرابط بـ https:// أو http://") }
                                }
                                else -> null
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("external_pdf_url_input")
                        )
                        if (isDriveFolder) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("drive_folder_warning")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.WarningAmber,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "روابط المجلدات غير مدعومة للنشر. افتح الملف داخل Drive وانسخ رابط الملف نفسه.",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        } else if (detectedDriveId != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("drive_probe_card")
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (driveProbing) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.CloudDone,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        val probe = driveProbeResult
                                        val statusText = when {
                                            driveProbing -> "جاري فحص ملف Google Drive تلقائياً..."
                                            probe != null -> {
                                                val fmt = when (probe.isDjvu) {
                                                    true -> "DjVu"
                                                    false -> "PDF"
                                                    null -> "كتاب"
                                                }
                                                val sizeTxt = if ((probe.fileSizeBytes ?: 0L) > 0L) {
                                                    " • ${formatBytesReadable(probe.fileSizeBytes!!)}"
                                                } else ""
                                                val pagesTxt = if ((pdfPageCount ?: 0) > 0) " • $pdfPageCount صفحة" else ""
                                                "تم التحقق ($fmt$pagesTxt$sizeTxt): ${probe.fileName ?: "ملف Google Drive جاهز للنشر"}"
                                            }
                                            else -> "تم التعرف على رابط Google Drive! سيُحفظ مشفراً داخل التطبيق عند القراءة (ويُنشر بغلاف تلقائي إن لم تختر صورة)."
                                        }
                                        Text(
                                            text = statusText,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = {
                                            val driveId = detectedDriveId
                                            driveFetchingFullFile = true
                                            mediaError = null
                                            scope.launch {
                                                val tmp = File(context.cacheDir, "drive_probe_${System.currentTimeMillis()}.book")
                                                try {
                                                    val dlRes = GoogleDriveService.downloadPublicDriveBook(driveId, tmp)
                                                    val downloaded = dlRes.getOrThrow()
                                                    val processed = withContext(Dispatchers.IO) {
                                                        MediaUtils.inspectDownloadedBookFile(
                                                            file = downloaded.file,
                                                            fallbackFileName = downloaded.fileName
                                                                ?: pdfFileName
                                                                ?: driveProbeResult?.fileName
                                                                ?: "drive_book",
                                                            chunkCount = 0
                                                        )
                                                    }
                                                    previewBase64 = processed.previewBase64
                                                    hasCustomGalleryCover = false
                                                    pdfFileName = processed.fileName
                                                    pdfPageCount = processed.pageCount
                                                    pdfFileSizeBytes = processed.fileSizeBytes
                                                    djvuInfo = processed.djvuInfo
                                                    if (title.isBlank()) {
                                                        title = suggestBookTitleFromFileName(processed.fileName)
                                                    }
                                                } catch (e: Exception) {
                                                    mediaError = e.localizedMessage ?: "تعذر فحص تفاصيل الملف من Google Drive"
                                                } finally {
                                                    tmp.delete()
                                                    driveFetchingFullFile = false
                                                }
                                            }
                                        },
                                        enabled = !driveFetchingFullFile && !isBusy && !driveProbing,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("fetch_drive_details_btn")
                                    ) {
                                        if (driveFetchingFullFile) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("جاري قراءة الغلاف وعدد الصفحات...")
                                        } else {
                                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("جلب الغلاف وعدد الصفحات تلقائياً من الملف")
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    if (mediaProcessing) {
                        CircularProgressIndicator(modifier = Modifier.padding(20.dp))
                        Text("جاري تجهيز الملف...", style = MaterialTheme.typography.bodyMedium)
                    } else if (!previewBase64.isNullOrBlank()) {
                        Base64Image(
                            base64 = previewBase64!!,
                            contentDescription = "معاينة الكتاب",
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 10f)
                                .clip(RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Crop
                        )
                        if ((publishMode == PublishMode.DIRECT_PDF || publishMode == PublishMode.DRIVE_LINK) && pdfFileName != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            val sizeLabel = if (pdfFileSizeBytes > 0L) formatBytesReadable(pdfFileSizeBytes) else ""
                            val info = djvuInfo
                            val metaDetails = buildList {
                                if ((pdfPageCount ?: 0) > 0) add("${pdfPageCount} صفحة")
                                if (sizeLabel.isNotEmpty()) add(sizeLabel)
                            }.joinToString(" • ")
                            Text(
                                text = if (metaDetails.isNotEmpty()) "$pdfFileName ($metaDetails)" else pdfFileName!!,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (info != null) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("djvu_inspect_summary")
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Default.Bolt,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "كفاءة DjVu: ~${info.avgKbPerPage} KB للصفحة • رفع متوازي فائق السرعة",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                        val layerBadges = buildList {
                                            if (info.isBundledMultiPage) add("حاوية DJVM")
                                            if (info.hasJb2Layer) add("ضغط نصوص JB2")
                                            if (info.hasIw44Layer) add("صور موجية IW44")
                                            if (info.hasSharedDict) add("قواميس مشتركة DJVI")
                                            if (info.hasTextLayer) add("طبقة نصية")
                                        }
                                        if (layerBadges.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                layerBadges.forEach { badge ->
                                                    AssistChip(
                                                        onClick = {},
                                                        label = { Text(badge, style = MaterialTheme.typography.labelSmall) }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "سيتم حفظ نسخة مشفرة داخل مجلد التطبيق لحمايتها من الحذف",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    OutlinedButton(
                        onClick = {
                            if (publishMode == PublishMode.DIRECT_PDF) {
                                pdfPickerLauncher.launch(
                                    arrayOf(
                                        "application/pdf",
                                        "image/vnd.djvu",
                                        "image/x-djvu",
                                        "application/octet-stream",
                                        "*/*"
                                    )
                                )
                            } else {
                                imagePickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                        },
                        enabled = !mediaProcessing && !driveFetchingFullFile && !isBusy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("pick_media_button")
                    ) {
                        Icon(
                            imageVector = if (publishMode == PublishMode.DIRECT_PDF) Icons.Default.PictureAsPdf else Icons.Default.Image,
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            when (publishMode) {
                                PublishMode.DIRECT_PDF -> if (previewBase64 == null) "اختيار ملف PDF أو DjVu (حتى 150 ميجابايت)" else "تغيير الملف"
                                PublishMode.DRIVE_LINK -> if (previewBase64 == null) "اختيار غلاف يدوي (اختياري لروابط Drive)" else "تغيير صورة الغلاف"
                                PublishMode.IMAGE -> if (previewBase64 == null) "اختيار صورة من المعرض" else "تغيير الصورة"
                            }
                        )
                    }

                    if (uploadProgress != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = { uploadProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        val pct = (uploadProgress.coerceIn(0f, 1f) * 100).toInt()
                        val totalMb = pdfFileSizeBytes / (1024.0 * 1024.0)
                        val uploadedMb = totalMb * uploadProgress.coerceIn(0f, 1f)
                        val elapsedSec = if (uploadStartMs > 0L) {
                            max(0.25, (SystemClock.elapsedRealtime() - uploadStartMs) / 1000.0)
                        } else 0.0
                        val speedLabel = if (elapsedSec > 0.0 && uploadedMb > 0.05) {
                            String.format(Locale.US, " • %.1f/%.1f MB (%.1f MB/s)", uploadedMb, totalMb, uploadedMb / elapsedSec)
                        } else if (totalMb > 0.0) {
                            String.format(Locale.US, " • %.1f MB", totalMb)
                        } else ""
                        Text(
                            text = "جاري الرفع المتوازي السريع... $pct%$speedLabel",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    if (mediaError != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = mediaError!!,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { if (it.length <= 120) title = it },
                label = { Text(stringResource(id = R.string.book_title_label)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("publish_title_input")
            )

            OutlinedTextField(
                value = bookAuthor,
                onValueChange = { if (it.length <= 80) bookAuthor = it },
                label = { Text(stringResource(id = R.string.book_author_label)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("publish_author_input")
            )

            Column {
                Text(
                    text = stringResource(id = R.string.book_category_label),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BookCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            leadingIcon = if (selectedCategory == cat) {
                                { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }
                            } else null,
                            label = { Text(cat.labelAr) }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = synopsis,
                onValueChange = { if (it.length <= 1500) synopsis = it },
                label = { Text(stringResource(id = R.string.book_synopsis_label)) },
                placeholder = { Text("اكتب ملخصاً واضحاً أو نبذة عن محتوى الكتاب لتظهر أسفل المنشور...") },
                minLines = 4,
                maxLines = 8,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("publish_synopsis_input")
            )

            Button(
                onClick = {
                    hasSubmittedPublish = true
                    val attType = if (publishMode == PublishMode.IMAGE) AttachmentType.IMAGE else AttachmentType.PDF
                    val resolvedFileName = when (publishMode) {
                        PublishMode.DIRECT_PDF -> pdfFileName
                        PublishMode.DRIVE_LINK -> pdfFileName ?: driveProbeResult?.fileName
                        PublishMode.IMAGE -> null
                    }
                    val resolvedPreview = previewBase64?.takeIf { it.isNotBlank() } ?: run {
                        val fmt = when {
                            resolvedFileName?.lowercase()?.endsWith(".djvu") == true ||
                                resolvedFileName?.lowercase()?.endsWith(".djv") == true ||
                                driveProbeResult?.isDjvu == true -> "Drive • DjVu"
                            resolvedFileName?.lowercase()?.endsWith(".pdf") == true ||
                                driveProbeResult?.isDjvu == false -> "Drive • PDF"
                            else -> "Google Drive"
                        }
                        MediaUtils.generateBookCoverPreviewBase64(title, bookAuthor, fmt)
                    }
                    onPublish(
                        title,
                        bookAuthor,
                        selectedCategory.labelAr,
                        synopsis,
                        attType,
                        resolvedPreview,
                        resolvedFileName,
                        if (publishMode != PublishMode.IMAGE) pdfPageCount else null,
                        if (publishMode == PublishMode.DIRECT_PDF) pdfChunkCount else 0,
                        if (publishMode == PublishMode.DIRECT_PDF) pdfTempFile else null,
                        if (publishMode == PublishMode.DRIVE_LINK) {
                            if (detectedDriveId != null) externalUrl.trim()
                            else GoogleDriveService.normalizeExternalBookUrl(externalUrl)
                        } else null,
                        if (publishMode != PublishMode.IMAGE) pdfFileSizeBytes.takeIf { it > 0L } else null
                    )
                },
                enabled = canSubmit,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("submit_publish_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    val pct = uploadProgress?.let { (it.coerceIn(0f, 1f) * 100).toInt() }
                    Text(
                        text = if (pct != null && pct < 100) {
                            "جاري رفع الكتاب... $pct%"
                        } else {
                            "جاري حفظ ونشر المنشور..."
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                } else {
                    Icon(Icons.Default.Publish, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${stringResource(id = R.string.publish_now)} (${currentUserProfile.handle})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

internal fun suggestBookTitleFromFileName(fileName: String): String {
    val withoutExt = fileName.replace(Regex("""\.(djvu|djv|pdf)$""", RegexOption.IGNORE_CASE), "")
    return withoutExt
        .replace('_', ' ')
        .replace('-', ' ')
        .replace(Regex("""\s+"""), " ")
        .trim()
        .take(120)
}

private fun formatBytesReadable(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(Locale.US, "%.2f GB", mb / 1024.0)
    } else {
        String.format(Locale.US, "%.1f MB", mb)
    }
}

package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.WarningAmber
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.DriveProbeResult
import com.example.data.GoogleDriveService
import com.example.data.MediaUtils
import com.example.model.ActivityTag
import com.example.model.UserProfile
import com.example.ui.components.Base64Image
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

private enum class ActivityVideoSourceMode {
    DIRECT_VIDEO,
    DRIVE_VIDEO
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PublishActivityScreen(
    currentUserProfile: UserProfile,
    isBusy: Boolean,
    uploadProgress: Float?,
    onBack: () -> Unit,
    onPublish: (
        title: String,
        description: String,
        activityTag: String,
        thumbnailBase64: String,
        videoFileName: String?,
        durationSeconds: Long?,
        videoChunkCount: Int,
        videoTempFile: File?,
        externalVideoUrl: String?,
        fileSizeBytes: Long?
    ) -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedTag by remember { mutableStateOf(ActivityTag.WORKSHOPS) }
    var sourceMode by remember { mutableStateOf(ActivityVideoSourceMode.DIRECT_VIDEO) }

    var thumbnailBase64 by remember { mutableStateOf<String?>(null) }
    var hasCustomThumb by remember { mutableStateOf(false) }

    var videoFileName by remember { mutableStateOf<String?>(null) }
    var durationSeconds by remember { mutableStateOf<Long?>(null) }
    var videoChunkCount by remember { mutableIntStateOf(0) }
    var videoTempFile by remember { mutableStateOf<File?>(null) }
    var videoFileSizeBytes by remember { mutableLongStateOf(0L) }

    var externalUrl by remember { mutableStateOf("") }
    var isProbingDrive by remember { mutableStateOf(false) }
    var driveProbeInfo by remember { mutableStateOf<DriveProbeResult?>(null) }
    var driveProbeError by remember { mutableStateOf<String?>(null) }
    var lastProbedDriveId by remember { mutableStateOf<String?>(null) }

    var isProcessingMedia by remember { mutableStateOf(false) }
    var mediaError by remember { mutableStateOf<String?>(null) }

    val isFolderLink = remember(externalUrl) { GoogleDriveService.isDriveFolderUrl(externalUrl) }
    val detectedDriveId = remember(externalUrl) { GoogleDriveService.extractDriveFileId(externalUrl) }
    val isExternalUrlValid = remember(externalUrl, isFolderLink) {
        val t = externalUrl.trim()
        !isFolderLink && (t.startsWith("https://") || t.startsWith("http://")) && t.length in 10..500
    }

    LaunchedEffect(sourceMode, detectedDriveId) {
        if (sourceMode != ActivityVideoSourceMode.DRIVE_VIDEO || detectedDriveId == null) {
            if (detectedDriveId == null) {
                driveProbeInfo = null
                driveProbeError = null
                lastProbedDriveId = null
            }
            return@LaunchedEffect
        }
        if (lastProbedDriveId == detectedDriveId && driveProbeInfo != null) return@LaunchedEffect
        delay(550L)
        isProbingDrive = true
        driveProbeError = null
        val res = GoogleDriveService.probeDriveVideoInfo(detectedDriveId)
        isProbingDrive = false
        lastProbedDriveId = detectedDriveId
        res.onSuccess { info ->
            driveProbeInfo = info
            if (!info.fileName.isNullOrBlank()) {
                videoFileName = info.fileName
                if (title.isBlank()) {
                    title = info.fileName.substringBeforeLast('.').replace('_', ' ').take(120)
                }
            }
            if ((info.fileSizeBytes ?: 0L) > 0L) {
                videoFileSizeBytes = info.fileSizeBytes!!
            }
            if (!info.coverPreviewBase64.isNullOrBlank() && !hasCustomThumb) {
                thumbnailBase64 = info.coverPreviewBase64
            }
        }.onFailure { err ->
            driveProbeInfo = null
            driveProbeError = err.localizedMessage
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessingMedia = true
            mediaError = null
            val res = MediaUtils.processVideoUri(context, uri)
            isProcessingMedia = false
            res.onSuccess { processed ->
                videoFileName = processed.fileName
                durationSeconds = processed.durationSeconds
                videoChunkCount = processed.chunkCount
                videoTempFile = processed.tempFile
                videoFileSizeBytes = processed.fileSizeBytes
                if (!hasCustomThumb) {
                    thumbnailBase64 = processed.thumbnailBase64
                }
                if (title.isBlank()) {
                    title = processed.fileName.substringBeforeLast('.').replace('_', ' ').take(120)
                }
            }.onFailure { err ->
                mediaError = err.localizedMessage ?: "تعذر قراءة ملف الفيديو"
            }
        }
    }

    val thumbPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessingMedia = true
            mediaError = null
            val res = MediaUtils.encodeImageUriToBase64(context, uri)
            isProcessingMedia = false
            res.onSuccess { b64 ->
                thumbnailBase64 = b64
                hasCustomThumb = true
            }.onFailure { err ->
                mediaError = err.localizedMessage ?: "تعذر معالجة الصورة المصغرة"
            }
        }
    }

    val hasValidSource = when (sourceMode) {
        ActivityVideoSourceMode.DIRECT_VIDEO -> videoTempFile != null && videoChunkCount > 0
        ActivityVideoSourceMode.DRIVE_VIDEO -> isExternalUrlValid
    }
    val canSubmit = title.isNotBlank() &&
        description.isNotBlank() &&
        hasValidSource &&
        !isBusy &&
        !isProcessingMedia

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("رفع فيديو نشاط") },
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !isBusy) {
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
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "الناشر: ${currentUserProfile.displayName} (${currentUserProfile.handle})",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = sourceMode == ActivityVideoSourceMode.DIRECT_VIDEO,
                    onClick = {
                        sourceMode = ActivityVideoSourceMode.DIRECT_VIDEO
                        mediaError = null
                    },
                    label = { Text("فيديو من الجهاز (150MB)") },
                    leadingIcon = {
                        Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    modifier = Modifier.weight(1f).testTag("mode_direct_video_chip")
                )
                FilterChip(
                    selected = sourceMode == ActivityVideoSourceMode.DRIVE_VIDEO,
                    onClick = {
                        sourceMode = ActivityVideoSourceMode.DRIVE_VIDEO
                        mediaError = null
                    },
                    label = { Text("رابط Drive / فيديو") },
                    leadingIcon = {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                    },
                    modifier = Modifier.weight(1f).testTag("mode_drive_video_chip")
                )
            }

            if (sourceMode == ActivityVideoSourceMode.DIRECT_VIDEO) {
                OutlinedButton(
                    onClick = {
                        videoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                        )
                    },
                    enabled = !isProcessingMedia && !isBusy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("pick_activity_video_btn")
                ) {
                    Icon(Icons.Default.VideoLibrary, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        if (videoFileName != null) "تغيير الفيديو المختار" else "اختيار فيديو نشاط من الاستوديو"
                    )
                }

                if (videoFileName != null && videoFileSizeBytes > 0L) {
                    val sizeMb = "%.1f MB".format(videoFileSizeBytes / (1024.0 * 1024.0))
                    val durStr = MediaUtils.formatDurationSeconds(durationSeconds ?: 0L)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "جاهز: $videoFileName • المدة $durStr • $sizeMb",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            } else {
                OutlinedTextField(
                    value = externalUrl,
                    onValueChange = { externalUrl = it },
                    label = { Text("رابط فيديو Google Drive أو رابط MP4 مباشر") },
                    placeholder = { Text("https://drive.google.com/file/d/.../view") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("activity_drive_url_input")
                )

                if (isFolderLink) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth().testTag("activity_drive_folder_warning")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "هذا رابط مجلد Drive! الصق رابط ملف الفيديو نفسه لتشغيله في التطبيق.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                } else if (detectedDriveId != null) {
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CloudQueue, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "تم التعرف على فيديو Google Drive تلقائياً",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (isProbingDrive) {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            } else {
                                driveProbeInfo?.let { info ->
                                    val sizeMb = info.fileSizeBytes?.let { "%.1f MB".format(it / (1024.0 * 1024.0)) }
                                    Text(
                                        text = listOfNotNull(info.fileName, sizeMb).joinToString(" • ").ifBlank { "الفيديو متاح للمشاهدة العامة" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                driveProbeError?.let { err ->
                                    Text(
                                        text = err,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (isProcessingMedia) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            mediaError?.let { err ->
                Text(
                    text = err,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            // Thumbnail preview + optional override
            thumbnailBase64?.let { thumb ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(14.dp))
                ) {
                    Base64Image(
                        base64 = thumb,
                        contentDescription = "صورة مصغرة للنشاط",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    thumbPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                enabled = !isProcessingMedia && !isBusy,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Image, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (hasCustomThumb) "تغيير الصورة المصغرة" else "اختيار صورة غلاف للفيديو (اختياري)")
            }

            OutlinedTextField(
                value = title,
                onValueChange = { if (it.length <= 120) title = it },
                label = { Text("عنوان النشاط") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("activity_title_input")
            )

            Text(
                text = "نوع النشاط",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ActivityTag.entries.forEach { tag ->
                    FilterChip(
                        selected = selectedTag == tag,
                        onClick = { selectedTag = tag },
                        label = { Text(tag.labelAr) }
                    )
                }
            }

            OutlinedTextField(
                value = description,
                onValueChange = { if (it.length <= 1500) description = it },
                label = { Text("تفاصيل النشاط والفعالية") },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("activity_desc_input")
            )

            if (isBusy) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (uploadProgress != null) {
                        LinearProgressIndicator(
                            progress = { uploadProgress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "جاري رفع الفيديو... ${(uploadProgress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "جاري نشر النشاط...",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Button(
                onClick = {
                    val finalThumb = thumbnailBase64 ?: MediaUtils.generateActivityVideoCoverBase64(
                        title = title,
                        tagLabel = selectedTag.labelAr
                    )
                    onPublish(
                        title.trim(),
                        description.trim(),
                        selectedTag.labelAr,
                        finalThumb,
                        videoFileName,
                        durationSeconds,
                        if (sourceMode == ActivityVideoSourceMode.DIRECT_VIDEO) videoChunkCount else 0,
                        if (sourceMode == ActivityVideoSourceMode.DIRECT_VIDEO) videoTempFile else null,
                        if (sourceMode == ActivityVideoSourceMode.DRIVE_VIDEO) externalUrl.trim() else null,
                        videoFileSizeBytes.takeIf { it > 0L }
                    )
                },
                enabled = canSubmit,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("submit_activity_btn")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("نشر النشاط للجميع", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

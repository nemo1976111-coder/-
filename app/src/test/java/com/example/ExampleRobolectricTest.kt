package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import com.example.data.DjvuRenderTier
import com.example.data.VaultStats
import com.example.data.MediaUtils
import com.example.model.ActivityVideo
import com.example.model.AttachmentType
import com.example.model.BookCategory
import com.example.model.BookPost
import com.example.model.LibraryThemePreset
import com.example.model.UiState
import com.example.model.UserProfile
import com.example.ui.components.BookPostCard
import com.example.ui.screens.ActivitiesScreen
import com.example.ui.screens.DinoGameScreen
import com.example.ui.screens.FeedScreen
import com.example.ui.screens.NesEmulatorScreen
import com.example.ui.screens.PdfViewerScreen
import com.example.ui.screens.ProfileScreen
import com.example.ui.screens.PublishActivityScreen
import com.example.ui.screens.PublishPostScreen
import com.example.ui.theme.GhazaliyaLibraryTheme
import com.example.viewmodel.PdfViewerState
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("مكتبتي", appName)
  }

  @Test
  fun djvuViewer_displaysRenderedPagesBoostsActiveTo200DpiPrefetchesAndClosesCleanly() {
    val dummyFile = File.createTempFile("viewer_test", ".djvu")
    val renderedPages = mutableListOf<Pair<Int, DjvuRenderTier>>()
    var closed = false

    val fakeSession = object : MediaUtils.BookPageRenderer {
      override val pageCount: Int = 3
      override suspend fun renderPage(pageIndex: Int): Bitmap? =
        renderPage(pageIndex, DjvuRenderTier.BOOSTED_200)

      override suspend fun renderPage(pageIndex: Int, tier: DjvuRenderTier): Bitmap? {
        renderedPages.add(pageIndex to tier)
        return Bitmap.createBitmap(120, 160, Bitmap.Config.RGB_565).apply {
          eraseColor(when (pageIndex) {
            0 -> Color.BLUE
            1 -> Color.GREEN
            else -> Color.MAGENTA
          })
        }
      }
      override fun close() {
        closed = true
      }
    }

    try {
      composeTestRule.setContent {
        MaterialTheme {
          var showViewer by remember { mutableStateOf(true) }
          if (showViewer) {
            PdfViewerScreen(
              state = PdfViewerState(
                postTitle = "نهج البلاغة",
                pdfFile = dummyFile,
                pageCount = 3
              ),
              onClose = { showViewer = false },
              sessionFactory = { fakeSession }
            )
          }
        }
      }
      composeTestRule.waitForIdle()

      composeTestRule.onNodeWithText("نهج البلاغة").assertIsDisplayed()
      composeTestRule.onNodeWithTag("pdf_page_counter", useUnmergedTree = true).assertTextEquals("صفحة 1 من 3")
      composeTestRule.onNodeWithTag("pdf_page_image").assertIsDisplayed()
      composeTestRule.onNodeWithTag("pdf_swipe_hint", useUnmergedTree = true).assertIsDisplayed()
      composeTestRule.onNodeWithTag("pdf_prev_btn").assertDoesNotExist()
      composeTestRule.onNodeWithTag("pdf_next_btn").assertDoesNotExist()

      // Active page 0 boosted to 200 DPI; neighbor page 1 prefetched cleanly at 110 DPI
      assertTrue(renderedPages.contains(0 to DjvuRenderTier.BOOSTED_200))
      assertTrue(renderedPages.contains(1 to DjvuRenderTier.FAST_PREVIEW))

      // Swipe to page 2 -> instant 110 DPI display then automatic 200 DPI upgrade + prefetch page 3
      composeTestRule.onNodeWithTag("pdf_pager").performTouchInput { swipeLeft() }
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("pdf_page_counter", useUnmergedTree = true).assertTextEquals("صفحة 2 من 3")
      composeTestRule.onNodeWithTag("pdf_page_image").assertIsDisplayed()
      assertTrue(renderedPages.contains(1 to DjvuRenderTier.BOOSTED_200))
      assertTrue(renderedPages.contains(2 to DjvuRenderTier.FAST_PREVIEW))

      // Swipe to page 3 -> boosts page 3
      composeTestRule.onNodeWithTag("pdf_pager").performTouchInput { swipeLeft() }
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("pdf_page_counter", useUnmergedTree = true).assertTextEquals("صفحة 3 من 3")
      assertTrue(renderedPages.contains(2 to DjvuRenderTier.BOOSTED_200))

      val rendersBeforeReturnToPage2 = renderedPages.size
      // Swipe back to page 2 -> already cached at BOOSTED_200 within 3-page LRU window (0 extra renders!)
      composeTestRule.onNodeWithTag("pdf_pager").performTouchInput { swipeRight() }
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("pdf_page_counter", useUnmergedTree = true).assertTextEquals("صفحة 2 من 3")
      assertEquals(rendersBeforeReturnToPage2, renderedPages.size)

      // Close viewer and assert session is disposed cleanly
      composeTestRule.onNodeWithTag("close_pdf_btn").performClick()
      composeTestRule.waitForIdle()
      assertTrue("BookPageRenderer should close cleanly when viewer closes", closed)
    } finally {
      dummyFile.delete()
    }
  }

  @Test
  fun djvuViewer_isMinimalWithoutComplexMenusAndShowsPageCountOnly() {
    val dummyFile = File.createTempFile("viewer_800", ".djvu")
    val renderedTiers = mutableListOf<Pair<Int, DjvuRenderTier>>()

    val fake800Session = object : MediaUtils.BookPageRenderer {
      override val pageCount: Int = 800
      override val isDjvuDocument: Boolean = true

      override suspend fun renderPage(pageIndex: Int): Bitmap? =
        renderPage(pageIndex, DjvuRenderTier.BOOSTED_200)

      override suspend fun renderPage(pageIndex: Int, tier: DjvuRenderTier): Bitmap? {
        renderedTiers.add(pageIndex to tier)
        return Bitmap.createBitmap(100, 140, Bitmap.Config.RGB_565).apply {
          eraseColor(Color.WHITE)
        }
      }

      override fun close() {}
    }

    try {
      composeTestRule.setContent {
        MaterialTheme {
          PdfViewerScreen(
            state = PdfViewerState(
              postTitle = "نهج البلاغة",
              pdfFile = dummyFile,
              pageCount = 800
            ),
            onClose = {},
            sessionFactory = { fake800Session }
          )
        }
      }
      composeTestRule.waitForIdle()

      composeTestRule.onNodeWithTag("pdf_page_counter", useUnmergedTree = true).assertTextEquals("صفحة 1 من 800")
      composeTestRule.onNodeWithText("1 / 800").assertIsDisplayed()
      composeTestRule.onNodeWithTag("pdf_page_image").assertIsDisplayed()

      // Complex menus / quality pickers / jump dialogs were intentionally removed
      composeTestRule.onNodeWithTag("pdf_quality_btn").assertDoesNotExist()
      composeTestRule.onNodeWithTag("pdf_color_mode_btn").assertDoesNotExist()
      composeTestRule.onNodeWithTag("djvu_info_btn").assertDoesNotExist()
      composeTestRule.onNodeWithTag("pdf_page_jump_btn").assertDoesNotExist()
      composeTestRule.onNodeWithTag("pdf_page_slider").assertDoesNotExist()

      // Automatic booster & lightweight neighbor prefetch
      assertTrue(renderedTiers.contains(0 to DjvuRenderTier.BOOSTED_200))
      assertTrue(renderedTiers.contains(1 to DjvuRenderTier.FAST_PREVIEW))
    } finally {
      dummyFile.delete()
    }
  }

  @Test
  fun mediaUtils_enhanceAndPackForMemoryConvertsToRgb565AndCapsDimensions() {
    val largeRaw = Bitmap.createBitmap(2400, 3200, Bitmap.Config.ARGB_8888)
    try {
      largeRaw.eraseColor(Color.WHITE)
      val packed = MediaUtils.enhanceAndPackForMemory(
        source = largeRaw,
        maxDim = DjvuRenderTier.BOOSTED_200.maxDimPx,
        applyCrispBoost = true
      )
      try {
        assertEquals(Bitmap.Config.RGB_565, packed.config)
        assertEquals(1200, packed.width)
        assertEquals(1600, packed.height)
        // RGB_565 uses 2 bytes/pixel (50% RAM of ARGB_8888)
        assertEquals(1200 * 1600 * 2, packed.byteCount)
      } finally {
        packed.recycle()
      }
    } finally {
      if (!largeRaw.isRecycled) largeRaw.recycle()
    }
  }

  @Test
  fun mediaUtils_boostsLowDpi50PageOnDeviceWithSharpenAndRgb565() {
    // Simulate a compact 50 DPI scan stored in Firestore (400 x 560 px)
    val lowRes50Dpi = Bitmap.createBitmap(400, 560, Bitmap.Config.ARGB_8888)
    try {
      lowRes50Dpi.eraseColor(Color.WHITE)
      for (x in 150 until 250) {
        for (y in 200 until 320) {
          lowRes50Dpi.setPixel(x, y, Color.DKGRAY)
        }
      }
      val boosted = MediaUtils.enhanceAndPackForMemory(
        source = lowRes50Dpi,
        maxDim = DjvuRenderTier.BOOSTED_200.maxDimPx,
        applyCrispBoost = true,
        minDim = DjvuRenderTier.BOOSTED_200.minDimPx
      )
      try {
        assertEquals(Bitmap.Config.RGB_565, boosted.config)
        assertEquals(1440, boosted.height)
        assertEquals(1029, boosted.width)
        assertEquals(1029 * 1440 * 2, boosted.byteCount)
      } finally {
        boosted.recycle()
      }
    } finally {
      if (!lowRes50Dpi.isRecycled) lowRes50Dpi.recycle()
    }
  }

  @Test
  fun djvuViewer_showsArabicErrorWhenFileCorruptedOrPageNull() {
    val brokenFile = File.createTempFile("broken_book", ".djvu")
    val failingSession = object : MediaUtils.BookPageRenderer {
      override val pageCount: Int = 1
      override suspend fun renderPage(pageIndex: Int): Bitmap? = null
      override fun close() {}
    }

    try {
      composeTestRule.setContent {
        MaterialTheme {
          PdfViewerScreen(
            state = PdfViewerState(
              postTitle = "ملف تالف",
              pdfFile = brokenFile,
              pageCount = 1
            ),
            onClose = {},
            sessionFactory = { failingSession }
          )
        }
      }
      composeTestRule.waitForIdle()

      composeTestRule.onNodeWithTag("pdf_render_error")
        .assertIsDisplayed()
        .assertTextEquals("تعذر عرض هذه الصفحة أو تنسيق الملف غير صالح")
    } finally {
      brokenFile.delete()
    }
  }

  @Test
  fun djvuViewer_showsDownloadAndEncryptProgress() {
    composeTestRule.setContent {
      MaterialTheme {
        PdfViewerScreen(
          state = PdfViewerState(
            postTitle = "نهج البلاغة",
            isLoading = true,
            progress = 0.65f
          ),
          onClose = {}
        )
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("pdf_loading_progress").assertIsDisplayed()
    composeTestRule.onNodeWithText("جاري تجهيز الكتاب وتشفيره... 65%").assertIsDisplayed()
  }

  @Test
  fun bookPostCard_showsDjvuBadgeAndOpenButton() {
    val samplePost = BookPost(
      id = "p1",
      authorId = "u2",
      publisherName = "نيمو",
      publisherHandle = "@nemo_7780",
      title = "نهج البلاغة",
      bookAuthor = "الشريف الرضي",
      category = BookCategory.LITERATURE_NOVELS.labelAr,
      synopsis = "كتاب أدبي وبلاغي شامل",
      attachmentType = AttachmentType.PDF.name,
      previewBase64 = "",
      pdfFileName = "nahj_al_balagha.djvu",
      pdfPageCount = 800,
      pdfChunkCount = 12
    )

    composeTestRule.setContent {
      MaterialTheme {
        BookPostCard(
          post = samplePost,
          currentUserId = "u1",
          isLiked = false,
          isSavedInAnyList = false,
          isFollowingAuthor = false,
          onLikeClick = {},
          onCommentClick = {},
          onSaveClick = {},
          onFollowClick = {},
          onPublisherClick = {},
          onImageClick = {},
          onOpenPdfClick = {}
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("DjVu • 800 صفحة").assertIsDisplayed()
    composeTestRule.onNodeWithText("فتح وقراءة الكتاب DjVu").assertIsDisplayed()
  }

  @Test
  fun publishPostScreen_showsDjvuDirectPickerAndParallelUploadProgress() {
    val sampleProfile = UserProfile(
      id = "u1",
      userId = "u1",
      displayName = "طالب متفوق",
      handle = "@student1"
    )

    composeTestRule.setContent {
      MaterialTheme {
        PublishPostScreen(
          currentUserProfile = sampleProfile,
          isBusy = true,
          uploadProgress = 0.42f,
          onBack = {},
          onPublish = { _, _, _, _, _, _, _, _, _, _, _, _ -> }
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("PDF / DjVu مباشر (150MB)").assertIsDisplayed()
    composeTestRule.onNodeWithText("اختيار ملف PDF أو DjVu (حتى 150 ميجابايت)").assertIsDisplayed()
    composeTestRule.onNodeWithText("جاري الرفع المتوازي السريع... 42%", substring = true).assertIsDisplayed()
    composeTestRule.onNodeWithTag("submit_publish_button").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithText("جاري رفع الكتاب... 42%").assertIsDisplayed()
  }

  @Test
  fun bookPostCard_showsPdfBadgeAndDrivePdfMetadata() {
    val pdfPost = BookPost(
      id = "p_pdf",
      authorId = "u2",
      publisherName = "نيمو",
      publisherHandle = "@nemo_7780",
      title = "ميكانيكا الكم",
      bookAuthor = "د. علي",
      category = BookCategory.SCIENCE_PHYSICS.labelAr,
      synopsis = "مقدمة مبسطة في ميكانيكا الكم",
      attachmentType = AttachmentType.PDF.name,
      previewBase64 = "",
      pdfFileName = "quantum_intro.pdf",
      pdfPageCount = 42,
      pdfChunkCount = 4
    )

    val drivePdfPost = BookPost(
      id = "p_drive",
      authorId = "u2",
      publisherName = "نيمو",
      publisherHandle = "@nemo_7780",
      title = "أصول الفيزياء",
      bookAuthor = "د. سامي",
      category = BookCategory.SCIENCE_PHYSICS.labelAr,
      synopsis = "كتاب مرجعي عبر Google Drive",
      attachmentType = AttachmentType.PDF.name,
      previewBase64 = "",
      pdfFileName = "physics_origins.pdf",
      pdfPageCount = 120,
      driveFileId = "1AbCdEfGhIjKlMnOpQrStUvWxYz0123",
      externalPdfUrl = "https://drive.google.com/file/d/1AbCdEfGhIjKlMnOpQrStUvWxYz0123/view",
      fileSizeBytes = 45L * 1024L * 1024L
    )

    composeTestRule.setContent {
      MaterialTheme {
        androidx.compose.foundation.layout.Column(
          modifier = androidx.compose.ui.Modifier.verticalScroll(rememberScrollState())
        ) {
          BookPostCard(
            post = pdfPost,
            currentUserId = "u1",
            isLiked = false,
            isSavedInAnyList = false,
            isFollowingAuthor = false,
            onLikeClick = {},
            onCommentClick = {},
            onSaveClick = {},
            onFollowClick = {},
            onPublisherClick = {},
            onImageClick = {},
            onOpenPdfClick = {}
          )
          BookPostCard(
            post = drivePdfPost,
            currentUserId = "u1",
            isLiked = false,
            isSavedInAnyList = false,
            isFollowingAuthor = false,
            onLikeClick = {},
            onCommentClick = {},
            onSaveClick = {},
            onFollowClick = {},
            onPublisherClick = {},
            onImageClick = {},
            onOpenPdfClick = {}
          )
        }
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("PDF • 42 صفحة").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithText("Drive • PDF • 120 ص • 45.0 MB").performScrollTo().assertIsDisplayed()
  }

  @Test
  fun publishPostScreen_driveModeWarnsOnFolderLinksAndPublishesWithAutoCover() {
    val sampleProfile = UserProfile(
      id = "u1",
      userId = "u1",
      displayName = "مشرف",
      handle = "@admin1"
    )
    var publishedTitle: String? = null
    var publishedUrl: String? = null
    var publishedPreviewLen = 0

    composeTestRule.setContent {
      MaterialTheme {
        PublishPostScreen(
          currentUserProfile = sampleProfile,
          isBusy = false,
          onBack = {},
          onPublish = { title, _, _, _, _, previewB64, _, _, _, _, externalUrl, _ ->
            publishedTitle = title
            publishedPreviewLen = previewB64.length
            publishedUrl = externalUrl
          }
        )
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithText("رابط Google Drive (بلا حدود)").performClick()
    composeTestRule.waitForIdle()

    // Folder link triggers warning and disables publish
    composeTestRule.onNodeWithTag("external_pdf_url_input")
      .performTextInput("https://drive.google.com/drive/folders/1FolderId999")
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("drive_folder_warning").assertIsDisplayed()

    // Valid Drive file link activates probe card & allows publishing with auto cover
    composeTestRule.onNodeWithTag("external_pdf_url_input")
      .performTextReplacement("https://drive.google.com/file/d/1AbCdEfGhIjKlMnOpQrStUvWxYz0123/view")
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("drive_probe_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("fetch_drive_details_btn").assertIsDisplayed()

    composeTestRule.onNodeWithTag("publish_title_input").performScrollTo().performTextInput("كتاب فيزياء")
    composeTestRule.onNodeWithTag("publish_author_input").performScrollTo().performTextInput("د. أحمد")
    composeTestRule.onNodeWithTag("publish_synopsis_input").performScrollTo().performTextInput("ملخص شامل للكتاب")

    composeTestRule.onNodeWithTag("submit_publish_button")
      .performScrollTo()
      .assertIsEnabled()
      .performClick()
    composeTestRule.waitForIdle()

    assertEquals("كتاب فيزياء", publishedTitle)
    assertEquals("https://drive.google.com/file/d/1AbCdEfGhIjKlMnOpQrStUvWxYz0123/view", publishedUrl)
    assertTrue("Auto-generated Drive cover should be non-empty", publishedPreviewLen > 100)
  }

  @Test
  fun mediaUtils_generatesValidAutoBookCoverBitmap() {
    val coverB64 = MediaUtils.generateBookCoverPreviewBase64(
      title = "تاريخ العلوم",
      author = "جورج سارتون",
      formatLabel = "Drive • PDF"
    )
    assertTrue(coverB64.length in 200..400_000)
    val bmp = MediaUtils.decodeBase64ToBitmap(coverB64)
    assertTrue(bmp != null && bmp.width == 640 && bmp.height == 400)
    bmp?.recycle()
  }

  @Test
  fun streamingUploadPipeline_preservesAllChunksByteForByteWithConcurrentWorkers() = kotlinx.coroutines.runBlocking {
    val tmp = File.createTempFile("stream_test", ".djvu")
    try {
      // 1.3 MB synthetic payload -> 3 chunks (with 555KB RAW_CHUNK_BYTES)
      val original = ByteArray(1_300_000) { i -> ((i * 31) and 0xFF).toByte() }
      tmp.writeBytes(original)

      val received = java.util.concurrent.ConcurrentHashMap<Int, ByteArray>()
      val progressReports = java.util.Collections.synchronizedList(mutableListOf<Float>())

      MediaUtils.streamPdfChunksInBatches(
        file = tmp,
        batchSize = 2,
        parallelWorkers = 3,
        totalChunks = 3,
        onProgress = { progressReports.add(it) }
      ) { batch ->
        batch.forEach { (index, b64) ->
          received[index] = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
        }
      }

      assertEquals(3, received.size)
      val reassembled = java.io.ByteArrayOutputStream()
      for (idx in 0 until 3) {
        reassembled.write(received[idx]!!)
      }
      assertTrue(original.contentEquals(reassembled.toByteArray()))
      assertEquals(1.0f, progressReports.last(), 0.001f)
    } finally {
      tmp.delete()
    }
  }

  @Test
  fun uploadBenchmark_1000Page5MbDjvuInspectsAndStreamsWithinFirestoreLimits() = kotlinx.coroutines.runBlocking {
    val tmp1000 = File.createTempFile("book_1000_pages", ".djvu")
    try {
      // Build a ~5 MB 1,000-page bundled DJVM file (~5 KB per page, typical 50-100 DPI DjVu book)
      val out = java.io.ByteArrayOutputStream(5_200_000)
      fun writeChunk(id: String, payload: ByteArray) {
        out.write(id.toByteArray(Charsets.US_ASCII))
        val sz = payload.size
        out.write((sz ushr 24) and 0xFF)
        out.write((sz ushr 16) and 0xFF)
        out.write((sz ushr 8) and 0xFF)
        out.write(sz and 0xFF)
        out.write(payload)
        if ((sz and 1) != 0) out.write(0)
      }
      out.write("AT&TFORM\u0000\u0000\u0000\u0000DJVM".toByteArray(Charsets.US_ASCII))
      writeChunk("DIRM", byteArrayOf(0x81.toByte(), 0x03, 0xE8.toByte()))
      writeChunk("FORM", "DJVIINFO\u0000\u0000\u0000\u0004ABCD".toByteArray(Charsets.US_ASCII))

      val pagePayload = ByteArray(5000).also { buf ->
        "DJVUINFO\u0000\u0000\u0000\u00041234Sjbz\u0000\u0000\u0000\u0004WXYZ"
          .toByteArray(Charsets.US_ASCII)
          .copyInto(buf, destinationOffset = 0)
      }
      repeat(1000) {
        writeChunk("FORM", pagePayload)
      }
      val rawBytes = out.toByteArray()
      tmp1000.writeBytes(rawBytes)

      val tInspectStart = System.nanoTime()
      val info = MediaUtils.inspectDjvuContainer(tmp1000)
      val inspectMs = (System.nanoTime() - tInspectStart) / 1_000_000.0

      assertEquals(1000, info.pageCount)
      assertTrue(info.pageCount <= 5000) // Within firestore.rules limit
      assertTrue(info.isBundledMultiPage)
      assertTrue(info.hasSharedDict)
      assertTrue(info.hasJb2Layer)

      val expectedChunks = ((rawBytes.size.toLong() + MediaUtils.RAW_CHUNK_BYTES - 1L) / MediaUtils.RAW_CHUNK_BYTES).toInt()
      assertTrue(expectedChunks in 8..12) // ~5 MB -> 9-10 chunks
      assertTrue(expectedChunks <= 320) // Within firestore.rules limit

      val batchCount = java.util.concurrent.atomic.AtomicInteger(0)
      val chunkSizes = java.util.Collections.synchronizedList(mutableListOf<Int>())
      val received = java.util.concurrent.ConcurrentHashMap<Int, ByteArray>()

      val tStreamStart = System.nanoTime()
      MediaUtils.streamPdfChunksInBatches(
        file = tmp1000,
        batchSize = 2,
        parallelWorkers = 3,
        totalChunks = expectedChunks
      ) { batch ->
        batchCount.incrementAndGet()
        batch.forEach { (idx, b64) ->
          assertTrue("Base64 chunk must stay <= 750000 Firestore rule limit", b64.length <= 750_000)
          chunkSizes.add(b64.length)
          received[idx] = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
        }
      }
      val streamMs = (System.nanoTime() - tStreamStart) / 1_000_000.0

      assertEquals(expectedChunks, received.size)
      assertEquals((expectedChunks + 1) / 2, batchCount.get())

      val reassembled = java.io.ByteArrayOutputStream(rawBytes.size)
      for (i in 0 until expectedChunks) {
        reassembled.write(received[i]!!)
      }
      assertTrue(rawBytes.contentEquals(reassembled.toByteArray()))

      println(
        "BENCHMARK_1000P: bytes=${rawBytes.size}, pages=${info.pageCount}, " +
          "chunks=$expectedChunks, batches=${batchCount.get()}, " +
          "inspectMs=${"%.2f".format(inspectMs)}, streamEncodeMs=${"%.2f".format(streamMs)}"
      )
    } finally {
      tmp1000.delete()
    }
  }

  @Test
  fun feedScreen_hidesPublishFabForReadersAndShowsForAdminOnly() {
    var canPublishState by mutableStateOf(false)

    composeTestRule.setContent {
      MaterialTheme {
        FeedScreen(
          postsState = UiState.Success(emptyList()),
          selectedCategory = null,
          currentUserId = "user1",
          likedPostIds = emptySet(),
          followingIds = emptySet(),
          collections = emptyList(),
          vaultBookIds = emptySet(),
          downloadingVaultIds = emptySet(),
          onSelectCategory = {},
          onPublishClick = {},
          onLikeClick = {},
          onCommentClick = {},
          onSaveClick = {},
          onFollowClick = {},
          onPublisherClick = {},
          onImageClick = {},
          onOpenPdfClick = {},
          onDownloadEncryptedClick = {},
          onDeleteClick = {},
          canPublish = canPublishState
        )
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithText("مكتبتي").assertIsDisplayed()
    composeTestRule.onNodeWithTag("publish_fab").assertDoesNotExist()

    canPublishState = true
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("publish_fab").assertIsDisplayed()
  }

  @Test
  fun profileScreen_opensUnderscoreGlitchDialogAfter5IntermittentTapsOnVersionAndSubmitsCode() {
    val sampleProfile = UserProfile(
      id = "u1",
      userId = "u1",
      displayName = "قارئ",
      handle = "@reader1"
    )
    var submittedCode: String? = null
    var isAdmin by mutableStateOf(false)

    composeTestRule.setContent {
      MaterialTheme {
        ProfileScreen(
          profile = sampleProfile,
          allPosts = emptyList(),
          likedPostIds = emptySet(),
          collections = emptyList(),
          vaultBookIds = emptySet(),
          vaultStats = VaultStats(),
          downloadingVaultIds = emptySet(),
          onEditProfile = {},
          onSignOut = {},
          onLikeClick = {},
          onCommentClick = {},
          onSaveClick = {},
          onImageClick = {},
          onOpenPdfClick = {},
          onDownloadEncryptedClick = {},
          onDeleteClick = {},
          isLibraryAdmin = isAdmin,
          onClaimAdmin = { code, onResult ->
            submittedCode = code
            isAdmin = true
            onResult(true)
          }
        )
      }
    }
    composeTestRule.waitForIdle()

    val versionNode = composeTestRule.onNodeWithTag("app_version_tap_target")
    versionNode.assertIsDisplayed()
    composeTestRule.onNodeWithText("الإصدار ____.__").assertIsDisplayed()
    composeTestRule.onNodeWithText("الإصدار ${BuildConfig.VERSION_NAME}").assertDoesNotExist()

    // 4 taps must NOT open the glitch dialog
    repeat(4) {
      versionNode.performClick()
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("glitch_dialog_title").assertDoesNotExist()

    // 5th tap opens the all-underscores glitch dialog
    versionNode.performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("glitch_dialog_title").assertIsDisplayed()
    composeTestRule.onNodeWithText("____________________").assertIsDisplayed()
    composeTestRule.onNodeWithText("________ ____ ______").assertIsDisplayed()
    composeTestRule.onNodeWithText("______").assertIsDisplayed()
    composeTestRule.onNodeWithText("___").assertIsDisplayed()

    // Wrong code stays in dialog and triggers underscore error
    composeTestRule.onNodeWithTag("glitch_admin_code_input").performTextInput("WRONG")
    composeTestRule.onNodeWithTag("glitch_admin_confirm_btn").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("glitch_dialog_title").assertIsDisplayed()
    composeTestRule.onNodeWithText("________").assertIsDisplayed()

    // Correct code NEMO_7780 claims admin, closes dialog, and reveals admin badge
    composeTestRule.onNodeWithTag("glitch_admin_cancel_btn").performClick()
    composeTestRule.waitForIdle()
    repeat(5) { versionNode.performClick() }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("glitch_admin_code_input").performTextInput("NEMO_7780")
    composeTestRule.onNodeWithTag("glitch_admin_confirm_btn").performClick()
    composeTestRule.waitForIdle()

    assertEquals("NEMO_7780", submittedCode)
    composeTestRule.onNodeWithTag("glitch_dialog_title").assertDoesNotExist()
    composeTestRule.onNodeWithTag("user_badge_sys_publisher").assertIsDisplayed()
  }

  @Test
  fun activitiesScreen_hidesUploadFabFromManualUsersAndShowsVideosToWatch() {
    val sampleActivities = listOf(
      ActivityVideo(
        id = "act_1",
        authorId = "admin1",
        publisherName = "إدارة مكتبتي",
        publisherHandle = "@admin",
        title = "معرض العلوم والابتكار",
        description = "تغطية مصورة لمشاريع الطلبة العلمية.",
        activityTag = "معارض",
        thumbnailBase64 = MediaUtils.generateActivityVideoCoverBase64("معرض العلوم", "معارض"),
        durationSeconds = 135L,
        fileSizeBytes = 12L * 1024L * 1024L
      )
    )
    var canPublish by mutableStateOf(false)
    var watchedId: String? = null

    composeTestRule.setContent {
      MaterialTheme {
        ActivitiesScreen(
          activitiesState = UiState.Success(sampleActivities),
          selectedTag = null,
          currentUserId = "reader1",
          likedActivityIds = emptySet(),
          canPublish = canPublish,
          onSelectTag = {},
          onPublishActivityClick = {},
          onWatchActivityClick = { watchedId = it.id },
          onLikeActivityClick = {},
          onDeleteActivityClick = {}
        )
      }
    }
    composeTestRule.waitForIdle()

    // Regular user (المانوالز) sees the activity video and can watch it, but does NOT see upload FAB
    composeTestRule.onNodeWithTag("publish_activity_fab").assertDoesNotExist()
    composeTestRule.onNodeWithText("معرض العلوم والابتكار").assertIsDisplayed()
    composeTestRule.onNodeWithText("02:15").assertIsDisplayed()
    composeTestRule.onNodeWithTag("watch_activity_act_1").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    assertEquals("act_1", watchedId)

    // When toggled to Admin, upload FAB appears
    canPublish = true
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("publish_activity_fab").assertIsDisplayed()
  }

  @Test
  fun publishActivityScreen_driveModeWarnsOnFoldersAndPublishesVideoLink() {
    val sampleProfile = UserProfile(
      id = "admin1",
      userId = "admin1",
      displayName = "مشرف",
      handle = "@admin1"
    )
    var publishedTitle: String? = null
    var publishedExternalUrl: String? = null
    var publishedThumbLen = 0

    composeTestRule.setContent {
      MaterialTheme {
        PublishActivityScreen(
          currentUserProfile = sampleProfile,
          isBusy = false,
          uploadProgress = null,
          onBack = {},
          onPublish = { title, _, _, thumb, _, _, _, _, externalUrl, _ ->
            publishedTitle = title
            publishedExternalUrl = externalUrl
            publishedThumbLen = thumb.length
          }
        )
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("mode_drive_video_chip").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("activity_drive_url_input")
      .performTextInput("https://drive.google.com/drive/folders/1FolderIdXYZ")
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("activity_drive_folder_warning").assertIsDisplayed()

    val validDriveUrl = "https://drive.google.com/file/d/1ActivityVideoId9988/view"
    composeTestRule.onNodeWithTag("activity_drive_url_input").performTextReplacement(validDriveUrl)
    composeTestRule.onNodeWithTag("activity_title_input").performTextInput("ندوة الفيزياء التطبيقية")
    composeTestRule.onNodeWithTag("activity_desc_input").performTextInput("ملخص مرئي للندوة العلمية الأسبوعية.")
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("submit_activity_btn").performScrollTo().performClick()
    assertEquals("ندوة الفيزياء التطبيقية", publishedTitle)
    assertEquals(validDriveUrl, publishedExternalUrl)
    assertTrue(publishedThumbLen > 100)
  }

  @Test
  fun profileScreen_secretDialogSupportsResignThemeCodesAndDinoUnlock() {
    val sampleProfile = UserProfile(
      id = "u1",
      userId = "u1",
      displayName = "عضو",
      handle = "@member1"
    )
    var isAdmin by mutableStateOf(true)
    var activeTheme by mutableStateOf(LibraryThemePreset.DEFAULT)
    var dinoUnlocked by mutableStateOf(false)
    var observedPrimaryColor: androidx.compose.ui.graphics.Color? = null

    composeTestRule.setContent {
      GhazaliyaLibraryTheme(themePreset = activeTheme, darkTheme = false) {
        observedPrimaryColor = MaterialTheme.colorScheme.primary
        ProfileScreen(
          profile = sampleProfile,
          allPosts = emptyList(),
          likedPostIds = emptySet(),
          collections = emptyList(),
          vaultBookIds = emptySet(),
          vaultStats = VaultStats(),
          downloadingVaultIds = emptySet(),
          onEditProfile = {},
          onSignOut = {},
          onLikeClick = {},
          onCommentClick = {},
          onSaveClick = {},
          onImageClick = {},
          onOpenPdfClick = {},
          onDownloadEncryptedClick = {},
          onDeleteClick = {},
          isLibraryAdmin = isAdmin,
          onClaimAdmin = { _, onResult ->
            isAdmin = true
            onResult(true)
          },
          onResignAdmin = { onResult ->
            isAdmin = false
            onResult(true)
          },
          onApplyThemePreset = { preset -> activeTheme = preset },
          onUnlockDinoTab = { dinoUnlocked = true }
        )
      }
    }
    composeTestRule.waitForIdle()
    val defaultPrimary = observedPrimaryColor
    composeTestRule.onNodeWithTag("user_badge_sys_publisher").assertIsDisplayed()

    val versionNode = composeTestRule.onNodeWithTag("app_version_tap_target")

    // 1) NEEMO- steps down from admin
    versionNode.performScrollTo()
    repeat(5) { versionNode.performClick() }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("glitch_admin_code_input").performTextInput("NEEMO-")
    composeTestRule.onNodeWithTag("glitch_admin_confirm_btn").performClick()
    composeTestRule.waitForIdle()
    assertEquals(false, isAdmin)
    composeTestRule.onNodeWithTag("user_badge_sys_publisher").assertDoesNotExist()

    // 2) FF70FF switches to Orchid Silk palette
    repeat(5) { versionNode.performClick() }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("glitch_admin_code_input").performTextInput("FF70FF")
    composeTestRule.onNodeWithTag("glitch_admin_confirm_btn").performClick()
    composeTestRule.waitForIdle()
    assertEquals(LibraryThemePreset.ORCHID_SILK, activeTheme)
    val orchidPrimary = observedPrimaryColor
    assertTrue(orchidPrimary != defaultPrimary)

    // 3) CC67CC switches to distinct Velvet Iris palette
    repeat(5) { versionNode.performClick() }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("glitch_admin_code_input").performTextInput("CC67CC")
    composeTestRule.onNodeWithTag("glitch_admin_confirm_btn").performClick()
    composeTestRule.waitForIdle()
    assertEquals(LibraryThemePreset.VELVET_IRIS, activeTheme)
    val irisPrimary = observedPrimaryColor
    assertTrue(irisPrimary != orchidPrimary && irisPrimary != defaultPrimary)

    // 4) DINO _66 unlocks Dino Runner tab
    repeat(5) { versionNode.performClick() }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("glitch_admin_code_input").performTextInput("DINO _66")
    composeTestRule.onNodeWithTag("glitch_admin_confirm_btn").performClick()
    composeTestRule.waitForIdle()
    assertTrue(dinoUnlocked)
  }

  @Test
  fun dinoGameScreen_rendersPlayableRunnerWithScoreJumpDuckAndStartButton() {
    composeTestRule.setContent {
      GhazaliyaLibraryTheme {
        DinoGameScreen()
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("dino_game_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("dino_score_text").assertIsDisplayed()
    composeTestRule.onNodeWithTag("dino_game_canvas").assertIsDisplayed()
    composeTestRule.onNodeWithTag("dino_start_button").assertIsDisplayed().performClick()
    composeTestRule.waitForIdle()

    // Start overlay dismissed; Jump & Duck controls remain interactive
    composeTestRule.onNodeWithTag("dino_start_button").assertDoesNotExist()
    composeTestRule.onNodeWithTag("dino_jump_button").assertIsDisplayed().performClick()
    composeTestRule.onNodeWithTag("dino_duck_button").assertIsDisplayed().performClick()
  }

  @Test
  fun profileScreen_secretDialogUnlocksNesEmulatorWithNes82() {
    val sampleProfile = UserProfile(
      id = "u_nes",
      userId = "u_nes",
      displayName = "لاعب",
      handle = "@retro"
    )
    var nesUnlocked = false

    composeTestRule.setContent {
      GhazaliyaLibraryTheme {
        ProfileScreen(
          profile = sampleProfile,
          allPosts = emptyList(),
          likedPostIds = emptySet(),
          collections = emptyList(),
          vaultBookIds = emptySet(),
          vaultStats = VaultStats(),
          downloadingVaultIds = emptySet(),
          onEditProfile = {},
          onSignOut = {},
          onLikeClick = {},
          onCommentClick = {},
          onSaveClick = {},
          onImageClick = {},
          onOpenPdfClick = {},
          onDownloadEncryptedClick = {},
          onDeleteClick = {},
          onUnlockNesEmulator = { nesUnlocked = true }
        )
      }
    }
    composeTestRule.waitForIdle()

    val versionNode = composeTestRule.onNodeWithTag("app_version_tap_target")
    repeat(5) { versionNode.performClick() }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("glitch_admin_code_input").performTextInput("NES_82")
    composeTestRule.onNodeWithTag("glitch_admin_confirm_btn").performClick()
    composeTestRule.waitForIdle()
    assertTrue("NES_82 should unlock the NES emulator", nesUnlocked)
  }

  @Test
  fun nesEmulatorScreen_displaysLibraryAndImportButtonAndBootsSavedRom() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val romDir = File(context.filesDir, "nes_roms").apply { mkdirs() }
    val testRomFile = File(romDir, "Test_Demo.nes")
    val romBytes = ByteArray(16 + 16384)
    romBytes[0] = 'N'.code.toByte(); romBytes[1] = 'E'.code.toByte()
    romBytes[2] = 'S'.code.toByte(); romBytes[3] = 0x1A
    romBytes[4] = 1; romBytes[5] = 0
    // Infinite JMP $C000
    romBytes[16] = 0x4C; romBytes[17] = 0x00; romBytes[18] = 0xC0.toByte()
    romBytes[16 + 0x3FFC] = 0x00; romBytes[16 + 0x3FFD] = 0xC0.toByte()
    testRomFile.writeBytes(romBytes)

    try {
      composeTestRule.setContent {
        GhazaliyaLibraryTheme {
          NesEmulatorScreen()
        }
      }
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("nes_emulator_screen").assertIsDisplayed()
      composeTestRule.onNodeWithTag("nes_import_rom_button").assertIsDisplayed()

      // Wait briefly for IO coroutine listing saved ROMs
      composeTestRule.waitUntil(timeoutMillis = 3_000) {
        runCatching {
          composeTestRule.onNodeWithTag("nes_rom_card_Test_Demo.nes").fetchSemanticsNode()
          true
        }.getOrDefault(false)
      }
      composeTestRule.onNodeWithTag("nes_rom_card_Test_Demo.nes").performClick()

      composeTestRule.waitUntil(timeoutMillis = 3_000) {
        runCatching {
          composeTestRule.onNodeWithTag("nes_emulator_active").fetchSemanticsNode()
          true
        }.getOrDefault(false)
      }
      composeTestRule.onNodeWithTag("nes_screen_canvas").assertIsDisplayed()
      composeTestRule.onNodeWithTag("nes_dpad").assertIsDisplayed()
      composeTestRule.onNodeWithTag("nes_btn_a").assertIsDisplayed()
      composeTestRule.onNodeWithTag("nes_btn_b").assertIsDisplayed()
      composeTestRule.onNodeWithTag("nes_btn_start").assertIsDisplayed()
      composeTestRule.onNodeWithTag("nes_btn_select").assertIsDisplayed()
      composeTestRule.onNodeWithTag("nes_library_button").performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("nes_emulator_screen").assertIsDisplayed()
    } finally {
      testRomFile.delete()
    }
  }

  @Test
  fun nesEmulatorScreen_fullscreenModeTogglesControlsTouchOverlayAspectAndExitsCleanly() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val romDir = File(context.filesDir, "nes_roms").apply { mkdirs() }
    val testRomFile = File(romDir, "Fullscreen_Demo.nes")
    val romBytes = ByteArray(16 + 16384)
    romBytes[0] = 'N'.code.toByte(); romBytes[1] = 'E'.code.toByte()
    romBytes[2] = 'S'.code.toByte(); romBytes[3] = 0x1A
    romBytes[4] = 1; romBytes[5] = 0
    romBytes[16] = 0x4C; romBytes[17] = 0x00; romBytes[18] = 0xC0.toByte()
    romBytes[16 + 0x3FFC] = 0x00; romBytes[16 + 0x3FFD] = 0xC0.toByte()
    testRomFile.writeBytes(romBytes)

    var fullscreenState by mutableStateOf(false)
    val statusMessages = mutableListOf<String>()

    try {
      composeTestRule.setContent {
        GhazaliyaLibraryTheme {
          NesEmulatorScreen(
            isFullscreen = fullscreenState,
            onFullscreenChanged = { fullscreenState = it },
            onStatusMessage = { statusMessages.add(it) }
          )
        }
      }
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("nes_controller_status_badge").assertIsDisplayed()

      composeTestRule.waitUntil(timeoutMillis = 3_000) {
        runCatching {
          composeTestRule.onNodeWithTag("nes_rom_card_Fullscreen_Demo.nes").fetchSemanticsNode()
          true
        }.getOrDefault(false)
      }
      composeTestRule.onNodeWithTag("nes_rom_card_Fullscreen_Demo.nes").performClick()

      composeTestRule.waitUntil(timeoutMillis = 3_000) {
        runCatching {
          composeTestRule.onNodeWithTag("nes_fullscreen_button").fetchSemanticsNode()
          true
        }.getOrDefault(false)
      }

      // Enter fullscreen mode
      composeTestRule.onNodeWithTag("nes_fullscreen_button").performClick()
      composeTestRule.waitForIdle()
      assertTrue("onFullscreenChanged(true) should be invoked", fullscreenState)
      composeTestRule.onNodeWithTag("nes_fullscreen_container").assertIsDisplayed()
      composeTestRule.onNodeWithTag("nes_fullscreen_toolbar").assertIsDisplayed()
      composeTestRule.onNodeWithTag("nes_touch_overlay_pad").assertIsDisplayed()

      // Toggle aspect ratio (4:3 -> Fill)
      composeTestRule.onNodeWithTag("nes_aspect_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      assertTrue(statusMessages.any { it.contains("ملء الشاشة") })

      // Toggle virtual touch overlay OFF and back ON
      composeTestRule.onNodeWithTag("nes_toggle_touch_overlay_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("nes_touch_overlay_pad").assertDoesNotExist()

      composeTestRule.onNodeWithTag("nes_toggle_touch_overlay_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      composeTestRule.onNodeWithTag("nes_touch_overlay_pad").assertIsDisplayed()

      // Exit fullscreen back to normal toolbar
      composeTestRule.onNodeWithTag("nes_exit_fullscreen_button").performScrollTo().performClick()
      composeTestRule.waitForIdle()
      assertTrue("onFullscreenChanged(false) should be invoked on exit", !fullscreenState)
      composeTestRule.onNodeWithTag("nes_emulator_active").assertIsDisplayed()
      composeTestRule.onNodeWithTag("nes_fullscreen_button").assertIsDisplayed()
    } finally {
      testRomFile.delete()
    }
  }

  @Test
  fun profileScreen_activatesImADevShowsBadgesProgressChatCodeAndContactButton() {
    var devActive by mutableStateOf(false)
    var contactDevClicked = false
    val sampleProfile = UserProfile(
      id = "u_dev",
      userId = "u_dev",
      displayName = "مصطفى",
      handle = "@mustafa",
      chatCode = "48291",
      booksReadCount = 50L,
      totalReadingSeconds = 86_400L,
      developerAccount = false,
      customBadges = listOf(com.example.model.UserBadge.whiteHatBadge("dev_uid"))
    )

    composeTestRule.setContent {
      GhazaliyaLibraryTheme {
        ProfileScreen(
          profile = sampleProfile.copy(
            developerAccount = devActive,
            chatCode = if (devActive) "7780" else "48291"
          ),
          allPosts = emptyList(),
          likedPostIds = emptySet(),
          collections = emptyList(),
          vaultBookIds = emptySet(),
          vaultStats = VaultStats(),
          downloadingVaultIds = emptySet(),
          onEditProfile = {},
          onSignOut = {},
          onLikeClick = {},
          onCommentClick = {},
          onSaveClick = {},
          onImageClick = {},
          onOpenPdfClick = {},
          onDownloadEncryptedClick = {},
          onDeleteClick = {},
          isDeveloper = devActive,
          onClaimDeveloper = { code, onResult ->
            val ok = com.example.model.DeveloperEasterEgg.isDeveloperActivationCode(code)
            if (ok) devActive = true
            onResult(ok)
          },
          onContactDeveloper = { contactDevClicked = true }
        )
      }
    }
    composeTestRule.waitForIdle()

    // Auto badges & White Hat visible directly under username
    composeTestRule.onNodeWithTag("user_badges_row").assertIsDisplayed()
    composeTestRule.onNodeWithText("IM WHITE HAT ⬜⚪").assertIsDisplayed()
    composeTestRule.onNodeWithText("قارئ").assertIsDisplayed()
    composeTestRule.onNodeWithText("متفاعل").assertIsDisplayed()
    composeTestRule.onNodeWithTag("profile_chat_code_pill").assertIsDisplayed()

    // Contact developer button works
    composeTestRule.onNodeWithTag("contact_developer_button").performClick()
    assertTrue("Contact developer button should invoke callback", contactDevClicked)

    // Activate IM A DEV via 5 taps on obscured version label
    val versionNode = composeTestRule.onNodeWithTag("app_version_tap_target")
    versionNode.performScrollTo()
    repeat(5) { versionNode.performClick() }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("glitch_admin_code_input").performTextInput("IM A DEV")
    composeTestRule.onNodeWithTag("glitch_admin_confirm_btn").performClick()
    composeTestRule.waitForIdle()

    assertTrue("IM A DEV should activate developer mode", devActive)
    composeTestRule.onNodeWithTag("developer_badge").assertIsDisplayed()
    val listNode = composeTestRule.onNode(androidx.compose.ui.test.hasScrollAction())
    listNode.performScrollToNode(androidx.compose.ui.test.hasTestTag("reading_progress_card"))
    composeTestRule.onNodeWithTag("reading_progress_card").assertIsDisplayed()
    listNode.performScrollToNode(androidx.compose.ui.test.hasTestTag("open_dev_badges_btn"))
    composeTestRule.onNodeWithTag("open_dev_badges_btn").assertIsDisplayed()
  }

  @Test
  fun chatScreen_showsFiveDigitCodeLooksUpByCodeAndOpensDeveloperChat() {
    var lookedUpCode: String? = null
    var contactDevTapped = false
    val me = UserProfile(
      id = "u1",
      userId = "u1",
      displayName = "علي",
      handle = "@ali",
      chatCode = "52341"
    )

    composeTestRule.setContent {
      GhazaliyaLibraryTheme {
        com.example.ui.screens.ChatScreen(
          currentUser = me,
          usersById = mapOf("u1" to me),
          threads = emptyList(),
          activeThread = null,
          messagesState = UiState.Success(emptyList()),
          allPosts = emptyList(),
          isBusy = false,
          onOpenChatByCode = { lookedUpCode = it },
          onContactDeveloper = { contactDevTapped = true },
          onSelectThread = {},
          onCloseThread = {},
          onSendMessage = { _, _, _ -> },
          onOpenSharedBook = {},
          onNotifyCopied = {}
        )
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("chat_screen").assertIsDisplayed()
    composeTestRule.onNodeWithTag("my_chat_code_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("my_chat_code_value", useUnmergedTree = true).assertTextEquals("52341")

    composeTestRule.onNodeWithTag("chat_code_lookup_input").performScrollTo().performTextInput("7780")
    composeTestRule.onNodeWithTag("chat_code_lookup_btn").performScrollTo().performClick()
    assertEquals("7780", lookedUpCode)

    composeTestRule.onNodeWithTag("chat_contact_dev_btn").performScrollTo().performClick()
    assertTrue(contactDevTapped)
  }

  @Test
  fun commentsBottomSheet_supportsThreadedReplyAndMentionSuggestions() {
    val post = BookPost(
      id = "p_c1",
      authorId = "u2",
      publisherName = "نيمو",
      publisherHandle = "@nemo",
      title = "مقدمة ابن خلدون",
      bookAuthor = "ابن خلدون",
      category = BookCategory.HISTORY_GEOGRAPHY.labelAr,
      synopsis = "كتاب في التاريخ وعلم الاجتماع."
    )
    val friend = UserProfile(
      id = "u3",
      userId = "u3",
      displayName = "سارة",
      handle = "@sara_iq",
      handleLower = "@sara_iq"
    )
    val topComment = com.example.model.BookComment(
      id = "c1",
      postId = "p_c1",
      authorId = "u3",
      authorName = "سارة",
      authorHandle = "@sara_iq",
      text = "كتاب رائع جداً!"
    )
    var sentText = ""
    var sentReplyToId: String? = null

    composeTestRule.setContent {
      GhazaliyaLibraryTheme {
        com.example.ui.screens.CommentsBottomSheet(
          post = post,
          commentsState = UiState.Success(listOf(topComment)),
          currentUserId = "u1",
          usersById = mapOf("u3" to friend),
          allUsers = listOf(friend),
          onDismiss = {},
          onSendComment = { text, replyTo ->
            sentText = text
            sentReplyToId = replyTo?.id
          },
          onDeleteComment = {}
        )
      }
    }
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("comment_item_c1").assertIsDisplayed()
    composeTestRule.onNodeWithTag("comment_reply_btn_c1").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("replying_to_banner").assertIsDisplayed()

    // Mention autocomplete chips appear when typing "@"
    composeTestRule.onNodeWithTag("comment_input_field").performTextReplacement("شكراً @sa")
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("mention_suggestions_row").assertIsDisplayed()
    composeTestRule.onNodeWithTag("mention_chip_u3").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("send_comment_button").performClick()
    assertEquals("c1", sentReplyToId)
    assertTrue("Sent comment should contain @sara_iq mention: $sentText", sentText.contains("@sara_iq"))
  }

  @Test
  fun chatScreen_showsPublicGroupsAndCreatesNewGroup() {
    val me = UserProfile(
      id = "u1",
      userId = "u1",
      displayName = "علي",
      handle = "@ali",
      chatCode = "52341"
    )
    val existingGroup = com.example.model.PublicGroup(
      id = "g1",
      name = "نادي الرياضيات",
      description = "نقاش حلول الأولمبياد",
      topic = "الرياضيات",
      creatorId = "u2",
      creatorName = "نور",
      creatorHandle = "@noor",
      memberIds = listOf("u2"),
      memberCount = 1L
    )
    var createdName: String? = null
    var createdDesc: String? = null
    var createdTopic: String? = null

    composeTestRule.setContent {
      GhazaliyaLibraryTheme {
        com.example.ui.screens.ChatScreen(
          currentUser = me,
          usersById = mapOf("u1" to me),
          threads = emptyList(),
          activeThread = null,
          messagesState = UiState.Success(emptyList()),
          allPosts = emptyList(),
          isBusy = false,
          onOpenChatByCode = {},
          onContactDeveloper = {},
          onSelectThread = {},
          onCloseThread = {},
          onSendMessage = { _, _, _ -> },
          onOpenSharedBook = {},
          onNotifyCopied = {},
          publicGroups = listOf(existingGroup),
          localStoredMessagesCount = 12,
          onCreatePublicGroup = { name, desc, topic, onSuccess ->
            createdName = name
            createdDesc = desc
            createdTopic = topic
            onSuccess()
          }
        )
      }
    }
    composeTestRule.waitForIdle()

    // Drive backup card must be removed; temporary relay banner & count badge must show
    composeTestRule.onNodeWithTag("drive_backup_status_card").assertDoesNotExist()
    composeTestRule.onNodeWithTag("relay_status_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("local_stored_count_badge", useUnmergedTree = true).assertIsDisplayed()

    // Switch to Public Groups mode
    composeTestRule.onNodeWithTag("chat_mode_groups").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("public_group_card_g1").assertIsDisplayed()
    composeTestRule.onNodeWithTag("create_public_group_btn").assertIsDisplayed().performClick()
    composeTestRule.waitForIdle()

    // Create a new public group via dialog
    composeTestRule.onNodeWithTag("create_group_name_input").performTextInput("قراء الفيزياء")
    composeTestRule.onNodeWithTag("create_group_desc_input").performTextInput("تبادل مراجع الفيزياء")
    composeTestRule.onNodeWithTag("group_topic_chip_العلوم والفيزياء").performScrollTo().performClick()
    composeTestRule.onNodeWithTag("create_group_submit_btn").performClick()
    composeTestRule.waitForIdle()

    assertEquals("قراء الفيزياء", createdName)
    assertEquals("تبادل مراجع الفيزياء", createdDesc)
    assertEquals("العلوم والفيزياء", createdTopic)
  }

  @Test
  fun localChatStore_persistsDeduplicatesIsolatesAccountsAndClearsHistory() = kotlinx.coroutines.test.runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = androidx.room.Room.inMemoryDatabaseBuilder(
      context,
      com.example.data.LocalChatDatabase::class.java
    ).allowMainThreadQueries().build()
    try {
      val store = com.example.data.LocalChatStore(db.localChatDao())
      val privMsg = com.example.model.ChatMessage(
        id = "pm_1",
        chatId = "alice_bob",
        participants = listOf("alice", "bob"),
        senderId = "bob",
        senderName = "نور",
        senderHandle = "@noor",
        text = "رسالة مؤقتة محفوظة محلياً"
      )
      val grpMsg = com.example.model.PublicGroupMessage(
        id = "gm_1",
        groupId = "grp_1",
        senderId = "bob",
        senderName = "نور",
        senderHandle = "@noor",
        text = "مرحباً في المجموعة"
      )

      // Save twice to confirm idempotent upsert (no duplicates)
      store.savePrivateMessage("alice", privMsg)
      store.savePrivateMessage("alice", privMsg)
      store.saveGroupMessage("alice", grpMsg)

      val alicePriv = store.observePrivateMessages("alice", "alice_bob").first()
      val aliceGrp = store.observeGroupMessages("alice", "grp_1").first()
      val aliceCount = store.observeTotalStoredCount("alice").first()
      val charliePriv = store.observePrivateMessages("charlie", "alice_bob").first()
      val charlieCount = store.observeTotalStoredCount("charlie").first()

      assertEquals(1, alicePriv.size)
      assertEquals("رسالة مؤقتة محفوظة محلياً", alicePriv.first().text)
      assertEquals(1, aliceGrp.size)
      assertEquals(2, aliceCount)
      // Strict per-account isolation
      assertTrue(charliePriv.isEmpty())
      assertEquals(0, charlieCount)

      store.clearPrivateThread("alice", "alice_bob")
      assertTrue(store.observePrivateMessages("alice", "alice_bob").first().isEmpty())
      assertEquals(1, store.observeTotalStoredCount("alice").first())

      store.clearGroupHistory("alice", "grp_1")
      assertEquals(0, store.observeTotalStoredCount("alice").first())
    } finally {
      db.close()
    }
  }
}

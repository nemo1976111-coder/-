package com.example

import com.example.data.GoogleDriveService
import com.example.model.DeveloperEasterEgg
import com.example.model.HandleValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun developerActivationCode_matchesImADevOnly() {
        assertTrue(DeveloperEasterEgg.isDeveloperActivationCode("IM A DEV"))
        assertTrue(DeveloperEasterEgg.isDeveloperActivationCode("im a dev"))
        assertTrue(DeveloperEasterEgg.isDeveloperActivationCode("  IM  a   DEV "))
        assertTrue(DeveloperEasterEgg.isDeveloperActivationCode("IMADEV"))
        assertFalse(DeveloperEasterEgg.isDeveloperActivationCode("NEMO_7780"))
        assertFalse(DeveloperEasterEgg.isDeveloperActivationCode("@nemo_7780"))
        assertFalse(DeveloperEasterEgg.isDeveloperActivationCode("IM DEV"))
        assertFalse(DeveloperEasterEgg.isDeveloperActivationCode(""))
        assertFalse(DeveloperEasterEgg.isDeveloperActivationCode(null))
    }

    @Test
    fun chatCodeHelper_generatesFiveDigitsValidates7780LookupOnlyAndOrdersChatIds() {
        repeat(20) {
            val code = com.example.model.ChatCodeHelper.generateRandomFiveDigitCode()
            assertTrue("Generated code $code must be 5 digits", com.example.model.ChatCodeHelper.isValidFiveDigitCode(code))
            assertTrue(code.toInt() in 10_000..99_999)
        }
        assertFalse(com.example.model.ChatCodeHelper.isValidFiveDigitCode("7780"))
        assertFalse(com.example.model.ChatCodeHelper.isValidFiveDigitCode("01234"))
        assertTrue(com.example.model.ChatCodeHelper.isValidLookupCode("7780"))
        assertTrue(com.example.model.ChatCodeHelper.isValidLookupCode("48291"))
        assertFalse(com.example.model.ChatCodeHelper.isValidLookupCode("1234"))
        assertFalse(com.example.model.ChatCodeHelper.isValidLookupCode("123456"))

        assertEquals(
            com.example.model.ChatCodeHelper.buildChatId("u_a", "u_b"),
            com.example.model.ChatCodeHelper.buildChatId("u_b", "u_a")
        )
        assertEquals("u_a_u_b", com.example.model.ChatCodeHelper.buildChatId("u_b", "u_a"))
    }

    @Test
    fun mentionHelper_extractsActiveQueryAndInsertsMentionsCleanly() {
        assertEquals(
            listOf("@ahmed", "@sara_1"),
            com.example.model.MentionHelper.extractMentions("شكراً @Ahmed و @sara_1 على الكتاب @ahmed")
        )
        assertEquals("ah", com.example.model.MentionHelper.activeMentionQuery("مرحباً @ah"))
        assertEquals("", com.example.model.MentionHelper.activeMentionQuery("@"))
        assertNull(com.example.model.MentionHelper.activeMentionQuery("مرحباً @ahmed تم"))
        assertNull(com.example.model.MentionHelper.activeMentionQuery("email@domain.com"))
        assertEquals(
            "شكراً @ahmed_iq ",
            com.example.model.MentionHelper.insertMention("شكراً @ah", "@ahmed_iq")
        )
    }

    @Test
    fun resolveUserBadges_ordersDevRareCustomPublisherReaderAndActiveCorrectly() {
        val customRegular = com.example.model.UserBadge(
            id = "b_vip",
            label = "متميز",
            colorHex = "#00E5FF",
            rare = false,
            awardedBy = "dev1"
        )
        val whiteHat = com.example.model.UserBadge.whiteHatBadge("dev1")
        val profile = com.example.model.UserProfile(
            userId = "u1",
            displayName = "قارئ خارق",
            handle = "@super",
            developerAccount = true,
            publisherAccount = true,
            booksReadCount = 50L,
            totalReadingSeconds = 24L * 3600L,
            customBadges = listOf(customRegular, whiteHat)
        )
        val labels = com.example.model.resolveUserBadges(profile).map { it.label }
        assertEquals(
            listOf("IM A DEV", "IM WHITE HAT ⬜⚪", "متميز", "ناشر", "قارئ", "متفاعل"),
            labels
        )

        val almostProfile = profile.copy(
            developerAccount = false,
            publisherAccount = false,
            booksReadCount = 49L,
            totalReadingSeconds = 24L * 3600L - 1L,
            customBadges = emptyList()
        )
        assertTrue(com.example.model.resolveUserBadges(almostProfile).isEmpty())

        assertTrue(com.example.model.BadgeConstants.isValidHexColor("#39FF14"))
        assertFalse(com.example.model.BadgeConstants.isValidHexColor("39FF14"))
        assertFalse(com.example.model.BadgeConstants.isValidHexColor("#XYZ123"))

        assertEquals("24 ساعة", com.example.model.ReadingFormatHelper.formatDurationAr(86_400L))
        assertEquals("1 س 5 د", com.example.model.ReadingFormatHelper.formatDurationAr(3_900L))
        assertEquals("12 دقيقة", com.example.model.ReadingFormatHelper.formatDurationAr(720L))
        assertEquals("45 ثانية", com.example.model.ReadingFormatHelper.formatDurationAr(45L))
    }

    @Test
    fun adminActivationCode_matchesOnlyNemo7780() {
        assertTrue(DeveloperEasterEgg.isAdminActivationCode("NEMO_7780"))
        assertTrue(DeveloperEasterEgg.isAdminActivationCode("nemo_7780"))
        assertTrue(DeveloperEasterEgg.isAdminActivationCode("  NEMO_7780  "))
        assertFalse(DeveloperEasterEgg.isAdminActivationCode("NEMO_7781"))
        assertFalse(DeveloperEasterEgg.isAdminActivationCode("@nemo_7780"))
        assertFalse(DeveloperEasterEgg.isAdminActivationCode(""))
        assertFalse(DeveloperEasterEgg.isAdminActivationCode(null))
    }

    @Test
    fun secretCodes_matchResignThemesAndDinoWithWhitespaceTolerance() {
        assertTrue(DeveloperEasterEgg.isAdminResignCode("NEEMO-"))
        assertTrue(DeveloperEasterEgg.isAdminResignCode("neemo-"))
        assertTrue(DeveloperEasterEgg.isAdminResignCode("  NEEMO- "))
        assertFalse(DeveloperEasterEgg.isAdminResignCode("NEMO_7780"))
        assertFalse(DeveloperEasterEgg.isAdminResignCode("NEEMO"))

        assertEquals(
            com.example.model.LibraryThemePreset.ORCHID_SILK,
            DeveloperEasterEgg.resolveThemePresetCode("FF70FF")
        )
        assertEquals(
            com.example.model.LibraryThemePreset.ORCHID_SILK,
            DeveloperEasterEgg.resolveThemePresetCode(" ff70ff ")
        )
        assertEquals(
            com.example.model.LibraryThemePreset.VELVET_IRIS,
            DeveloperEasterEgg.resolveThemePresetCode("CC67CC")
        )
        assertEquals(
            com.example.model.LibraryThemePreset.VELVET_IRIS,
            DeveloperEasterEgg.resolveThemePresetCode("cc67cc")
        )
        assertNull(DeveloperEasterEgg.resolveThemePresetCode("123456"))

        assertTrue(DeveloperEasterEgg.isDinoUnlockCode("DINO _66"))
        assertTrue(DeveloperEasterEgg.isDinoUnlockCode("DINO_66"))
        assertTrue(DeveloperEasterEgg.isDinoUnlockCode("dino _66"))
        assertFalse(DeveloperEasterEgg.isDinoUnlockCode("DINO_67"))
    }

    @Test
    fun driveUrlExtraction_parsesValidFileLinksAndRejectsFolders() {
        assertEquals(
            "1AbCdEfGhIjKlMnOpQrStUvWxYz0123",
            GoogleDriveService.extractDriveFileId("https://drive.google.com/file/d/1AbCdEfGhIjKlMnOpQrStUvWxYz0123/view?usp=sharing")
        )
        assertEquals(
            "1AbCdEfGhIjKlMnOpQrStUvWxYz0123",
            GoogleDriveService.extractDriveFileId("https://drive.google.com/open?id=1AbCdEfGhIjKlMnOpQrStUvWxYz0123")
        )
        assertEquals(
            "1AbCdEfGhIjKlMnOpQrStUvWxYz0123",
            GoogleDriveService.extractDriveFileId("https://drive.usercontent.google.com/download?id=1AbCdEfGhIjKlMnOpQrStUvWxYz0123&export=download")
        )
        assertNull(GoogleDriveService.extractDriveFileId("https://drive.google.com/drive/folders/1AbCdEfGhIjKlMnOpQr"))
        assertNull(GoogleDriveService.extractDriveFileId("https://example.com/book.pdf"))
    }

    @Test
    fun djvuParser_detectsMagicHeaderAndCountsSingleAndMultiPageFiles() {
        val singlePage = "AT&TFORM\u0000\u0000\u0000\u0010DJVUINFO\u0000\u0000\u0000\u0004\u0001\u0002\u0003\u0004"
            .toByteArray(Charsets.ISO_8859_1)
        assertTrue(com.example.data.MediaUtils.isDjvuHeader(singlePage))
        assertTrue(GoogleDriveService.looksLikeBookHeaderBytes(singlePage))

        val tmpSingle = java.io.File.createTempFile("test_single", ".djvu")
        val tmpMulti = java.io.File.createTempFile("test_multi", ".djvu")
        try {
            tmpSingle.writeBytes(singlePage)
            assertEquals(1, com.example.data.MediaUtils.countDjvuPages(tmpSingle))

            // Synthetic bundled DJVM with DIRM + 1 shared DJVI + 3 DJVU pages
            val body = java.io.ByteArrayOutputStream().apply {
                fun writeChunk(id: String, payload: ByteArray) {
                    write(id.toByteArray(Charsets.US_ASCII))
                    val sz = payload.size
                    write((sz ushr 24) and 0xFF)
                    write((sz ushr 16) and 0xFF)
                    write((sz ushr 8) and 0xFF)
                    write(sz and 0xFF)
                    write(payload)
                    if ((sz and 1) != 0) write(0)
                }
                write("AT&TFORM\u0000\u0000\u0000\u0000DJVM".toByteArray(Charsets.US_ASCII))
                writeChunk("DIRM", byteArrayOf(0x81.toByte(), 0x00, 0x04, 0x00))
                writeChunk("FORM", "DJVI".toByteArray(Charsets.US_ASCII))
                writeChunk("FORM", "DJVU".toByteArray(Charsets.US_ASCII))
                writeChunk("FORM", "DJVU".toByteArray(Charsets.US_ASCII))
                writeChunk("FORM", "DJVU".toByteArray(Charsets.US_ASCII))
            }.toByteArray()
            tmpMulti.writeBytes(body)
            assertEquals(3, com.example.data.MediaUtils.countDjvuPages(tmpMulti))
        } finally {
            tmpSingle.delete()
            tmpMulti.delete()
        }
    }

    @Test
    fun djvuParser_handles800PageBundledDjvmWithSharedDictsThumbAndOddPadding() {
        val tmp800 = java.io.File.createTempFile("nahj_800", ".djvu")
        try {
            val out = java.io.ByteArrayOutputStream()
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
            writeChunk("DIRM", byteArrayOf(0x81.toByte(), 0x03, 0x22)) // odd size -> padded
            writeChunk("FORM", "DJVIINFO\u0000\u0000\u0000\u0003ABC".toByteArray(Charsets.US_ASCII)) // odd size -> padded
            writeChunk("FORM", "THUMDATA\u0000\u0000\u0000\u000512345".toByteArray(Charsets.US_ASCII)) // odd size -> padded
            repeat(800) { idx ->
                val payload = if (idx % 2 == 0) {
                    "DJVUINFO\u0000\u0000\u0000\u000512345".toByteArray(Charsets.US_ASCII)
                } else {
                    "DJVUINFO\u0000\u0000\u0000\u00041234".toByteArray(Charsets.US_ASCII)
                }
                writeChunk("FORM", payload)
            }
            tmp800.writeBytes(out.toByteArray())
            assertTrue(com.example.data.MediaUtils.isDjvuFile(tmp800))
            assertEquals(800, com.example.data.MediaUtils.countDjvuPages(tmp800))
        } finally {
            tmp800.delete()
        }
    }

    @Test
    fun djvuParser_rejectsInvalidOrCorruptedHeadersAndAcceptsLegacyPdfInDriveCheck() {
        val htmlBytes = "<!DOCTYPE html><html>Google Drive error</html>".toByteArray(Charsets.UTF_8)
        val pdfBytes = "%PDF-1.7\n1 0 obj\n".toByteArray(Charsets.US_ASCII)
        val djvuBytes = "AT&TFORM\u0000\u0000\u0000\u0010DJVU".toByteArray(Charsets.US_ASCII)

        assertFalse(com.example.data.MediaUtils.isDjvuHeader(htmlBytes))
        assertFalse(com.example.data.MediaUtils.isDjvuHeader(pdfBytes))
        assertFalse(com.example.data.MediaUtils.isDjvuHeader(byteArrayOf(1, 2, 3)))
        assertTrue(com.example.data.MediaUtils.isDjvuHeader(djvuBytes))

        assertFalse(GoogleDriveService.looksLikeBookHeaderBytes(htmlBytes))
        assertTrue(GoogleDriveService.looksLikeBookHeaderBytes(pdfBytes))
        assertTrue(GoogleDriveService.looksLikeBookHeaderBytes(djvuBytes))
    }

    @Test
    fun djvuInspector_detectsMultiLayerCapabilitiesAndTitleSuggestion() {
        val tmp = java.io.File.createTempFile("layers_test", ".djvu")
        try {
            val pageOut = java.io.ByteArrayOutputStream()
            fun writeSub(out: java.io.ByteArrayOutputStream, id: String, payload: ByteArray) {
                out.write(id.toByteArray(Charsets.US_ASCII))
                val sz = payload.size
                out.write((sz ushr 24) and 0xFF)
                out.write((sz ushr 16) and 0xFF)
                out.write((sz ushr 8) and 0xFF)
                out.write(sz and 0xFF)
                out.write(payload)
                if ((sz and 1) != 0) out.write(0)
            }
            pageOut.write("DJVU".toByteArray(Charsets.US_ASCII))
            writeSub(pageOut, "INFO", ByteArray(10))
            writeSub(pageOut, "Sjbz", byteArrayOf(1, 2, 3, 4))
            writeSub(pageOut, "BG44", byteArrayOf(5, 6, 7))
            writeSub(pageOut, "TXTz", byteArrayOf(8, 9))

            val docOut = java.io.ByteArrayOutputStream()
            docOut.write("AT&TFORM\u0000\u0000\u0000\u0000DJVM".toByteArray(Charsets.US_ASCII))
            writeSub(docOut, "DIRM", byteArrayOf(0x81.toByte(), 0x00, 0x02))
            writeSub(docOut, "FORM", "DJVI".toByteArray(Charsets.US_ASCII))
            writeSub(docOut, "FORM", "THUM".toByteArray(Charsets.US_ASCII))
            writeSub(docOut, "FORM", pageOut.toByteArray())
            writeSub(docOut, "FORM", pageOut.toByteArray())

            tmp.writeBytes(docOut.toByteArray())
            val info = com.example.data.MediaUtils.inspectDjvuContainer(tmp)
            assertEquals(2, info.pageCount)
            assertTrue(info.isBundledMultiPage)
            assertTrue(info.hasSharedDict)
            assertTrue(info.hasThumbnails)
            assertTrue(info.hasJb2Layer)
            assertTrue(info.hasIw44Layer)
            assertTrue(info.hasTextLayer)
            assertTrue(info.avgKbPerPage >= 1)

            assertEquals(
                "نهج البلاغة الشريف",
                com.example.ui.screens.suggestBookTitleFromFileName("نهج_البلاغة-الشريف.djvu")
            )
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun driveUrlExtraction_supportsAllDriveAndDocsFormatsAndRejectsFolders() {
        val expectedId = "1AbCdEfGhIjKlMnOpQrStUvWxYz0123"
        assertEquals(
            expectedId,
            GoogleDriveService.extractDriveFileId("https://drive.google.com/u/0/file/d/$expectedId/view?usp=drive_link")
        )
        assertEquals(
            expectedId,
            GoogleDriveService.extractDriveFileId("https://docs.google.com/file/d/$expectedId/edit")
        )
        assertEquals(
            expectedId,
            GoogleDriveService.extractDriveFileId("https://drive.google.com/viewerng/viewer?embedded=true&srcid=$expectedId")
        )
        assertTrue(GoogleDriveService.isDriveFolderUrl("https://drive.google.com/drive/u/0/folders/1FolderId999"))
        assertNull(GoogleDriveService.extractDriveFileId("https://drive.google.com/drive/u/0/folders/1FolderId999"))
        assertEquals(
            "https://drive.google.com/file/d/$expectedId/view",
            GoogleDriveService.toCanonicalDriveUrl(expectedId)
        )
    }

    @Test
    fun driveHtmlParsers_extractConfirmUrlMetadataSizeAndAccessErrors() {
        val utf8Disp = "attachment; filename*=UTF-8''%D9%83%D8%AA%D8%A7%D8%A8%20%D8%B1%D8%A6%D9%8A%D8%B3%D9%8A.pdf"
        assertEquals("كتاب رئيسي.pdf", GoogleDriveService.parseContentDispositionFileName(utf8Disp))
        assertEquals("classic.djvu", GoogleDriveService.parseContentDispositionFileName("attachment; filename=\"classic.djvu\""))
        assertEquals(262144000L, GoogleDriveService.parseTotalSizeFromContentRange("bytes 0-2047/262144000"))

        val confirmHtml = """
            <html><body>
            <span class="uc-name-size"><a href="/open?id=123">الفيزياء_الحديثة.pdf</a> (215M)</span>
            <form id="download-form" action="https://drive.usercontent.google.com/download" method="get">
              <input type="hidden" value="FILE123" name="id">
              <input type="hidden" name="export" value="download">
              <input type="hidden" name="confirm" value="t">
              <input type="hidden" name="uuid" value="uuid-7780">
            </form>
            </body></html>
        """.trimIndent()
        val (name, size) = GoogleDriveService.parseHtmlConfirmMetadata(confirmHtml)
        assertEquals("الفيزياء_الحديثة.pdf", name)
        assertEquals(215L * 1024L * 1024L, size)

        val confirmUrl = GoogleDriveService.extractVirusScanConfirmUrl(confirmHtml)
        assertEquals(
            "https://drive.usercontent.google.com/download?id=FILE123&export=download&confirm=t&uuid=uuid-7780",
            confirmUrl
        )

        val privateHtml = "<html><title>You need access</title><a href=\"https://accounts.google.com/ServiceLogin\">Sign in</a></html>"
        assertTrue(GoogleDriveService.classifyHtmlAccessProblem(privateHtml)?.contains("مقفول") == true)

        val quotaHtml = "<html>Sorry, too many users have viewed or downloaded this file recently.</html>"
        assertTrue(GoogleDriveService.classifyHtmlAccessProblem(quotaHtml)?.contains("حد التنزيل") == true)
    }

    @Test
    fun mediaUtils_detectsPdfHeadersAndNormalizesExtensions() {
        val pdfBytes = "%PDF-1.7\n1 0 obj".toByteArray(Charsets.US_ASCII)
        val htmlBytes = "<html>error</html>".toByteArray(Charsets.UTF_8)
        assertTrue(com.example.data.MediaUtils.isPdfHeader(pdfBytes))
        assertFalse(com.example.data.MediaUtils.isPdfHeader(htmlBytes))

        assertEquals("physics.pdf", com.example.data.MediaUtils.ensureDocumentExtension("physics", isDjvu = false))
        assertEquals("physics.pdf", com.example.data.MediaUtils.ensureDocumentExtension("physics.pdf", isDjvu = false))
        assertEquals("scan.djvu", com.example.data.MediaUtils.ensureDocumentExtension("scan", isDjvu = true))
        assertEquals("scan.djv", com.example.data.MediaUtils.ensureDocumentExtension("scan.djv", isDjvu = true))
    }

    @Test
    fun mediaUtils_detectsVideoBytesAndFormatsDuration() {
        val mp4Header = byteArrayOf(0x00, 0x00, 0x00, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte(), '2'.code.toByte())
        val webmHeader = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x9F.toByte(), 0x42, 0x86.toByte(), 0x81.toByte())
        val htmlBytes = "<!DOCTYPE html><html>Sign in</html>".toByteArray(Charsets.UTF_8)

        assertTrue(com.example.data.MediaUtils.looksLikeVideoBytes(mp4Header))
        assertTrue(com.example.data.MediaUtils.looksLikeVideoBytes(webmHeader))
        assertFalse(com.example.data.MediaUtils.looksLikeVideoBytes(htmlBytes))

        assertEquals("02:45", com.example.data.MediaUtils.formatDurationSeconds(165L))
        assertEquals("1:05:09", com.example.data.MediaUtils.formatDurationSeconds(3909L))
    }

    @Test
    fun nesSecretCode_matchesWithWhitespaceAndCaseTolerance() {
        assertTrue(DeveloperEasterEgg.isNesUnlockCode("NES_82"))
        assertTrue(DeveloperEasterEgg.isNesUnlockCode("nes_82"))
        assertTrue(DeveloperEasterEgg.isNesUnlockCode("  NES _82 "))
        assertFalse(DeveloperEasterEgg.isNesUnlockCode("NES_81"))
        assertFalse(DeveloperEasterEgg.isNesUnlockCode("DINO_66"))
        assertFalse(DeveloperEasterEgg.isNesUnlockCode("NEMO_7780"))
    }

    @Test
    fun nesCartridge_parsesValidInesAndRejectsInvalidOrUnsupported() {
        // Invalid header
        assertFalse(com.example.nes.NesCartridge.isValidInesHeader("NOTANES".toByteArray()))

        // Valid NROM-128 (16KB PRG, 8KB CHR, vertical mirroring)
        val nrom = ByteArray(16 + 16384 + 8192)
        nrom[0] = 'N'.code.toByte(); nrom[1] = 'E'.code.toByte(); nrom[2] = 'S'.code.toByte(); nrom[3] = 0x1A
        nrom[4] = 1 // 1x16KB PRG
        nrom[5] = 1 // 1x8KB CHR
        nrom[6] = 0x01 // vertical mirroring, mapper 0
        val cart = com.example.nes.NesCartridge.parse(nrom)
        assertEquals(0, cart.mapperId)
        assertEquals("NROM", cart.info.mapperName)
        assertEquals(16, cart.info.prgSizeKb)
        assertEquals(8, cart.info.chrSizeKb)
        assertEquals(com.example.nes.MirrorMode.VERTICAL, cart.mirrorMode)

        // Unsupported mapper (e.g. Mapper 99) throws NesRomException with clear message
        val badMapper = nrom.copyOf()
        badMapper[6] = ((99 and 0x0F) shl 4).toByte()
        badMapper[7] = (99 and 0xF0).toByte()
        var threw = false
        try {
            com.example.nes.NesCartridge.parse(badMapper)
        } catch (e: com.example.nes.NesRomException) {
            threw = e.message?.contains("99") == true
        }
        assertTrue("Expected NesRomException for unsupported mapper 99", threw)
    }

    @Test
    fun nesConsole_executes6502RendersPaletteReadsControllerAndRoundTripsState() {
        // Build a minimal genuine 6502 NROM-128 program at $C000:
        //   LDA #$3F; STA $2006; LDA #$00; STA $2006  (set PPUADDR to $3F00 universal backdrop)
        //   LDA #$21; STA $2007                       (write NES sky blue 0xFF64B0FF)
        //   LDA #$01; STA $4015                       (enable APU pulse 1)
        //   LDA #$9F; STA $4000; LDA #$A0; STA $4002; LDA #$08; STA $4003 (play tone)
        //   LOOP:
        //   LDA #$01; STA $4016; LDA #$00; STA $4016  (strobe controller 1)
        //   LDA $4016; AND #$01; TAX                  (X = button A state)
        //   INY                                       (increment Y counter)
        //   JMP LOOP ($C022)
        val rom = ByteArray(16 + 16384) // CHR-RAM (0 CHR banks)
        rom[0] = 'N'.code.toByte(); rom[1] = 'E'.code.toByte(); rom[2] = 'S'.code.toByte(); rom[3] = 0x1A
        rom[4] = 1
        rom[5] = 0

        val program = intArrayOf(
            0xA9, 0x3F, 0x8D, 0x06, 0x20, // LDA #$3F; STA $2006
            0xA9, 0x00, 0x8D, 0x06, 0x20, // LDA #$00; STA $2006
            0xA9, 0x21, 0x8D, 0x07, 0x20, // LDA #$21; STA $2007 (sky blue)
            0xA9, 0x01, 0x8D, 0x15, 0x40, // LDA #$01; STA $4015
            0xA9, 0x9F, 0x8D, 0x00, 0x40, // LDA #$9F; STA $4000
            0xA9, 0xA0, 0x8D, 0x02, 0x40, // LDA #$A0; STA $4002
            0xA9, 0x08, 0x8D, 0x03, 0x40, // LDA #$08; STA $4003
            // Offset 35 = $C023:
            0xA9, 0x01, 0x8D, 0x16, 0x40, // LDA #$01; STA $4016
            0xA9, 0x00, 0x8D, 0x16, 0x40, // LDA #$00; STA $4016
            0xAD, 0x16, 0x40,             // LDA $4016
            0x29, 0x01,                   // AND #$01
            0xAA,                         // TAX
            0xC8,                         // INY
            0x4C, 0x23, 0xC0              // JMP $C023
        )
        for (i in program.indices) {
            rom[16 + i] = program[i].toByte()
        }
        // RESET vector at $FFFC -> $C000 (mirrors to offset 0x3FFC in 16KB PRG)
        rom[16 + 0x3FFC] = 0x00
        rom[16 + 0x3FFD] = 0xC0.toByte()

        val console = com.example.nes.NesConsole(com.example.nes.NesCartridge.parse(rom))
        console.controller1Mask = com.example.nes.NesButton.A
        console.stepFrame()

        // Verify PPU rendered NES palette index $21 (0xFF64B0FF)
        assertEquals(0xFF64B0FF.toInt(), console.frameBuffer[0])
        // Verify CPU latched controller A button into X register
        assertEquals(1, console.cpu.x)
        // Verify APU generated real non-zero PCM audio samples
        assertTrue(console.apu.sampleCount > 600)
        assertTrue((0 until console.apu.sampleCount).any { console.apu.sampleBuffer[it].toInt() != 0 })

        // Verify save-state round-trip restores exact CPU state
        val snapshot = console.exportSaveState()
        val savedY = console.cpu.y
        val savedCycles = console.cpu.totalCycles

        console.controller1Mask = 0
        console.stepFrame()
        assertEquals(0, console.cpu.x)
        assertTrue(console.cpu.totalCycles > savedCycles)

        assertTrue(console.importSaveState(snapshot))
        assertEquals(savedY, console.cpu.y)
        assertEquals(savedCycles, console.cpu.totalCycles)
        assertEquals(1, console.cpu.x)
    }

    @Test
    fun nesCartridge_supportsUxRomAndMmc3IrqCounter() {
        // Mapper 2 (UxROM): 2x16KB PRG banks
        val ux = ByteArray(16 + 32768)
        ux[0] = 'N'.code.toByte(); ux[1] = 'E'.code.toByte(); ux[2] = 'S'.code.toByte(); ux[3] = 0x1A
        ux[4] = 2; ux[5] = 0; ux[6] = (2 shl 4).toByte()
        ux[16 + 0] = 0x11
        ux[16 + 16384] = 0x22
        val uxCart = com.example.nes.NesCartridge.parse(ux)
        assertEquals(0x11, uxCart.cpuRead(0x8000))
        assertEquals(0x22, uxCart.cpuRead(0xC000)) // Fixed last bank
        uxCart.cpuWrite(0x8000, 1, 10L)
        assertEquals(0x22, uxCart.cpuRead(0x8000))

        // Mapper 4 (MMC3): IRQ fires after latch+1 scanline ticks
        val mmc3 = ByteArray(16 + 32768 + 8192)
        mmc3[0] = 'N'.code.toByte(); mmc3[1] = 'E'.code.toByte(); mmc3[2] = 'S'.code.toByte(); mmc3[3] = 0x1A
        mmc3[4] = 2; mmc3[5] = 1; mmc3[6] = (4 shl 4).toByte()
        val m4 = com.example.nes.NesCartridge.parse(mmc3)
        m4.cpuWrite(0xC000, 2, 1L) // latch = 2
        m4.cpuWrite(0xC001, 0, 2L) // reload
        m4.cpuWrite(0xE001, 0, 3L) // enable IRQ
        assertFalse(m4.irqPending)
        m4.onScanlineIrqTick() // reloads to 2
        m4.onScanlineIrqTick() // decrements to 1
        assertFalse(m4.irqPending)
        m4.onScanlineIrqTick() // decrements to 0 -> fires IRQ
        assertTrue(m4.irqPending)
        m4.cpuWrite(0xE000, 0, 4L) // acknowledge/disable IRQ
        assertFalse(m4.irqPending)
    }

    @Test
    fun nesHardwareController_mapsGamepadAndKeyboardKeysAndPassesSystemKeysThrough() {
        // Xbox / PlayStation / 8BitDo / generic HID mappings
        assertEquals(
            com.example.nes.NesMappedAction.Regular(com.example.nes.NesButton.A),
            com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_BUTTON_A)
        )
        assertEquals(
            com.example.nes.NesMappedAction.Regular(com.example.nes.NesButton.B),
            com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_BUTTON_B)
        )
        assertEquals(
            com.example.nes.NesMappedAction.Regular(com.example.nes.NesButton.B),
            com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_BUTTON_X)
        )
        assertEquals(
            com.example.nes.NesMappedAction.Turbo(com.example.nes.NesButton.A),
            com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_BUTTON_Y)
        )
        assertEquals(
            com.example.nes.NesMappedAction.Turbo(com.example.nes.NesButton.A),
            com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_BUTTON_R1)
        )
        assertEquals(
            com.example.nes.NesMappedAction.Turbo(com.example.nes.NesButton.B),
            com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_BUTTON_L1)
        )
        assertEquals(
            com.example.nes.NesMappedAction.Regular(com.example.nes.NesButton.START),
            com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_BUTTON_START)
        )
        assertEquals(
            com.example.nes.NesMappedAction.Regular(com.example.nes.NesButton.SELECT),
            com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_BUTTON_SELECT)
        )
        assertEquals(
            com.example.nes.NesMappedAction.Regular(com.example.nes.NesButton.UP),
            com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_DPAD_UP)
        )

        // Keyboard fallback
        assertEquals(
            com.example.nes.NesMappedAction.Regular(com.example.nes.NesButton.LEFT),
            com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_A)
        )
        assertEquals(
            com.example.nes.NesMappedAction.Regular(com.example.nes.NesButton.A),
            com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_SPACE)
        )

        // System keys MUST never be intercepted
        assertNull(com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_VOLUME_UP))
        assertNull(com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_VOLUME_DOWN))
        assertNull(com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_VOLUME_MUTE))
        assertNull(com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_BACK))
        assertNull(com.example.nes.mapKeyCodeToNesAction(android.view.KeyEvent.KEYCODE_HOME))
    }

    @Test
    fun nesHardwareController_mapsHatAndAnalogStickWithDeadzoneAndOpposingSafety() {
        // Inside deadzone -> neutral 0
        assertEquals(0, com.example.nes.mapAxesToDpadMask(0f, 0f, 0.25f, -0.35f))

        // Analog diagonal (down-right)
        assertEquals(
            com.example.nes.NesButton.DOWN or com.example.nes.NesButton.RIGHT,
            com.example.nes.mapAxesToDpadMask(0f, 0f, 0.72f, 0.80f)
        )

        // HAT switch diagonal (up-left)
        assertEquals(
            com.example.nes.NesButton.UP or com.example.nes.NesButton.LEFT,
            com.example.nes.mapAxesToDpadMask(-1f, -1f, 0f, 0f)
        )

        // Opposing HAT left + stick right cancels horizontal safely while keeping vertical
        assertEquals(
            com.example.nes.NesButton.UP,
            com.example.nes.mapAxesToDpadMask(-1f, -1f, 0.9f, 0f)
        )
    }

    @Test
    fun nesHardwareControllerHub_routesTwoPlayersAppliesTurboAndClearsOnDisconnect() {
        val hub = com.example.nes.NesHardwareControllerHub
        try {
            val connected = hub.updateConnectedGamepads(
                listOf(10 to "Xbox Wireless", 20 to "DualSense")
            )
            assertEquals(2, connected.size)
            assertEquals(1, hub.resolvePlayerSlot(10))
            assertEquals(2, hub.resolvePlayerSlot(20))

            hub.applyKeyAction(1, com.example.nes.NesMappedAction.Regular(com.example.nes.NesButton.START), true)
            hub.applyKeyAction(1, com.example.nes.NesMappedAction.Turbo(com.example.nes.NesButton.A), true)
            hub.applyKeyAction(2, com.example.nes.NesMappedAction.Regular(com.example.nes.NesButton.B), true)
            hub.setAxisMask(2, com.example.nes.NesButton.RIGHT)

            // Frame 0 & 1: turbo ON; Frame 2 & 3: turbo OFF
            assertEquals(com.example.nes.NesButton.START or com.example.nes.NesButton.A, hub.player1Mask(0L))
            assertEquals(com.example.nes.NesButton.START, hub.player1Mask(2L))
            assertEquals(com.example.nes.NesButton.B or com.example.nes.NesButton.RIGHT, hub.player2Mask(0L))

            // Disconnecting Player 2 clears Player 2's pressed bits automatically
            hub.updateConnectedGamepads(listOf(10 to "Xbox Wireless"))
            assertEquals(0, hub.player2Mask(0L))
            assertEquals(com.example.nes.NesButton.START or com.example.nes.NesButton.A, hub.player1Mask(0L))
        } finally {
            hub.updateConnectedGamepads(emptyList())
            hub.clearPressedStates()
            hub.isCapturing = false
        }
    }
}

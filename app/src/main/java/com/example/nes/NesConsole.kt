package com.example.nes

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

object NesButton {
    const val A = 1 shl 0
    const val B = 1 shl 1
    const val SELECT = 1 shl 2
    const val START = 1 shl 3
    const val UP = 1 shl 4
    const val DOWN = 1 shl 5
    const val LEFT = 1 shl 6
    const val RIGHT = 1 shl 7
}

data class SavedNesRom(
    val id: String,
    val displayName: String,
    val file: File,
    val sizeBytes: Long,
    val info: NesRomInfo
)

/**
 * Full NES/Famicom console wiring CPU, PPU, APU, 2KB RAM, dual controllers,
 * cartridge mappers, and binary save/load state support.
 */
class NesConsole(val cartridge: NesCartridge) {
    private val ram = ByteArray(2048)

    @Volatile
    var controller1Mask: Int = 0

    @Volatile
    var controller2Mask: Int = 0

    private var strobe = false
    private var shift1 = 0
    private var shift2 = 0

    val apu = NesApu()
    val ppu = NesPpu(cartridge) { cpu.triggerNmi() }
    val cpu = NesCpu(
        readMem = ::cpuRead,
        writeMem = ::cpuWrite
    )

    val frameBuffer: IntArray get() = ppu.frameBuffer

    init {
        reset()
    }

    fun reset() {
        ram.fill(0)
        strobe = false
        shift1 = 0
        shift2 = 0
        cartridge.reset()
        ppu.reset()
        apu.reset()
        cpu.reset()
    }

    /** Advances the console until one full 256x240 NTSC video frame is completed. */
    fun stepFrame() {
        apu.beginFrame()
        var safetyCycles = 0
        while (!ppu.consumeFrameReady() && safetyCycles < 40_000) {
            val cycles = cpu.step()
            safetyCycles += cycles
            ppu.advanceCpuCycles(cycles)
            apu.advanceCpuCycles(cycles)
            cpu.setIrqLine(cartridge.irqPending)
        }
    }

    private fun cpuRead(addr: Int): Int {
        val a = addr and 0xFFFF
        return when {
            a < 0x2000 -> ram[a and 0x07FF].toInt() and 0xFF
            a < 0x4000 -> ppu.cpuReadRegister(a and 0x07)
            a == 0x4015 -> apu.readStatus()
            a == 0x4016 -> readController1()
            a == 0x4017 -> readController2()
            a >= 0x4020 -> cartridge.cpuRead(a)
            else -> 0
        }
    }

    private fun cpuWrite(addr: Int, value: Int) {
        val a = addr and 0xFFFF
        val v = value and 0xFF
        when {
            a < 0x2000 -> ram[a and 0x07FF] = v.toByte()
            a < 0x4000 -> ppu.cpuWriteRegister(a and 0x07, v)
            a == 0x4014 -> {
                ppu.writeOamDma(::cpuRead, v)
                cpu.addDmaStall()
            }
            a == 0x4016 -> {
                val nextStrobe = (v and 1) != 0
                if (strobe && !nextStrobe) {
                    shift1 = sanitizeDirections(controller1Mask)
                    shift2 = sanitizeDirections(controller2Mask)
                }
                strobe = nextStrobe
                if (strobe) {
                    shift1 = sanitizeDirections(controller1Mask)
                    shift2 = sanitizeDirections(controller2Mask)
                }
            }
            a in 0x4000..0x4017 -> apu.writeRegister(a, v)
            a >= 0x4020 -> cartridge.cpuWrite(a, v, cpu.totalCycles)
        }
    }

    private fun readController1(): Int {
        if (strobe) return (sanitizeDirections(controller1Mask) and 1) or 0x40
        val bit = shift1 and 1
        shift1 = (shift1 ushr 1) or 0x80
        return bit or 0x40
    }

    private fun readController2(): Int {
        if (strobe) return (sanitizeDirections(controller2Mask) and 1) or 0x40
        val bit = shift2 and 1
        shift2 = (shift2 ushr 1) or 0x80
        return bit or 0x40
    }

    /** Prevents impossible opposite D-Pad presses (e.g. Left+Right glitch in Zelda II/SMB). */
    private fun sanitizeDirections(mask: Int): Int {
        var m = mask and 0xFF
        if ((m and (NesButton.LEFT or NesButton.RIGHT)) == (NesButton.LEFT or NesButton.RIGHT)) {
            m = m and (NesButton.LEFT or NesButton.RIGHT).inv()
        }
        if ((m and (NesButton.UP or NesButton.DOWN)) == (NesButton.UP or NesButton.DOWN)) {
            m = m and (NesButton.UP or NesButton.DOWN).inv()
        }
        return m
    }

    fun exportSaveState(): ByteArray {
        val baos = ByteArrayOutputStream(32 * 1024)
        DataOutputStream(baos).use { out ->
            out.writeInt(STATE_MAGIC)
            out.writeInt(cartridge.mapperId)
            out.write(ram)
            out.writeBoolean(strobe)
            out.writeInt(shift1)
            out.writeInt(shift2)
            cpu.saveState(out)
            ppu.saveState(out)
            apu.saveState(out)
            cartridge.saveState(out)
        }
        return baos.toByteArray()
    }

    fun importSaveState(data: ByteArray): Boolean {
        return try {
            DataInputStream(ByteArrayInputStream(data)).use { input ->
                if (input.readInt() != STATE_MAGIC) return false
                if (input.readInt() != cartridge.mapperId) return false
                input.readFully(ram)
                strobe = input.readBoolean()
                shift1 = input.readInt()
                shift2 = input.readInt()
                cpu.loadState(input)
                ppu.loadState(input)
                apu.loadState(input)
                cartridge.loadState(input)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private const val STATE_MAGIC = 0x4E455331 // "NES1"
        const val MAX_ROM_BYTES = 4 * 1024 * 1024  // 4 MB safety ceiling
    }
}

/**
 * Manages user-imported .nes ROMs, battery .sav files, and quick .state snapshots
 * inside app-private internal storage (zero broad storage permissions required).
 */
object NesRomLibrary {
    private fun romDir(context: Context): File =
        File(context.filesDir, "nes_roms").apply { if (!exists()) mkdirs() }

    private fun saveDir(context: Context): File =
        File(context.filesDir, "nes_saves").apply { if (!exists()) mkdirs() }

    fun listSavedRoms(context: Context): List<SavedNesRom> {
        val files = romDir(context).listFiles { f -> f.isFile && f.extension.equals("nes", ignoreCase = true) }
            ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.mapNotNull { file ->
            try {
                val bytes = file.readBytes()
                val cart = NesCartridge.parse(bytes)
                SavedNesRom(
                    id = file.name,
                    displayName = file.nameWithoutExtension.replace('_', ' '),
                    file = file,
                    sizeBytes = file.length(),
                    info = cart.info
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    fun importFromUri(context: Context, uri: Uri): SavedNesRom {
        val rawName = resolveDisplayName(context, uri) ?: "nes_game_${System.currentTimeMillis()}.nes"
        val cleanBase = rawName
            .substringBeforeLast('.')
            .ifBlank { "nes_game" }
            .replace(Regex("[^\\p{L}\\p{N}\\s._-]"), "")
            .trim()
            .take(64)
            .ifBlank { "nes_game_${System.currentTimeMillis()}" }

        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            val buf = ByteArrayOutputStream()
            val chunk = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(chunk)
                if (read <= 0) break
                total += read
                if (total > NesConsole.MAX_ROM_BYTES) {
                    throw NesRomException("حجم الملف كبير جداً (الحد الأقصى 4 MB لملفات NES)")
                }
                buf.write(chunk, 0, read)
            }
            buf.toByteArray()
        } ?: throw NesRomException("تعذر قراءة الملف المحدد")

        // Validate iNES header and mapper BEFORE writing to internal storage
        val cart = NesCartridge.parse(bytes)
        val targetName = "${cleanBase.replace(' ', '_')}.nes"
        val targetFile = File(romDir(context), targetName)
        targetFile.writeBytes(bytes)

        return SavedNesRom(
            id = targetFile.name,
            displayName = cleanBase,
            file = targetFile,
            sizeBytes = targetFile.length(),
            info = cart.info
        )
    }

    fun deleteRom(context: Context, rom: SavedNesRom) {
        rom.file.delete()
        sramFile(context, rom.id).delete()
        quickStateFile(context, rom.id).delete()
    }

    fun sramFile(context: Context, romId: String): File =
        File(saveDir(context), "$romId.sav")

    fun quickStateFile(context: Context, romId: String): File =
        File(saveDir(context), "$romId.state")

    fun hasQuickState(context: Context, romId: String): Boolean =
        quickStateFile(context, romId).exists()

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }
}

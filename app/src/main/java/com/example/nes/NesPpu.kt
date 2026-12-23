package com.example.nes

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Fast, scanline-accurate Ricoh 2C02 PPU (256x240 NTSC).
 * Implements Loopy scrolling (v/t/fineX/w), Sprite 0 hit, 8x8 & 8x16 sprites,
 * H/V flip, foreground/background priority, and MMC3 scanline IRQ ticking.
 */
class NesPpu(
    private val cartridge: NesCartridge,
    private val onNmi: () -> Unit
) {
    val frameBuffer = IntArray(WIDTH * HEIGHT) { 0xFF000000.toInt() }

    private val nameTables = ByteArray(4096) // Supports 4-screen mirroring natively
    private val paletteRam = ByteArray(32)
    val oam = ByteArray(256)

    // Scratch arrays reused per scanline (zero GC churn)
    private val bgOpaque = ByteArray(WIDTH)
    private val spriteDrawn = ByteArray(WIDTH)

    // Registers
    private var ctrl = 0     // $2000
    private var mask = 0     // $2001
    private var status = 0   // $2002
    private var oamAddr = 0  // $2003
    private var ioBus = 0
    private var dataBuffer = 0

    // Loopy internal scroll registers
    private var v = 0
    private var t = 0
    private var fineX = 0
    private var writeLatch = false

    // Timing
    var scanline = 0
        private set
    private var dot = 0
    private var frameRendered = false
    private var scanlineRendered = false

    fun reset() {
        nameTables.fill(0)
        paletteRam.fill(0)
        oam.fill(0)
        frameBuffer.fill(0xFF000000.toInt())
        ctrl = 0
        mask = 0
        status = 0
        oamAddr = 0
        ioBus = 0
        dataBuffer = 0
        v = 0
        t = 0
        fineX = 0
        writeLatch = false
        scanline = 0
        dot = 0
        frameRendered = false
        scanlineRendered = false
    }

    fun consumeFrameReady(): Boolean {
        val ready = frameRendered
        frameRendered = false
        return ready
    }

    fun cpuReadRegister(reg: Int): Int {
        return when (reg and 0x07) {
            2 -> {
                val res = (status and 0xE0) or (ioBus and 0x1F)
                status = status and 0x7F // Clear VBlank on read
                writeLatch = false
                ioBus = res
                res
            }
            4 -> {
                val res = oam[oamAddr and 0xFF].toInt() and 0xFF
                ioBus = res
                res
            }
            7 -> {
                val addr = v and 0x3FFF
                val value = ppuRead(addr)
                val out = if (addr < 0x3F00) {
                    val buffered = dataBuffer
                    dataBuffer = value
                    buffered
                } else {
                    // Palette reads update internal buffer with mirrored nametable beneath
                    dataBuffer = ppuRead(addr - 0x1000)
                    if ((mask and 0x01) != 0) value and 0x30 else value
                }
                v = (v + if ((ctrl and 0x04) != 0) 32 else 1) and 0x7FFF
                ioBus = out
                out
            }
            else -> ioBus
        }
    }

    fun cpuWriteRegister(reg: Int, value: Int) {
        val v8 = value and 0xFF
        ioBus = v8
        when (reg and 0x07) {
            0 -> {
                val prevNmi = (ctrl and 0x80) != 0
                ctrl = v8
                t = (t and 0xF3FF) or ((v8 and 0x03) shl 10)
                val nowNmi = (ctrl and 0x80) != 0
                if (!prevNmi && nowNmi && (status and 0x80) != 0) {
                    onNmi()
                }
            }
            1 -> mask = v8
            3 -> oamAddr = v8
            4 -> {
                oam[oamAddr and 0xFF] = v8.toByte()
                oamAddr = (oamAddr + 1) and 0xFF
            }
            5 -> {
                if (!writeLatch) {
                    fineX = v8 and 0x07
                    t = (t and 0xFFE0) or (v8 ushr 3)
                    writeLatch = true
                } else {
                    t = (t and 0x8FFF) or ((v8 and 0x07) shl 12)
                    t = (t and 0xFC1F) or ((v8 and 0xF8) shl 2)
                    writeLatch = false
                }
            }
            6 -> {
                if (!writeLatch) {
                    t = (t and 0x80FF) or ((v8 and 0x3F) shl 8)
                    t = t and 0x3FFF
                    writeLatch = true
                } else {
                    t = (t and 0xFF00) or v8
                    v = t
                    writeLatch = false
                }
            }
            7 -> {
                ppuWrite(v and 0x3FFF, v8)
                v = (v + if ((ctrl and 0x04) != 0) 32 else 1) and 0x7FFF
            }
        }
    }

    fun writeOamDma(readByte: (Int) -> Int, page: Int) {
        val base = (page and 0xFF) shl 8
        for (i in 0 until 256) {
            oam[(oamAddr + i) and 0xFF] = (readByte(base + i) and 0xFF).toByte()
        }
    }

    fun advanceCpuCycles(cpuCycles: Int) {
        dot += cpuCycles * 3
        while (true) {
            if (scanline < 240 && !scanlineRendered && dot >= 256) {
                scanlineRendered = true
                renderScanline(scanline)
                if ((mask and 0x18) != 0) {
                    incrementY()
                    copyX()
                    cartridge.onScanlineIrqTick()
                }
            }
            if (dot < 341) break
            dot -= 341
            scanlineRendered = false
            scanline++

            if (scanline == 241) {
                status = status or 0x80 // Enter VBlank
                frameRendered = true
                if ((ctrl and 0x80) != 0) {
                    onNmi()
                }
            } else if (scanline == 261) {
                // Pre-render scanline clears VBlank, Sprite 0 hit, and Sprite overflow
                status = status and 0x1F
                if ((mask and 0x18) != 0) {
                    copyX()
                    copyY()
                }
            } else if (scanline >= 262) {
                scanline = 0
                if ((mask and 0x18) != 0) {
                    copyX()
                    copyY()
                }
            }
        }
    }

    private fun mirrorNameTable(addr: Int): Int {
        val rel = (addr - 0x2000) and 0x0FFF
        val table = rel ushr 10
        val offset = rel and 0x03FF
        val mapped = when (cartridge.mirrorMode) {
            MirrorMode.HORIZONTAL -> if (table < 2) 0 else 1
            MirrorMode.VERTICAL -> table and 1
            MirrorMode.SINGLE_LOWER -> 0
            MirrorMode.SINGLE_UPPER -> 1
            MirrorMode.FOUR_SCREEN -> table
        }
        return (mapped shl 10) or offset
    }

    private fun mirrorPalette(addr: Int): Int {
        val idx = addr and 0x1F
        return if ((idx and 0x13) == 0x10) idx and 0x0F else idx
    }

    private fun ppuRead(addr: Int): Int {
        val a = addr and 0x3FFF
        return when {
            a < 0x2000 -> cartridge.ppuRead(a)
            a < 0x3F00 -> nameTables[mirrorNameTable(a)].toInt() and 0xFF
            else -> paletteRam[mirrorPalette(a)].toInt() and 0x3F
        }
    }

    private fun ppuWrite(addr: Int, value: Int) {
        val a = addr and 0x3FFF
        when {
            a < 0x2000 -> cartridge.ppuWrite(a, value)
            a < 0x3F00 -> nameTables[mirrorNameTable(a)] = value.toByte()
            else -> paletteRam[mirrorPalette(a)] = (value and 0x3F).toByte()
        }
    }

    private fun copyX() {
        v = (v and 0xFBE0) or (t and 0x041F)
    }

    private fun copyY() {
        v = (v and 0x841F) or (t and 0x7BE0)
    }

    private fun incrementY() {
        if ((v and 0x7000) != 0x7000) {
            v += 0x1000
        } else {
            v = v and 0x0FFF
            var y = (v and 0x03E0) ushr 5
            if (y == 29) {
                y = 0
                v = v xor 0x0800
            } else if (y == 31) {
                y = 0
            } else {
                y++
            }
            v = (v and 0xFC1F) or (y shl 5)
        }
    }

    private fun colorFromPalette(palIndex: Int): Int {
        val raw = paletteRam[mirrorPalette(palIndex)].toInt() and 0x3F
        val idx = if ((mask and 0x01) != 0) raw and 0x30 else raw
        val argb = NTSC_PALETTE[idx]
        val emphasis = (mask ushr 5) and 0x07
        if (emphasis == 0) return argb
        var r = (argb ushr 16) and 0xFF
        var g = (argb ushr 8) and 0xFF
        var b = argb and 0xFF
        if ((emphasis and 0x01) != 0) { g = (g * 4) / 5; b = (b * 4) / 5 }
        if ((emphasis and 0x02) != 0) { r = (r * 4) / 5; b = (b * 4) / 5 }
        if ((emphasis and 0x04) != 0) { r = (r * 4) / 5; g = (g * 4) / 5 }
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun renderScanline(y: Int) {
        val rowOffset = y * WIDTH
        val universalBg = colorFromPalette(0)
        val showBg = (mask and 0x08) != 0
        val showSprites = (mask and 0x10) != 0
        val showBgLeft = (mask and 0x02) != 0
        val showSpritesLeft = (mask and 0x04) != 0

        if (!showBg) {
            frameBuffer.fill(universalBg, rowOffset, rowOffset + WIDTH)
            bgOpaque.fill(0)
        } else {
            val bgTable = if ((ctrl and 0x10) != 0) 0x1000 else 0x0000
            var curV = v
            val fineY = (curV ushr 12) and 0x07
            var screenX = -fineX

            for (tileStep in 0..32) {
                val ntAddr = 0x2000 or (curV and 0x0FFF)
                val tileId = nameTables[mirrorNameTable(ntAddr)].toInt() and 0xFF
                val attrAddr = 0x23C0 or (curV and 0x0C00) or ((curV ushr 4) and 0x38) or ((curV ushr 2) and 0x07)
                val attrByte = nameTables[mirrorNameTable(attrAddr)].toInt() and 0xFF
                val shift = ((curV ushr 4) and 4) or (curV and 2)
                val paletteBase = ((attrByte ushr shift) and 0x03) shl 2

                val patternAddr = bgTable + tileId * 16 + fineY
                val loPlane = cartridge.ppuRead(patternAddr)
                val hiPlane = cartridge.ppuRead(patternAddr + 8)

                for (px in 0 until 8) {
                    val x = screenX + px
                    if (x in 0 until WIDTH) {
                        val bit = 7 - px
                        val colorBits = ((loPlane ushr bit) and 1) or (((hiPlane ushr bit) and 1) shl 1)
                        if (colorBits != 0 && (x >= 8 || showBgLeft)) {
                            frameBuffer[rowOffset + x] = colorFromPalette(paletteBase or colorBits)
                            bgOpaque[x] = 1
                        } else {
                            frameBuffer[rowOffset + x] = universalBg
                            bgOpaque[x] = 0
                        }
                    }
                }
                screenX += 8
                // Coarse X increment with nametable wrap
                if ((curV and 0x001F) == 31) {
                    curV = (curV and 0xFFE0) xor 0x0400
                } else {
                    curV++
                }
            }
        }

        if (!showSprites) return

        val spriteHeight = if ((ctrl and 0x20) != 0) 16 else 8
        val spriteTable8 = if ((ctrl and 0x08) != 0) 0x1000 else 0x0000
        spriteDrawn.fill(0)
        var visibleCount = 0

        for (i in 0 until 64) {
            val base = i * 4
            val spriteY = (oam[base].toInt() and 0xFF) + 1
            val row = y - spriteY
            if (row < 0 || row >= spriteHeight) continue

            visibleCount++
            if (visibleCount > 8) {
                status = status or 0x20 // Sprite overflow
                // Render only first 8 per hardware rule (prevents HUD glitches)
                break
            }

            val tileIndex = oam[base + 1].toInt() and 0xFF
            val attr = oam[base + 2].toInt() and 0xFF
            val spriteX = oam[base + 3].toInt() and 0xFF
            val flipH = (attr and 0x40) != 0
            val flipV = (attr and 0x80) != 0
            val behindBg = (attr and 0x20) != 0
            val paletteBase = 0x10 or ((attr and 0x03) shl 2)

            val r = if (flipV) (spriteHeight - 1 - row) else row
            val patternAddr = if (spriteHeight == 8) {
                spriteTable8 + tileIndex * 16 + r
            } else {
                val bank = (tileIndex and 1) shl 12
                val topTile = tileIndex and 0xFE
                val tileOff = if (r < 8) topTile * 16 + r else (topTile + 1) * 16 + (r - 8)
                bank + tileOff
            }

            val loPlane = cartridge.ppuRead(patternAddr)
            val hiPlane = cartridge.ppuRead(patternAddr + 8)

            for (px in 0 until 8) {
                val x = spriteX + px
                if (x >= WIDTH) break
                if (x < 8 && !showSpritesLeft) continue
                val bit = if (flipH) px else (7 - px)
                val colorBits = ((loPlane ushr bit) and 1) or (((hiPlane ushr bit) and 1) shl 1)
                if (colorBits == 0) continue

                // Sprite 0 hit detection (critical for Super Mario Bros., Castlevania, etc.)
                if (i == 0 && showBg && bgOpaque[x].toInt() != 0 && x < 255) {
                    if (x >= 8 || (showBgLeft && showSpritesLeft)) {
                        status = status or 0x40
                    }
                }

                // Earlier OAM sprite has priority over later sprites
                if (spriteDrawn[x].toInt() == 0) {
                    spriteDrawn[x] = 1
                    if (!behindBg || bgOpaque[x].toInt() == 0) {
                        frameBuffer[rowOffset + x] = colorFromPalette(paletteBase or colorBits)
                    }
                }
            }
        }
    }

    fun saveState(out: DataOutputStream) {
        out.write(nameTables)
        out.write(paletteRam)
        out.write(oam)
        out.writeInt(ctrl)
        out.writeInt(mask)
        out.writeInt(status)
        out.writeInt(oamAddr)
        out.writeInt(ioBus)
        out.writeInt(dataBuffer)
        out.writeInt(v)
        out.writeInt(t)
        out.writeInt(fineX)
        out.writeBoolean(writeLatch)
        out.writeInt(scanline)
        out.writeInt(dot)
        out.writeBoolean(scanlineRendered)
    }

    fun loadState(input: DataInputStream) {
        input.readFully(nameTables)
        input.readFully(paletteRam)
        input.readFully(oam)
        ctrl = input.readInt()
        mask = input.readInt()
        status = input.readInt()
        oamAddr = input.readInt()
        ioBus = input.readInt()
        dataBuffer = input.readInt()
        v = input.readInt()
        t = input.readInt()
        fineX = input.readInt()
        writeLatch = input.readBoolean()
        scanline = input.readInt()
        dot = input.readInt()
        scanlineRendered = input.readBoolean()
        frameRendered = false
    }

    companion object {
        const val WIDTH = 256
        const val HEIGHT = 240

        // Authentic vibrant 64-color NTSC 2C02 hardware palette (ARGB)
        private val NTSC_PALETTE = intArrayOf(
            0xFF666666.toInt(), 0xFF002A88.toInt(), 0xFF1412A7.toInt(), 0xFF3B00A4.toInt(),
            0xFF5C007E.toInt(), 0xFF6E0040.toInt(), 0xFF6C0600.toInt(), 0xFF561D00.toInt(),
            0xFF333500.toInt(), 0xFF0B4800.toInt(), 0xFF005200.toInt(), 0xFF004F08.toInt(),
            0xFF00404D.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(),

            0xFFADADAD.toInt(), 0xFF155FD9.toInt(), 0xFF4240FF.toInt(), 0xFF7527FE.toInt(),
            0xFFA01ACC.toInt(), 0xFFB71E7B.toInt(), 0xFFB53120.toInt(), 0xFF994E00.toInt(),
            0xFF6B6D00.toInt(), 0xFF388700.toInt(), 0xFF0C9300.toInt(), 0xFF008F32.toInt(),
            0xFF007C8D.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(),

            0xFFFFFEFF.toInt(), 0xFF64B0FF.toInt(), 0xFF9290FF.toInt(), 0xFFC676FF.toInt(),
            0xFFF36AFF.toInt(), 0xFFFE6ECC.toInt(), 0xFFFE8170.toInt(), 0xFFEA9E22.toInt(),
            0xFFBCBE00.toInt(), 0xFF88D800.toInt(), 0xFF5CE430.toInt(), 0xFF45E082.toInt(),
            0xFF48CDDE.toInt(), 0xFF4F4F4F.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(),

            0xFFFFFEFF.toInt(), 0xFFC0DFFF.toInt(), 0xFFD3D2FF.toInt(), 0xFFE8C8FF.toInt(),
            0xFFFBC2FF.toInt(), 0xFFFEC4EA.toInt(), 0xFFFECCC5.toInt(), 0xFFF7D8A5.toInt(),
            0xFFE4E594.toInt(), 0xFFCFEF96.toInt(), 0xFFBDF4AB.toInt(), 0xFFB3F3CC.toInt(),
            0xFFB5EBF2.toInt(), 0xFFB8B8B8.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt()
        )
    }
}

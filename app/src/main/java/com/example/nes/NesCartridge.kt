package com.example.nes

import java.io.DataInputStream
import java.io.DataOutputStream

enum class MirrorMode(val id: Int) {
    HORIZONTAL(0),
    VERTICAL(1),
    SINGLE_LOWER(2),
    SINGLE_UPPER(3),
    FOUR_SCREEN(4);

    companion object {
        fun fromId(id: Int): MirrorMode = entries.firstOrNull { it.id == id } ?: HORIZONTAL
    }
}

data class NesRomInfo(
    val mapperId: Int,
    val mapperName: String,
    val prgSizeKb: Int,
    val chrSizeKb: Int,
    val hasBatteryRam: Boolean,
    val mirrorMode: MirrorMode
)

class NesRomException(message: String) : IllegalArgumentException(message)

/**
 * Pure-Kotlin iNES 1.0 / NES 2.0 cartridge loader with integrated mappers:
 * 0 (NROM), 1 (MMC1), 2 (UxROM), 3 (CNROM), 4 (MMC3 + scanline IRQ),
 * 7 (AxROM), 11 (Color Dreams), and 66 (GxROM).
 */
class NesCartridge private constructor(
    val mapperId: Int,
    val prgRom: ByteArray,
    val chrMem: ByteArray,
    val isChrRam: Boolean,
    val hasBatteryRam: Boolean,
    private val initialMirror: MirrorMode
) {
    val prgRam = ByteArray(8 * 1024)
    private val prgBankCount16k = (prgRom.size / 16384).coerceAtLeast(1)
    private val prgBankCount8k = (prgRom.size / 8192).coerceAtLeast(1)
    private val prgBankCount32k = (prgRom.size / 32768).coerceAtLeast(1)
    private val chrBankCount8k = (chrMem.size / 8192).coerceAtLeast(1)
    private val chrBankCount4k = (chrMem.size / 4096).coerceAtLeast(1)
    private val chrBankCount1k = (chrMem.size / 1024).coerceAtLeast(1)

    var mirrorMode: MirrorMode = initialMirror
        private set

    var irqPending: Boolean = false
        private set

    // Mapper 1 (MMC1)
    private var mmc1Shift = 0x10
    private var mmc1Control = 0x0C
    private var mmc1Chr0 = 0
    private var mmc1Chr1 = 0
    private var mmc1Prg = 0
    private var mmc1LastWriteCycle = -100L

    // Mapper 2 / 3 / 7 / 11 / 66
    private var simplePrgBank = 0
    private var simpleChrBank = 0

    // Mapper 4 (MMC3)
    private var mmc3BankSelect = 0
    private val mmc3Regs = IntArray(8)
    private var mmc3IrqLatch = 0
    private var mmc3IrqCounter = 0
    private var mmc3IrqReload = false
    private var mmc3IrqEnabled = false
    private var mmc3PrgRamEnabled = true

    val info: NesRomInfo
        get() = NesRomInfo(
            mapperId = mapperId,
            mapperName = mapperNameFor(mapperId),
            prgSizeKb = prgRom.size / 1024,
            chrSizeKb = if (isChrRam) 0 else chrMem.size / 1024,
            hasBatteryRam = hasBatteryRam,
            mirrorMode = initialMirror
        )

    fun reset() {
        mirrorMode = initialMirror
        irqPending = false
        mmc1Shift = 0x10
        mmc1Control = 0x0C
        mmc1Chr0 = 0
        mmc1Chr1 = 0
        mmc1Prg = 0
        mmc1LastWriteCycle = -100L
        simplePrgBank = 0
        simpleChrBank = 0
        mmc3BankSelect = 0
        mmc3Regs.fill(0)
        mmc3IrqLatch = 0
        mmc3IrqCounter = 0
        mmc3IrqReload = false
        mmc3IrqEnabled = false
        mmc3PrgRamEnabled = true
    }

    fun loadBatteryRam(data: ByteArray) {
        if (data.size == prgRam.size) {
            System.arraycopy(data, 0, prgRam, 0, prgRam.size)
        }
    }

    fun clearIrq() {
        irqPending = false
    }

    fun cpuRead(addr: Int): Int {
        if (addr in 0x6000..0x7FFF) {
            if (mapperId == 4 && !mmc3PrgRamEnabled) return 0
            return prgRam[addr - 0x6000].toInt() and 0xFF
        }
        if (addr < 0x8000) return 0
        val offset = when (mapperId) {
            0, 3 -> {
                if (prgBankCount16k == 1) (addr - 0x8000) and 0x3FFF
                else (addr - 0x8000) and 0x7FFF
            }
            1 -> readMmc1PrgOffset(addr)
            2 -> {
                if (addr < 0xC000) {
                    (simplePrgBank % prgBankCount16k) * 16384 + (addr - 0x8000)
                } else {
                    (prgBankCount16k - 1) * 16384 + (addr - 0xC000)
                }
            }
            4 -> readMmc3PrgOffset(addr)
            7, 11, 66 -> (simplePrgBank % prgBankCount32k) * 32768 + (addr - 0x8000)
            else -> (addr - 0x8000) % prgRom.size
        }
        return prgRom[offset % prgRom.size].toInt() and 0xFF
    }

    fun cpuWrite(addr: Int, value: Int, cpuCycle: Long) {
        val v = value and 0xFF
        if (addr in 0x6000..0x7FFF) {
            if (mapperId == 4 && !mmc3PrgRamEnabled) return
            prgRam[addr - 0x6000] = v.toByte()
            return
        }
        if (addr < 0x8000) return
        when (mapperId) {
            0 -> Unit
            1 -> writeMmc1(addr, v, cpuCycle)
            2 -> simplePrgBank = v and 0x0F
            3 -> simpleChrBank = v and 0x0F
            4 -> writeMmc3(addr, v)
            7 -> {
                simplePrgBank = v and 0x07
                mirrorMode = if ((v and 0x10) != 0) MirrorMode.SINGLE_UPPER else MirrorMode.SINGLE_LOWER
            }
            11 -> {
                simplePrgBank = v and 0x03
                simpleChrBank = (v ushr 4) and 0x0F
            }
            66 -> {
                simpleChrBank = v and 0x03
                simplePrgBank = (v ushr 4) and 0x03
            }
        }
    }

    fun ppuRead(addr: Int): Int {
        val a = addr and 0x1FFF
        val offset = mapChrOffset(a)
        return chrMem[offset % chrMem.size].toInt() and 0xFF
    }

    fun ppuWrite(addr: Int, value: Int) {
        if (!isChrRam) return
        val a = addr and 0x1FFF
        val offset = mapChrOffset(a)
        chrMem[offset % chrMem.size] = (value and 0xFF).toByte()
    }

    fun onScanlineIrqTick() {
        if (mapperId != 4) return
        if (mmc3IrqCounter == 0 || mmc3IrqReload) {
            mmc3IrqCounter = mmc3IrqLatch
            mmc3IrqReload = false
        } else {
            mmc3IrqCounter--
        }
        if (mmc3IrqCounter == 0 && mmc3IrqEnabled) {
            irqPending = true
        }
    }

    private fun readMmc1PrgOffset(addr: Int): Int {
        val prgMode = (mmc1Control ushr 2) and 0x03
        val bank = mmc1Prg and 0x0F
        return when (prgMode) {
            0, 1 -> ((bank and 0x0E) % prgBankCount16k) * 16384 + (addr - 0x8000)
            2 -> {
                if (addr < 0xC000) addr - 0x8000
                else (bank % prgBankCount16k) * 16384 + (addr - 0xC000)
            }
            else -> {
                if (addr < 0xC000) (bank % prgBankCount16k) * 16384 + (addr - 0x8000)
                else (prgBankCount16k - 1) * 16384 + (addr - 0xC000)
            }
        }
    }

    private fun writeMmc1(addr: Int, v: Int, cpuCycle: Long) {
        if ((v and 0x80) != 0) {
            mmc1Shift = 0x10
            mmc1Control = mmc1Control or 0x0C
            mmc1LastWriteCycle = cpuCycle
            return
        }
        // Hardware ignores consecutive-cycle data writes (e.g. RMW instructions like INC $FFFF)
        if (cpuCycle - mmc1LastWriteCycle < 2L) {
            mmc1LastWriteCycle = cpuCycle
            return
        }
        mmc1LastWriteCycle = cpuCycle

        val complete = (mmc1Shift and 1) != 0
        mmc1Shift = (mmc1Shift ushr 1) or ((v and 1) shl 4)
        if (complete) {
            val regVal = mmc1Shift and 0x1F
            when ((addr ushr 13) and 0x03) {
                0 -> {
                    mmc1Control = regVal
                    mirrorMode = when (regVal and 0x03) {
                        0 -> MirrorMode.SINGLE_LOWER
                        1 -> MirrorMode.SINGLE_UPPER
                        2 -> MirrorMode.VERTICAL
                        else -> MirrorMode.HORIZONTAL
                    }
                }
                1 -> mmc1Chr0 = regVal
                2 -> mmc1Chr1 = regVal
                3 -> mmc1Prg = regVal
            }
            mmc1Shift = 0x10
        }
    }

    private fun readMmc3PrgOffset(addr: Int): Int {
        val prgSwap = (mmc3BankSelect and 0x40) != 0
        val secondLast = (prgBankCount8k - 2).coerceAtLeast(0)
        val last = (prgBankCount8k - 1).coerceAtLeast(0)
        val bank = when ((addr ushr 13) and 0x03) {
            0 -> if (prgSwap) secondLast else (mmc3Regs[6] and 0x3F)
            1 -> mmc3Regs[7] and 0x3F
            2 -> if (prgSwap) (mmc3Regs[6] and 0x3F) else secondLast
            else -> last
        }
        return (bank % prgBankCount8k) * 8192 + (addr and 0x1FFF)
    }

    private fun writeMmc3(addr: Int, v: Int) {
        val even = (addr and 1) == 0
        when {
            addr < 0xA000 -> {
                if (even) mmc3BankSelect = v
                else mmc3Regs[mmc3BankSelect and 0x07] = v
            }
            addr < 0xC000 -> {
                if (even) {
                    if (initialMirror != MirrorMode.FOUR_SCREEN) {
                        mirrorMode = if ((v and 1) != 0) MirrorMode.HORIZONTAL else MirrorMode.VERTICAL
                    }
                } else {
                    mmc3PrgRamEnabled = (v and 0x80) != 0
                }
            }
            addr < 0xE000 -> {
                if (even) mmc3IrqLatch = v
                else mmc3IrqReload = true
            }
            else -> {
                if (even) {
                    mmc3IrqEnabled = false
                    irqPending = false
                } else {
                    mmc3IrqEnabled = true
                }
            }
        }
    }

    private fun mapChrOffset(addr: Int): Int {
        if (isChrRam && mapperId != 1 && mapperId != 4) return addr
        return when (mapperId) {
            0, 2, 7 -> addr
            1 -> {
                if ((mmc1Control and 0x10) == 0) {
                    ((mmc1Chr0 and 0x1E) ushr 1) % chrBankCount8k * 8192 + addr
                } else {
                    if (addr < 0x1000) (mmc1Chr0 % chrBankCount4k) * 4096 + addr
                    else (mmc1Chr1 % chrBankCount4k) * 4096 + (addr - 0x1000)
                }
            }
            3, 11, 66 -> (simpleChrBank % chrBankCount8k) * 8192 + addr
            4 -> {
                val chrInvert = (mmc3BankSelect and 0x80) != 0
                val a = if (chrInvert) addr xor 0x1000 else addr
                val bank1k = when (a ushr 10) {
                    0 -> mmc3Regs[0] and 0xFE
                    1 -> (mmc3Regs[0] and 0xFE) or 1
                    2 -> mmc3Regs[1] and 0xFE
                    3 -> (mmc3Regs[1] and 0xFE) or 1
                    4 -> mmc3Regs[2]
                    5 -> mmc3Regs[3]
                    6 -> mmc3Regs[4]
                    else -> mmc3Regs[5]
                }
                (bank1k % chrBankCount1k) * 1024 + (a and 0x03FF)
            }
            else -> addr
        }
    }

    fun saveState(out: DataOutputStream) {
        out.writeInt(mirrorMode.id)
        out.writeBoolean(irqPending)
        out.write(prgRam)
        if (isChrRam) out.write(chrMem)
        out.writeInt(mmc1Shift)
        out.writeInt(mmc1Control)
        out.writeInt(mmc1Chr0)
        out.writeInt(mmc1Chr1)
        out.writeInt(mmc1Prg)
        out.writeLong(mmc1LastWriteCycle)
        out.writeInt(simplePrgBank)
        out.writeInt(simpleChrBank)
        out.writeInt(mmc3BankSelect)
        for (i in 0 until 8) out.writeInt(mmc3Regs[i])
        out.writeInt(mmc3IrqLatch)
        out.writeInt(mmc3IrqCounter)
        out.writeBoolean(mmc3IrqReload)
        out.writeBoolean(mmc3IrqEnabled)
        out.writeBoolean(mmc3PrgRamEnabled)
    }

    fun loadState(input: DataInputStream) {
        mirrorMode = MirrorMode.fromId(input.readInt())
        irqPending = input.readBoolean()
        input.readFully(prgRam)
        if (isChrRam) input.readFully(chrMem)
        mmc1Shift = input.readInt()
        mmc1Control = input.readInt()
        mmc1Chr0 = input.readInt()
        mmc1Chr1 = input.readInt()
        mmc1Prg = input.readInt()
        mmc1LastWriteCycle = input.readLong()
        simplePrgBank = input.readInt()
        simpleChrBank = input.readInt()
        mmc3BankSelect = input.readInt()
        for (i in 0 until 8) mmc3Regs[i] = input.readInt()
        mmc3IrqLatch = input.readInt()
        mmc3IrqCounter = input.readInt()
        mmc3IrqReload = input.readBoolean()
        mmc3IrqEnabled = input.readBoolean()
        mmc3PrgRamEnabled = input.readBoolean()
    }

    companion object {
        val SUPPORTED_MAPPERS = setOf(0, 1, 2, 3, 4, 7, 11, 66)

        fun mapperNameFor(id: Int): String = when (id) {
            0 -> "NROM"
            1 -> "MMC1"
            2 -> "UxROM"
            3 -> "CNROM"
            4 -> "MMC3"
            7 -> "AxROM"
            11 -> "Color Dreams"
            66 -> "GxROM"
            else -> "Mapper $id"
        }

        fun isValidInesHeader(bytes: ByteArray): Boolean {
            return bytes.size >= 16 &&
                bytes[0] == 0x4E.toByte() && // 'N'
                bytes[1] == 0x45.toByte() && // 'E'
                bytes[2] == 0x53.toByte() && // 'S'
                bytes[3] == 0x1A.toByte()
        }

        fun parse(bytes: ByteArray): NesCartridge {
            if (!isValidInesHeader(bytes)) {
                throw NesRomException("الملف ليس بصيغة NES صالحة (.nes)")
            }
            val flags6 = bytes[6].toInt() and 0xFF
            val flags7 = bytes[7].toInt() and 0xFF
            val isNes2 = (flags7 and 0x0C) == 0x08

            var prgBanks = bytes[4].toInt() and 0xFF
            var chrBanks = bytes[5].toInt() and 0xFF
            val mapperLow = flags6 ushr 4
            val mapperMid = flags7 and 0xF0
            var mapperId = mapperLow or mapperMid

            if (isNes2) {
                val flags8 = bytes[8].toInt() and 0xFF
                val flags9 = bytes[9].toInt() and 0xFF
                mapperId = mapperId or ((flags8 and 0x0F) shl 8)
                prgBanks = prgBanks or ((flags9 and 0x0F) shl 8)
                chrBanks = chrBanks or ((flags9 ushr 4) shl 8)
            } else if ((bytes[12].toInt() or bytes[13].toInt() or bytes[14].toInt() or bytes[15].toInt()) != 0) {
                // Dirty archaic iNES header ("DiskDude!") — ignore upper nibble in flags7
                mapperId = mapperLow
            }

            if (mapperId !in SUPPORTED_MAPPERS) {
                throw NesRomException("نوع المابر (Mapper $mapperId) غير مدعوم حالياً. المدعومة: 0, 1, 2, 3, 4, 7, 11, 66")
            }

            val hasTrainer = (flags6 and 0x04) != 0
            val hasBattery = (flags6 and 0x02) != 0
            val mirror = when {
                (flags6 and 0x08) != 0 -> MirrorMode.FOUR_SCREEN
                (flags6 and 0x01) != 0 -> MirrorMode.VERTICAL
                else -> MirrorMode.HORIZONTAL
            }

            val prgSize = prgBanks * 16384
            val chrSize = chrBanks * 8192
            if (prgSize <= 0) {
                throw NesRomException("ملف اللعبة فارغ أو تالف (PRG = 0)")
            }

            val dataStart = 16 + if (hasTrainer) 512 else 0
            if (bytes.size < dataStart + prgSize) {
                throw NesRomException("ملف اللعبة غير مكتمل أو مقصوص")
            }

            val prgRom = bytes.copyOfRange(dataStart, dataStart + prgSize)
            val isChrRam = chrSize == 0
            val chrMem = if (isChrRam) {
                ByteArray(8192)
            } else {
                val chrEnd = (dataStart + prgSize + chrSize).coerceAtMost(bytes.size)
                val out = ByteArray(chrSize)
                val available = (chrEnd - (dataStart + prgSize)).coerceAtLeast(0)
                if (available > 0) {
                    System.arraycopy(bytes, dataStart + prgSize, out, 0, available)
                }
                out
            }

            return NesCartridge(
                mapperId = mapperId,
                prgRom = prgRom,
                chrMem = chrMem,
                isChrRam = isChrRam,
                hasBatteryRam = hasBattery,
                initialMirror = mirror
            )
        }
    }
}

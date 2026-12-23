package com.example.nes

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Ricoh 2A03 (MOS 6502 without BCD arithmetic) CPU implementation.
 * Zero per-instruction object allocation for smooth 60 FPS Android execution.
 */
class NesCpu(
    private val readMem: (Int) -> Int,
    private val writeMem: (Int, Int) -> Unit
) {
    var a: Int = 0
    var x: Int = 0
    var y: Int = 0
    var sp: Int = 0xFD
    var pc: Int = 0
    var status: Int = FLAG_I or FLAG_U
    var totalCycles: Long = 0L
    var stallCycles: Int = 0

    private var nmiPending: Boolean = false
    private var irqPending: Boolean = false

    fun reset() {
        a = 0
        x = 0
        y = 0
        sp = 0xFD
        status = FLAG_I or FLAG_U
        pc = read16(0xFFFC)
        totalCycles = 7L
        stallCycles = 0
        nmiPending = false
        irqPending = false
    }

    fun triggerNmi() {
        nmiPending = true
    }

    fun setIrqLine(active: Boolean) {
        irqPending = active
    }

    fun addDmaStall() {
        stallCycles += if ((totalCycles and 1L) == 1L) 514 else 513
    }

    private fun read(addr: Int): Int = readMem(addr and 0xFFFF) and 0xFF
    private fun write(addr: Int, value: Int) = writeMem(addr and 0xFFFF, value and 0xFF)

    private fun read16(addr: Int): Int {
        val lo = read(addr)
        val hi = read(addr + 1)
        return lo or (hi shl 8)
    }

    private fun read16Bug(addr: Int): Int {
        val lo = read(addr)
        val hiAddr = (addr and 0xFF00) or ((addr + 1) and 0x00FF)
        val hi = read(hiAddr)
        return lo or (hi shl 8)
    }

    private fun push(v: Int) {
        write(0x0100 or sp, v)
        sp = (sp - 1) and 0xFF
    }

    private fun pull(): Int {
        sp = (sp + 1) and 0xFF
        return read(0x0100 or sp)
    }

    private fun push16(v: Int) {
        push((v ushr 8) and 0xFF)
        push(v and 0xFF)
    }

    private fun pull16(): Int {
        val lo = pull()
        val hi = pull()
        return lo or (hi shl 8)
    }

    private fun setFlag(mask: Int, on: Boolean) {
        status = if (on) status or mask else status and mask.inv()
    }

    private fun setZN(v: Int) {
        val b = v and 0xFF
        status = (status and (FLAG_Z or FLAG_N).inv()) or
            (if (b == 0) FLAG_Z else 0) or
            (b and FLAG_N)
    }

    private fun adc(v: Int) {
        val carryIn = if ((status and FLAG_C) != 0) 1 else 0
        val sum = a + v + carryIn
        val overflow = ((a xor sum) and (v xor sum) and 0x80) != 0
        setFlag(FLAG_C, sum > 0xFF)
        setFlag(FLAG_V, overflow)
        a = sum and 0xFF
        setZN(a)
    }

    private fun compare(reg: Int, v: Int) {
        val diff = reg - v
        setFlag(FLAG_C, reg >= v)
        setZN(diff)
    }

    private fun branch(condition: Boolean): Int {
        val raw = read(pc)
        pc = (pc + 1) and 0xFFFF
        if (!condition) return 2
        val offset = if (raw < 128) raw else raw - 256
        val next = (pc + offset) and 0xFFFF
        val extra = if ((next and 0xFF00) != (pc and 0xFF00)) 2 else 1
        pc = next
        return 2 + extra
    }

    private fun addrZp(): Int {
        val a = read(pc)
        pc = (pc + 1) and 0xFFFF
        return a
    }

    private fun addrZpX(): Int = (addrZp() + x) and 0xFF
    private fun addrZpY(): Int = (addrZp() + y) and 0xFF

    private fun addrAbs(): Int {
        val lo = read(pc)
        val hi = read(pc + 1)
        pc = (pc + 2) and 0xFFFF
        return lo or (hi shl 8)
    }

    private fun addrAbsX(crossPenalty: Boolean): Int {
        val base = addrAbs()
        val addr = (base + x) and 0xFFFF
        if (crossPenalty && (base and 0xFF00) != (addr and 0xFF00)) pageCrossed = true
        return addr
    }

    private fun addrAbsY(crossPenalty: Boolean): Int {
        val base = addrAbs()
        val addr = (base + y) and 0xFFFF
        if (crossPenalty && (base and 0xFF00) != (addr and 0xFF00)) pageCrossed = true
        return addr
    }

    private fun addrIndX(): Int {
        val ptr = (addrZp() + x) and 0xFF
        val lo = read(ptr)
        val hi = read((ptr + 1) and 0xFF)
        return lo or (hi shl 8)
    }

    private fun addrIndY(crossPenalty: Boolean): Int {
        val ptr = addrZp()
        val lo = read(ptr)
        val hi = read((ptr + 1) and 0xFF)
        val base = lo or (hi shl 8)
        val addr = (base + y) and 0xFFFF
        if (crossPenalty && (base and 0xFF00) != (addr and 0xFF00)) pageCrossed = true
        return addr
    }

    private var pageCrossed = false

    private fun aslVal(v: Int): Int {
        setFlag(FLAG_C, (v and 0x80) != 0)
        val r = (v shl 1) and 0xFF
        setZN(r)
        return r
    }

    private fun lsrVal(v: Int): Int {
        setFlag(FLAG_C, (v and 0x01) != 0)
        val r = v ushr 1
        setZN(r)
        return r
    }

    private fun rolVal(v: Int): Int {
        val c = if ((status and FLAG_C) != 0) 1 else 0
        setFlag(FLAG_C, (v and 0x80) != 0)
        val r = ((v shl 1) or c) and 0xFF
        setZN(r)
        return r
    }

    private fun rorVal(v: Int): Int {
        val c = if ((status and FLAG_C) != 0) 0x80 else 0
        setFlag(FLAG_C, (v and 0x01) != 0)
        val r = (v ushr 1) or c
        setZN(r)
        return r
    }

    private fun handleInterrupt(vector: Int): Int {
        push16(pc)
        push((status and FLAG_B.inv()) or FLAG_U)
        status = status or FLAG_I
        pc = read16(vector)
        return 7
    }

    /** Executes one 6502 instruction (or drains DMA stall) and returns elapsed CPU cycles. */
    fun step(): Int {
        if (stallCycles > 0) {
            val spent = stallCycles.coerceAtMost(8)
            stallCycles -= spent
            totalCycles += spent
            return spent
        }
        if (nmiPending) {
            nmiPending = false
            val c = handleInterrupt(0xFFFA)
            totalCycles += c
            return c
        }
        if (irqPending && (status and FLAG_I) == 0) {
            val c = handleInterrupt(0xFFFE)
            totalCycles += c
            return c
        }

        pageCrossed = false
        val op = read(pc)
        pc = (pc + 1) and 0xFFFF

        val cycles = when (op) {
            // LDA
            0xA9 -> { a = read(pc); pc = (pc + 1) and 0xFFFF; setZN(a); 2 }
            0xA5 -> { a = read(addrZp()); setZN(a); 3 }
            0xB5 -> { a = read(addrZpX()); setZN(a); 4 }
            0xAD -> { a = read(addrAbs()); setZN(a); 4 }
            0xBD -> { a = read(addrAbsX(true)); setZN(a); 4 }
            0xB9 -> { a = read(addrAbsY(true)); setZN(a); 4 }
            0xA1 -> { a = read(addrIndX()); setZN(a); 6 }
            0xB1 -> { a = read(addrIndY(true)); setZN(a); 5 }

            // LDX
            0xA2 -> { x = read(pc); pc = (pc + 1) and 0xFFFF; setZN(x); 2 }
            0xA6 -> { x = read(addrZp()); setZN(x); 3 }
            0xB6 -> { x = read(addrZpY()); setZN(x); 4 }
            0xAE -> { x = read(addrAbs()); setZN(x); 4 }
            0xBE -> { x = read(addrAbsY(true)); setZN(x); 4 }

            // LDY
            0xA0 -> { y = read(pc); pc = (pc + 1) and 0xFFFF; setZN(y); 2 }
            0xA4 -> { y = read(addrZp()); setZN(y); 3 }
            0xB4 -> { y = read(addrZpX()); setZN(y); 4 }
            0xAC -> { y = read(addrAbs()); setZN(y); 4 }
            0xBC -> { y = read(addrAbsX(true)); setZN(y); 4 }

            // STA
            0x85 -> { write(addrZp(), a); 3 }
            0x95 -> { write(addrZpX(), a); 4 }
            0x8D -> { write(addrAbs(), a); 4 }
            0x9D -> { write(addrAbsX(false), a); 5 }
            0x99 -> { write(addrAbsY(false), a); 5 }
            0x81 -> { write(addrIndX(), a); 6 }
            0x91 -> { write(addrIndY(false), a); 6 }

            // STX
            0x86 -> { write(addrZp(), x); 3 }
            0x96 -> { write(addrZpY(), x); 4 }
            0x8E -> { write(addrAbs(), x); 4 }

            // STY
            0x84 -> { write(addrZp(), y); 3 }
            0x94 -> { write(addrZpX(), y); 4 }
            0x8C -> { write(addrAbs(), y); 4 }

            // Transfers
            0xAA -> { x = a; setZN(x); 2 }
            0xA8 -> { y = a; setZN(y); 2 }
            0x8A -> { a = x; setZN(a); 2 }
            0x98 -> { a = y; setZN(a); 2 }
            0xBA -> { x = sp; setZN(x); 2 }
            0x9A -> { sp = x; 2 }

            // Stack
            0x48 -> { push(a); 3 }
            0x68 -> { a = pull(); setZN(a); 4 }
            0x08 -> { push(status or FLAG_B or FLAG_U); 3 }
            0x28 -> { status = (pull() and FLAG_B.inv()) or FLAG_U; 4 }

            // AND
            0x29 -> { a = a and read(pc); pc = (pc + 1) and 0xFFFF; setZN(a); 2 }
            0x25 -> { a = a and read(addrZp()); setZN(a); 3 }
            0x35 -> { a = a and read(addrZpX()); setZN(a); 4 }
            0x2D -> { a = a and read(addrAbs()); setZN(a); 4 }
            0x3D -> { a = a and read(addrAbsX(true)); setZN(a); 4 }
            0x39 -> { a = a and read(addrAbsY(true)); setZN(a); 4 }
            0x21 -> { a = a and read(addrIndX()); setZN(a); 6 }
            0x31 -> { a = a and read(addrIndY(true)); setZN(a); 5 }

            // ORA
            0x09 -> { a = a or read(pc); pc = (pc + 1) and 0xFFFF; setZN(a); 2 }
            0x05 -> { a = a or read(addrZp()); setZN(a); 3 }
            0x15 -> { a = a or read(addrZpX()); setZN(a); 4 }
            0x0D -> { a = a or read(addrAbs()); setZN(a); 4 }
            0x1D -> { a = a or read(addrAbsX(true)); setZN(a); 4 }
            0x19 -> { a = a or read(addrAbsY(true)); setZN(a); 4 }
            0x01 -> { a = a or read(addrIndX()); setZN(a); 6 }
            0x11 -> { a = a or read(addrIndY(true)); setZN(a); 5 }

            // EOR
            0x49 -> { a = a xor read(pc); pc = (pc + 1) and 0xFFFF; setZN(a); 2 }
            0x45 -> { a = a xor read(addrZp()); setZN(a); 3 }
            0x55 -> { a = a xor read(addrZpX()); setZN(a); 4 }
            0x4D -> { a = a xor read(addrAbs()); setZN(a); 4 }
            0x5D -> { a = a xor read(addrAbsX(true)); setZN(a); 4 }
            0x59 -> { a = a xor read(addrAbsY(true)); setZN(a); 4 }
            0x41 -> { a = a xor read(addrIndX()); setZN(a); 6 }
            0x51 -> { a = a xor read(addrIndY(true)); setZN(a); 5 }

            // BIT
            0x24 -> {
                val v = read(addrZp())
                setFlag(FLAG_Z, (a and v) == 0)
                setFlag(FLAG_V, (v and 0x40) != 0)
                setFlag(FLAG_N, (v and 0x80) != 0)
                3
            }
            0x2C -> {
                val v = read(addrAbs())
                setFlag(FLAG_Z, (a and v) == 0)
                setFlag(FLAG_V, (v and 0x40) != 0)
                setFlag(FLAG_N, (v and 0x80) != 0)
                4
            }

            // ADC
            0x69 -> { adc(read(pc)); pc = (pc + 1) and 0xFFFF; 2 }
            0x65 -> { adc(read(addrZp())); 3 }
            0x75 -> { adc(read(addrZpX())); 4 }
            0x6D -> { adc(read(addrAbs())); 4 }
            0x7D -> { adc(read(addrAbsX(true))); 4 }
            0x79 -> { adc(read(addrAbsY(true))); 4 }
            0x61 -> { adc(read(addrIndX())); 6 }
            0x71 -> { adc(read(addrIndY(true))); 5 }

            // SBC (+ unofficial 0xEB)
            0xE9, 0xEB -> { adc(read(pc) xor 0xFF); pc = (pc + 1) and 0xFFFF; 2 }
            0xE5 -> { adc(read(addrZp()) xor 0xFF); 3 }
            0xF5 -> { adc(read(addrZpX()) xor 0xFF); 4 }
            0xED -> { adc(read(addrAbs()) xor 0xFF); 4 }
            0xFD -> { adc(read(addrAbsX(true)) xor 0xFF); 4 }
            0xF9 -> { adc(read(addrAbsY(true)) xor 0xFF); 4 }
            0xE1 -> { adc(read(addrIndX()) xor 0xFF); 6 }
            0xF1 -> { adc(read(addrIndY(true)) xor 0xFF); 5 }

            // CMP
            0xC9 -> { compare(a, read(pc)); pc = (pc + 1) and 0xFFFF; 2 }
            0xC5 -> { compare(a, read(addrZp())); 3 }
            0xD5 -> { compare(a, read(addrZpX())); 4 }
            0xCD -> { compare(a, read(addrAbs())); 4 }
            0xDD -> { compare(a, read(addrAbsX(true))); 4 }
            0xD9 -> { compare(a, read(addrAbsY(true))); 4 }
            0xC1 -> { compare(a, read(addrIndX())); 6 }
            0xD1 -> { compare(a, read(addrIndY(true))); 5 }

            // CPX
            0xE0 -> { compare(x, read(pc)); pc = (pc + 1) and 0xFFFF; 2 }
            0xE4 -> { compare(x, read(addrZp())); 3 }
            0xEC -> { compare(x, read(addrAbs())); 4 }

            // CPY
            0xC0 -> { compare(y, read(pc)); pc = (pc + 1) and 0xFFFF; 2 }
            0xC4 -> { compare(y, read(addrZp())); 3 }
            0xCC -> { compare(y, read(addrAbs())); 4 }

            // INC / DEC
            0xE6 -> { val ad = addrZp(); val r = (read(ad) + 1) and 0xFF; write(ad, r); setZN(r); 5 }
            0xF6 -> { val ad = addrZpX(); val r = (read(ad) + 1) and 0xFF; write(ad, r); setZN(r); 6 }
            0xEE -> { val ad = addrAbs(); val r = (read(ad) + 1) and 0xFF; write(ad, r); setZN(r); 6 }
            0xFE -> { val ad = addrAbsX(false); val r = (read(ad) + 1) and 0xFF; write(ad, r); setZN(r); 7 }

            0xC6 -> { val ad = addrZp(); val r = (read(ad) - 1) and 0xFF; write(ad, r); setZN(r); 5 }
            0xD6 -> { val ad = addrZpX(); val r = (read(ad) - 1) and 0xFF; write(ad, r); setZN(r); 6 }
            0xCE -> { val ad = addrAbs(); val r = (read(ad) - 1) and 0xFF; write(ad, r); setZN(r); 6 }
            0xDE -> { val ad = addrAbsX(false); val r = (read(ad) - 1) and 0xFF; write(ad, r); setZN(r); 7 }

            0xE8 -> { x = (x + 1) and 0xFF; setZN(x); 2 }
            0xC8 -> { y = (y + 1) and 0xFF; setZN(y); 2 }
            0xCA -> { x = (x - 1) and 0xFF; setZN(x); 2 }
            0x88 -> { y = (y - 1) and 0xFF; setZN(y); 2 }

            // Shifts & Rotates
            0x0A -> { a = aslVal(a); 2 }
            0x06 -> { val ad = addrZp(); write(ad, aslVal(read(ad))); 5 }
            0x16 -> { val ad = addrZpX(); write(ad, aslVal(read(ad))); 6 }
            0x0E -> { val ad = addrAbs(); write(ad, aslVal(read(ad))); 6 }
            0x1E -> { val ad = addrAbsX(false); write(ad, aslVal(read(ad))); 7 }

            0x4A -> { a = lsrVal(a); 2 }
            0x46 -> { val ad = addrZp(); write(ad, lsrVal(read(ad))); 5 }
            0x56 -> { val ad = addrZpX(); write(ad, lsrVal(read(ad))); 6 }
            0x4E -> { val ad = addrAbs(); write(ad, lsrVal(read(ad))); 6 }
            0x5E -> { val ad = addrAbsX(false); write(ad, lsrVal(read(ad))); 7 }

            0x2A -> { a = rolVal(a); 2 }
            0x26 -> { val ad = addrZp(); write(ad, rolVal(read(ad))); 5 }
            0x36 -> { val ad = addrZpX(); write(ad, rolVal(read(ad))); 6 }
            0x2E -> { val ad = addrAbs(); write(ad, rolVal(read(ad))); 6 }
            0x3E -> { val ad = addrAbsX(false); write(ad, rolVal(read(ad))); 7 }

            0x6A -> { a = rorVal(a); 2 }
            0x66 -> { val ad = addrZp(); write(ad, rorVal(read(ad))); 5 }
            0x76 -> { val ad = addrZpX(); write(ad, rorVal(read(ad))); 6 }
            0x6E -> { val ad = addrAbs(); write(ad, rorVal(read(ad))); 6 }
            0x7E -> { val ad = addrAbsX(false); write(ad, rorVal(read(ad))); 7 }

            // Jumps & Subroutines
            0x4C -> { pc = addrAbs(); 3 }
            0x6C -> { pc = read16Bug(addrAbs()); 5 }
            0x20 -> { val target = addrAbs(); push16((pc - 1) and 0xFFFF); pc = target; 6 }
            0x60 -> { pc = (pull16() + 1) and 0xFFFF; 6 }
            0x40 -> { status = (pull() and FLAG_B.inv()) or FLAG_U; pc = pull16(); 6 }
            0x00 -> {
                pc = (pc + 1) and 0xFFFF
                push16(pc)
                push(status or FLAG_B or FLAG_U)
                status = status or FLAG_I
                pc = read16(0xFFFE)
                7
            }

            // Branches
            0x10 -> branch((status and FLAG_N) == 0)
            0x30 -> branch((status and FLAG_N) != 0)
            0x50 -> branch((status and FLAG_V) == 0)
            0x70 -> branch((status and FLAG_V) != 0)
            0x90 -> branch((status and FLAG_C) == 0)
            0xB0 -> branch((status and FLAG_C) != 0)
            0xD0 -> branch((status and FLAG_Z) == 0)
            0xF0 -> branch((status and FLAG_Z) != 0)

            // Flags
            0x18 -> { setFlag(FLAG_C, false); 2 }
            0x38 -> { setFlag(FLAG_C, true); 2 }
            0x58 -> { setFlag(FLAG_I, false); 2 }
            0x78 -> { setFlag(FLAG_I, true); 2 }
            0xB8 -> { setFlag(FLAG_V, false); 2 }
            0xD8 -> { setFlag(FLAG_D, false); 2 }
            0xF8 -> { setFlag(FLAG_D, true); 2 }

            // Official + common unofficial NOPs
            0xEA, 0x1A, 0x3A, 0x5A, 0x7A, 0xDA, 0xFA -> 2
            0x80, 0x82, 0x89, 0xC2, 0xE2 -> { pc = (pc + 1) and 0xFFFF; 2 }
            0x04, 0x44, 0x64 -> { addrZp(); 3 }
            0x14, 0x34, 0x54, 0x74, 0xD4, 0xF4 -> { addrZpX(); 4 }
            0x0C -> { addrAbs(); 4 }
            0x1C, 0x3C, 0x5C, 0x7C, 0xDC, 0xFC -> { addrAbsX(true); 4 }

            // Common unofficial LAX / SAX / DCP / ISB / SLO / RLA / SRE / RRA
            0xA7 -> { val v = read(addrZp()); a = v; x = v; setZN(v); 3 }
            0xB7 -> { val v = read(addrZpY()); a = v; x = v; setZN(v); 4 }
            0xAF -> { val v = read(addrAbs()); a = v; x = v; setZN(v); 4 }
            0xBF -> { val v = read(addrAbsY(true)); a = v; x = v; setZN(v); 4 }
            0xA3 -> { val v = read(addrIndX()); a = v; x = v; setZN(v); 6 }
            0xB3 -> { val v = read(addrIndY(true)); a = v; x = v; setZN(v); 5 }

            0x87 -> { write(addrZp(), a and x); 3 }
            0x97 -> { write(addrZpY(), a and x); 4 }
            0x8F -> { write(addrAbs(), a and x); 4 }
            0x83 -> { write(addrIndX(), a and x); 6 }

            0xC7 -> { val ad = addrZp(); val r = (read(ad) - 1) and 0xFF; write(ad, r); compare(a, r); 5 }
            0xD7 -> { val ad = addrZpX(); val r = (read(ad) - 1) and 0xFF; write(ad, r); compare(a, r); 6 }
            0xCF -> { val ad = addrAbs(); val r = (read(ad) - 1) and 0xFF; write(ad, r); compare(a, r); 6 }
            0xDF -> { val ad = addrAbsX(false); val r = (read(ad) - 1) and 0xFF; write(ad, r); compare(a, r); 7 }
            0xDB -> { val ad = addrAbsY(false); val r = (read(ad) - 1) and 0xFF; write(ad, r); compare(a, r); 7 }
            0xC3 -> { val ad = addrIndX(); val r = (read(ad) - 1) and 0xFF; write(ad, r); compare(a, r); 8 }
            0xD3 -> { val ad = addrIndY(false); val r = (read(ad) - 1) and 0xFF; write(ad, r); compare(a, r); 8 }

            0xE7 -> { val ad = addrZp(); val r = (read(ad) + 1) and 0xFF; write(ad, r); adc(r xor 0xFF); 5 }
            0xF7 -> { val ad = addrZpX(); val r = (read(ad) + 1) and 0xFF; write(ad, r); adc(r xor 0xFF); 6 }
            0xEF -> { val ad = addrAbs(); val r = (read(ad) + 1) and 0xFF; write(ad, r); adc(r xor 0xFF); 6 }
            0xFF -> { val ad = addrAbsX(false); val r = (read(ad) + 1) and 0xFF; write(ad, r); adc(r xor 0xFF); 7 }
            0xFB -> { val ad = addrAbsY(false); val r = (read(ad) + 1) and 0xFF; write(ad, r); adc(r xor 0xFF); 7 }
            0xE3 -> { val ad = addrIndX(); val r = (read(ad) + 1) and 0xFF; write(ad, r); adc(r xor 0xFF); 8 }
            0xF3 -> { val ad = addrIndY(false); val r = (read(ad) + 1) and 0xFF; write(ad, r); adc(r xor 0xFF); 8 }

            0x07 -> { val ad = addrZp(); val r = aslVal(read(ad)); write(ad, r); a = a or r; setZN(a); 5 }
            0x17 -> { val ad = addrZpX(); val r = aslVal(read(ad)); write(ad, r); a = a or r; setZN(a); 6 }
            0x0F -> { val ad = addrAbs(); val r = aslVal(read(ad)); write(ad, r); a = a or r; setZN(a); 6 }
            0x1F -> { val ad = addrAbsX(false); val r = aslVal(read(ad)); write(ad, r); a = a or r; setZN(a); 7 }
            0x1B -> { val ad = addrAbsY(false); val r = aslVal(read(ad)); write(ad, r); a = a or r; setZN(a); 7 }
            0x03 -> { val ad = addrIndX(); val r = aslVal(read(ad)); write(ad, r); a = a or r; setZN(a); 8 }
            0x13 -> { val ad = addrIndY(false); val r = aslVal(read(ad)); write(ad, r); a = a or r; setZN(a); 8 }

            0x27 -> { val ad = addrZp(); val r = rolVal(read(ad)); write(ad, r); a = a and r; setZN(a); 5 }
            0x37 -> { val ad = addrZpX(); val r = rolVal(read(ad)); write(ad, r); a = a and r; setZN(a); 6 }
            0x2F -> { val ad = addrAbs(); val r = rolVal(read(ad)); write(ad, r); a = a and r; setZN(a); 6 }
            0x3F -> { val ad = addrAbsX(false); val r = rolVal(read(ad)); write(ad, r); a = a and r; setZN(a); 7 }
            0x3B -> { val ad = addrAbsY(false); val r = rolVal(read(ad)); write(ad, r); a = a and r; setZN(a); 7 }
            0x23 -> { val ad = addrIndX(); val r = rolVal(read(ad)); write(ad, r); a = a and r; setZN(a); 8 }
            0x33 -> { val ad = addrIndY(false); val r = rolVal(read(ad)); write(ad, r); a = a and r; setZN(a); 8 }

            0x47 -> { val ad = addrZp(); val r = lsrVal(read(ad)); write(ad, r); a = a xor r; setZN(a); 5 }
            0x57 -> { val ad = addrZpX(); val r = lsrVal(read(ad)); write(ad, r); a = a xor r; setZN(a); 6 }
            0x4F -> { val ad = addrAbs(); val r = lsrVal(read(ad)); write(ad, r); a = a xor r; setZN(a); 6 }
            0x5F -> { val ad = addrAbsX(false); val r = lsrVal(read(ad)); write(ad, r); a = a xor r; setZN(a); 7 }
            0x5B -> { val ad = addrAbsY(false); val r = lsrVal(read(ad)); write(ad, r); a = a xor r; setZN(a); 7 }
            0x43 -> { val ad = addrIndX(); val r = lsrVal(read(ad)); write(ad, r); a = a xor r; setZN(a); 8 }
            0x53 -> { val ad = addrIndY(false); val r = lsrVal(read(ad)); write(ad, r); a = a xor r; setZN(a); 8 }

            0x67 -> { val ad = addrZp(); val r = rorVal(read(ad)); write(ad, r); adc(r); 5 }
            0x77 -> { val ad = addrZpX(); val r = rorVal(read(ad)); write(ad, r); adc(r); 6 }
            0x6F -> { val ad = addrAbs(); val r = rorVal(read(ad)); write(ad, r); adc(r); 6 }
            0x7F -> { val ad = addrAbsX(false); val r = rorVal(read(ad)); write(ad, r); adc(r); 7 }
            0x7B -> { val ad = addrAbsY(false); val r = rorVal(read(ad)); write(ad, r); adc(r); 7 }
            0x63 -> { val ad = addrIndX(); val r = rorVal(read(ad)); write(ad, r); adc(r); 8 }
            0x73 -> { val ad = addrIndY(false); val r = rorVal(read(ad)); write(ad, r); adc(r); 8 }

            else -> 2
        }

        val elapsed = cycles + if (pageCrossed) 1 else 0
        totalCycles += elapsed
        return elapsed
    }

    fun saveState(out: DataOutputStream) {
        out.writeInt(a)
        out.writeInt(x)
        out.writeInt(y)
        out.writeInt(sp)
        out.writeInt(pc)
        out.writeInt(status)
        out.writeLong(totalCycles)
        out.writeInt(stallCycles)
        out.writeBoolean(nmiPending)
        out.writeBoolean(irqPending)
    }

    fun loadState(input: DataInputStream) {
        a = input.readInt()
        x = input.readInt()
        y = input.readInt()
        sp = input.readInt()
        pc = input.readInt()
        status = input.readInt()
        totalCycles = input.readLong()
        stallCycles = input.readInt()
        nmiPending = input.readBoolean()
        irqPending = input.readBoolean()
    }

    companion object {
        const val FLAG_C = 0x01
        const val FLAG_Z = 0x02
        const val FLAG_I = 0x04
        const val FLAG_D = 0x08
        const val FLAG_B = 0x10
        const val FLAG_U = 0x20
        const val FLAG_V = 0x40
        const val FLAG_N = 0x80
    }
}

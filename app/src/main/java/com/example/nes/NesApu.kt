package com.example.nes

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * Lightweight, pleasant-sounding Ricoh 2A03 APU synthesizer (44.1 kHz mono PCM).
 * Emulates Pulse 1 & 2 (duty, envelope, sweep, length), Triangle (32-step + linear/length),
 * Noise (15-bit LFSR + envelope + length), and DMC direct level ($4011).
 */
class NesApu {
    val sampleBuffer = ShortArray(SAMPLES_PER_FRAME)
    var sampleCount: Int = 0
        private set

    private val pulse1 = PulseChannel(onesComplementSweep = true)
    private val pulse2 = PulseChannel(onesComplementSweep = false)
    private val triangle = TriangleChannel()
    private val noise = NoiseChannel()
    private var dmcDirectLevel = 0
    private var statusReg = 0

    private var frameStep = 0
    private var fiveStepMode = false
    private var frameClockAccum = 0.0
    private var sampleAccum = 0.0
    private var lpState = 0f
    private var dcState = 0f

    fun reset() {
        pulse1.reset()
        pulse2.reset()
        triangle.reset()
        noise.reset()
        dmcDirectLevel = 0
        statusReg = 0
        frameStep = 0
        fiveStepMode = false
        frameClockAccum = 0.0
        sampleAccum = 0.0
        sampleCount = 0
        lpState = 0f
        dcState = 0f
    }

    fun beginFrame() {
        sampleCount = 0
    }

    fun readStatus(): Int {
        var r = 0
        if (pulse1.lengthCounter > 0) r = r or 0x01
        if (pulse2.lengthCounter > 0) r = r or 0x02
        if (triangle.lengthCounter > 0) r = r or 0x04
        if (noise.lengthCounter > 0) r = r or 0x08
        return r
    }

    fun writeRegister(addr: Int, value: Int) {
        val v = value and 0xFF
        when (addr) {
            0x4000 -> pulse1.writeCtrl(v)
            0x4001 -> pulse1.writeSweep(v)
            0x4002 -> pulse1.writeTimerLow(v)
            0x4003 -> pulse1.writeTimerHigh(v)
            0x4004 -> pulse2.writeCtrl(v)
            0x4005 -> pulse2.writeSweep(v)
            0x4006 -> pulse2.writeTimerLow(v)
            0x4007 -> pulse2.writeTimerHigh(v)
            0x4008 -> triangle.writeLinear(v)
            0x400A -> triangle.writeTimerLow(v)
            0x400B -> triangle.writeTimerHigh(v)
            0x400C -> noise.writeCtrl(v)
            0x400E -> noise.writePeriod(v)
            0x400F -> noise.writeLength(v)
            0x4011 -> dmcDirectLevel = v and 0x7F
            0x4015 -> {
                statusReg = v
                pulse1.setEnabled((v and 0x01) != 0)
                pulse2.setEnabled((v and 0x02) != 0)
                triangle.setEnabled((v and 0x04) != 0)
                noise.setEnabled((v and 0x08) != 0)
            }
            0x4017 -> {
                fiveStepMode = (v and 0x80) != 0
                frameStep = 0
                if (fiveStepMode) {
                    clockQuarterFrame()
                    clockHalfFrame()
                }
            }
        }
    }

    fun advanceCpuCycles(cpuCycles: Int) {
        frameClockAccum += cpuCycles
        while (frameClockAccum >= CYCLES_PER_QUARTER_FRAME) {
            frameClockAccum -= CYCLES_PER_QUARTER_FRAME
            if (fiveStepMode) {
                when (frameStep) {
                    0, 2 -> { clockQuarterFrame(); clockHalfFrame() }
                    1, 3 -> clockQuarterFrame()
                }
                frameStep = (frameStep + 1) % 5
            } else {
                when (frameStep) {
                    0, 2 -> clockQuarterFrame()
                    1, 3 -> { clockQuarterFrame(); clockHalfFrame() }
                }
                frameStep = (frameStep + 1) and 3
            }
        }

        sampleAccum += cpuCycles
        while (sampleAccum >= CYCLES_PER_SAMPLE) {
            sampleAccum -= CYCLES_PER_SAMPLE
            val stepCycles = CYCLES_PER_SAMPLE.toFloat()
            val p1 = pulse1.sample(stepCycles)
            val p2 = pulse2.sample(stepCycles)
            val tri = triangle.sample(stepCycles)
            val noi = noise.sample(stepCycles)

            val pulseSum = p1 + p2
            val pulseOut = if (pulseSum == 0) 0f else 95.88f / (8128f / pulseSum + 100f)
            val tndDen = (tri / 8227f) + (noi / 12241f) + (dmcDirectLevel / 22638f)
            val tndOut = if (tndDen == 0f) 0f else 159.79f / (1f / tndDen + 100f)

            val raw = (pulseOut + tndOut) * 1.45f
            // Low-pass filter + DC blocker so silence stays at true 0 with no click/pop
            lpState += 0.42f * (raw - lpState)
            dcState += 0.004f * (lpState - dcState)
            val clamped = (lpState - dcState).coerceIn(-0.98f, 0.98f)
            if (sampleCount < sampleBuffer.size) {
                sampleBuffer[sampleCount++] = (clamped * 28000f).toInt().toShort()
            }
        }
    }

    private fun clockQuarterFrame() {
        pulse1.clockEnvelope()
        pulse2.clockEnvelope()
        noise.clockEnvelope()
        triangle.clockLinear()
    }

    private fun clockHalfFrame() {
        pulse1.clockLengthAndSweep()
        pulse2.clockLengthAndSweep()
        triangle.clockLength()
        noise.clockLength()
    }

    fun saveState(out: DataOutputStream) {
        out.writeInt(dmcDirectLevel)
        out.writeInt(statusReg)
        out.writeInt(frameStep)
        out.writeBoolean(fiveStepMode)
    }

    fun loadState(input: DataInputStream) {
        reset()
        dmcDirectLevel = input.readInt()
        statusReg = input.readInt()
        frameStep = input.readInt()
        fiveStepMode = input.readBoolean()
        writeRegister(0x4015, statusReg)
    }

    private class PulseChannel(private val onesComplementSweep: Boolean) {
        private var enabled = false
        private var duty = 0
        private var lengthHalt = false
        private var constantVolume = false
        private var volumePeriod = 0
        private var envStart = false
        private var envDivider = 0
        private var envDecay = 0

        private var sweepEnabled = false
        private var sweepPeriod = 0
        private var sweepNegate = false
        private var sweepShift = 0
        private var sweepReload = false
        private var sweepDivider = 0

        private var timerPeriod = 0
        private var phase = 0f
        private var dutyStep = 0
        var lengthCounter = 0
            private set

        fun reset() {
            enabled = false; duty = 0; lengthHalt = false; constantVolume = false
            volumePeriod = 0; envStart = false; envDivider = 0; envDecay = 0
            sweepEnabled = false; sweepPeriod = 0; sweepNegate = false; sweepShift = 0
            sweepReload = false; sweepDivider = 0; timerPeriod = 0; phase = 0f
            dutyStep = 0; lengthCounter = 0
        }

        fun setEnabled(on: Boolean) {
            enabled = on
            if (!on) lengthCounter = 0
        }

        fun writeCtrl(v: Int) {
            duty = (v ushr 6) and 0x03
            lengthHalt = (v and 0x20) != 0
            constantVolume = (v and 0x10) != 0
            volumePeriod = v and 0x0F
        }

        fun writeSweep(v: Int) {
            sweepEnabled = (v and 0x80) != 0
            sweepPeriod = (v ushr 4) and 0x07
            sweepNegate = (v and 0x08) != 0
            sweepShift = v and 0x07
            sweepReload = true
        }

        fun writeTimerLow(v: Int) {
            timerPeriod = (timerPeriod and 0x0700) or v
        }

        fun writeTimerHigh(v: Int) {
            timerPeriod = (timerPeriod and 0x00FF) or ((v and 0x07) shl 8)
            if (enabled) lengthCounter = LENGTH_TABLE[v ushr 3]
            dutyStep = 0
            envStart = true
        }

        fun clockEnvelope() {
            if (envStart) {
                envStart = false
                envDecay = 15
                envDivider = volumePeriod
            } else if (envDivider > 0) {
                envDivider--
            } else {
                envDivider = volumePeriod
                if (envDecay > 0) envDecay--
                else if (lengthHalt) envDecay = 15
            }
        }

        fun clockLengthAndSweep() {
            if (!lengthHalt && lengthCounter > 0) lengthCounter--
            val change = timerPeriod ushr sweepShift
            val target = if (sweepNegate) {
                timerPeriod - change - if (onesComplementSweep) 1 else 0
            } else {
                timerPeriod + change
            }
            if (sweepDivider == 0 && sweepEnabled && sweepShift > 0 && timerPeriod >= 8 && target <= 0x7FF) {
                timerPeriod = target.coerceAtLeast(0)
            }
            if (sweepDivider == 0 || sweepReload) {
                sweepDivider = sweepPeriod
                sweepReload = false
            } else {
                sweepDivider--
            }
        }

        fun sample(cpuCycles: Float): Int {
            if (!enabled || lengthCounter == 0 || timerPeriod < 8 || timerPeriod > 0x7FF) return 0
            val periodCycles = (timerPeriod + 1) * 2f
            phase += cpuCycles
            if (phase >= periodCycles) {
                val steps = (phase / periodCycles).toInt()
                phase -= steps * periodCycles
                dutyStep = (dutyStep + steps) and 7
            }
            return if (DUTY_TABLE[duty][dutyStep] != 0) {
                if (constantVolume) volumePeriod else envDecay
            } else 0
        }
    }

    private class TriangleChannel {
        private var enabled = false
        private var controlFlag = false
        private var linearLoad = 0
        private var linearCounter = 0
        private var linearReload = false
        private var timerPeriod = 0
        private var phase = 0f
        private var seqStep = 0
        var lengthCounter = 0
            private set

        fun reset() {
            enabled = false; controlFlag = false; linearLoad = 0; linearCounter = 0
            linearReload = false; timerPeriod = 0; phase = 0f; seqStep = 0; lengthCounter = 0
        }

        fun setEnabled(on: Boolean) {
            enabled = on
            if (!on) lengthCounter = 0
        }

        fun writeLinear(v: Int) {
            controlFlag = (v and 0x80) != 0
            linearLoad = v and 0x7F
        }

        fun writeTimerLow(v: Int) {
            timerPeriod = (timerPeriod and 0x0700) or v
        }

        fun writeTimerHigh(v: Int) {
            timerPeriod = (timerPeriod and 0x00FF) or ((v and 0x07) shl 8)
            if (enabled) lengthCounter = LENGTH_TABLE[v ushr 3]
            linearReload = true
        }

        fun clockLinear() {
            if (linearReload) linearCounter = linearLoad
            else if (linearCounter > 0) linearCounter--
            if (!controlFlag) linearReload = false
        }

        fun clockLength() {
            if (!controlFlag && lengthCounter > 0) lengthCounter--
        }

        fun sample(cpuCycles: Float): Int {
            if (!enabled || lengthCounter == 0 || linearCounter == 0 || timerPeriod < 2) {
                return TRIANGLE_SEQ[seqStep]
            }
            val periodCycles = (timerPeriod + 1).toFloat()
            phase += cpuCycles
            if (phase >= periodCycles) {
                val steps = (phase / periodCycles).toInt()
                phase -= steps * periodCycles
                seqStep = (seqStep + steps) and 31
            }
            return TRIANGLE_SEQ[seqStep]
        }
    }

    private class NoiseChannel {
        private var enabled = false
        private var lengthHalt = false
        private var constantVolume = false
        private var volumePeriod = 0
        private var envStart = false
        private var envDivider = 0
        private var envDecay = 0
        private var shortMode = false
        private var periodCycles = NOISE_PERIODS[0].toFloat()
        private var phase = 0f
        private var lfsr = 1
        var lengthCounter = 0
            private set

        fun reset() {
            enabled = false; lengthHalt = false; constantVolume = false
            volumePeriod = 0; envStart = false; envDivider = 0; envDecay = 0
            shortMode = false; periodCycles = NOISE_PERIODS[0].toFloat()
            phase = 0f; lfsr = 1; lengthCounter = 0
        }

        fun setEnabled(on: Boolean) {
            enabled = on
            if (!on) lengthCounter = 0
        }

        fun writeCtrl(v: Int) {
            lengthHalt = (v and 0x20) != 0
            constantVolume = (v and 0x10) != 0
            volumePeriod = v and 0x0F
        }

        fun writePeriod(v: Int) {
            shortMode = (v and 0x80) != 0
            periodCycles = NOISE_PERIODS[v and 0x0F].toFloat()
        }

        fun writeLength(v: Int) {
            if (enabled) lengthCounter = LENGTH_TABLE[v ushr 3]
            envStart = true
        }

        fun clockEnvelope() {
            if (envStart) {
                envStart = false
                envDecay = 15
                envDivider = volumePeriod
            } else if (envDivider > 0) {
                envDivider--
            } else {
                envDivider = volumePeriod
                if (envDecay > 0) envDecay--
                else if (lengthHalt) envDecay = 15
            }
        }

        fun clockLength() {
            if (!lengthHalt && lengthCounter > 0) lengthCounter--
        }

        fun sample(cpuCycles: Float): Int {
            phase += cpuCycles
            while (phase >= periodCycles) {
                phase -= periodCycles
                val tapBit = if (shortMode) 6 else 1
                val feedback = (lfsr and 1) xor ((lfsr ushr tapBit) and 1)
                lfsr = (lfsr ushr 1) or (feedback shl 14)
            }
            if (!enabled || lengthCounter == 0 || (lfsr and 1) != 0) return 0
            return if (constantVolume) volumePeriod else envDecay
        }
    }

    companion object {
        const val SAMPLE_RATE = 44_100
        const val SAMPLES_PER_FRAME = 768 // 44100 / 60.0988 ~= 734 samples + headroom
        private const val NTSC_CPU_HZ = 1_789_773.0
        private const val CYCLES_PER_SAMPLE = NTSC_CPU_HZ / SAMPLE_RATE
        private const val CYCLES_PER_QUARTER_FRAME = NTSC_CPU_HZ / 240.0

        private val DUTY_TABLE = arrayOf(
            intArrayOf(0, 1, 0, 0, 0, 0, 0, 0),
            intArrayOf(0, 1, 1, 0, 0, 0, 0, 0),
            intArrayOf(0, 1, 1, 1, 1, 0, 0, 0),
            intArrayOf(1, 0, 0, 1, 1, 1, 1, 1)
        )

        private val TRIANGLE_SEQ = intArrayOf(
            15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1, 0,
            0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15
        )

        private val NOISE_PERIODS = intArrayOf(
            4, 8, 16, 32, 64, 96, 128, 160, 202, 254, 380, 508, 762, 1016, 2034, 4068
        )

        private val LENGTH_TABLE = intArrayOf(
            10, 254, 20, 2, 40, 4, 80, 6, 160, 8, 60, 10, 14, 12, 26, 14,
            12, 16, 24, 18, 48, 20, 96, 22, 192, 24, 72, 26, 16, 28, 32, 30
        )
    }
}

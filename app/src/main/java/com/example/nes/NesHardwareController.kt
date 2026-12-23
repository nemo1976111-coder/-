package com.example.nes

import android.content.Context
import android.hardware.input.InputManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Represents a connected Bluetooth or USB physical game controller assigned to a player slot.
 */
data class ConnectedGamepad(
    val deviceId: Int,
    val name: String,
    val slot: Int
)

/**
 * Mapped NES button action produced by a hardware gamepad or keyboard key.
 */
sealed class NesMappedAction {
    data class Regular(val bit: Int) : NesMappedAction()
    data class Turbo(val bit: Int) : NesMappedAction()
}

/**
 * Default deadzone for analog thumbsticks to filter neutral stick drift.
 */
const val DEFAULT_ANALOG_DEADZONE: Float = 0.38f

private const val HORIZONTAL_MASK = NesButton.LEFT or NesButton.RIGHT
private const val VERTICAL_MASK = NesButton.UP or NesButton.DOWN

/**
 * Returns true if the given [InputDevice] is a non-virtual physical gamepad or joystick.
 */
fun isPhysicalGamepad(device: InputDevice?): Boolean {
    if (device == null) return false
    if (device.isVirtual) return false
    val sources = device.sources
    val hasGamepad = (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
    val hasJoystick = (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    return hasGamepad || hasJoystick
}

/**
 * Maps Android hardware key codes (Xbox, PlayStation, 8BitDo, Switch Pro, generic USB HID
 * gamepads, and hardware keyboards) into NES button actions.
 *
 * Explicitly returns null for system/navigation keys (Volume, Power, Home, Back) so they
 * are always handled normally by Android.
 */
fun mapKeyCodeToNesAction(keyCode: Int): NesMappedAction? = when (keyCode) {
    // Explicit pass-through for system keys
    KeyEvent.KEYCODE_VOLUME_UP,
    KeyEvent.KEYCODE_VOLUME_DOWN,
    KeyEvent.KEYCODE_VOLUME_MUTE,
    KeyEvent.KEYCODE_POWER,
    KeyEvent.KEYCODE_HOME,
    KeyEvent.KEYCODE_BACK -> null

    // Digital D-Pad & keyboard directions
    KeyEvent.KEYCODE_DPAD_UP,
    KeyEvent.KEYCODE_W -> NesMappedAction.Regular(NesButton.UP)

    KeyEvent.KEYCODE_DPAD_DOWN,
    KeyEvent.KEYCODE_S -> NesMappedAction.Regular(NesButton.DOWN)

    KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_A -> NesMappedAction.Regular(NesButton.LEFT)

    KeyEvent.KEYCODE_DPAD_RIGHT,
    KeyEvent.KEYCODE_D -> NesMappedAction.Regular(NesButton.RIGHT)

    // Primary A button (Xbox A / PS Cross / generic Button 1 / Z, J, Space)
    KeyEvent.KEYCODE_BUTTON_A,
    KeyEvent.KEYCODE_BUTTON_1,
    KeyEvent.KEYCODE_Z,
    KeyEvent.KEYCODE_J,
    KeyEvent.KEYCODE_SPACE -> NesMappedAction.Regular(NesButton.A)

    // Primary B button (Xbox B & X / PS Circle & Square / generic Button 2 / X, K)
    KeyEvent.KEYCODE_BUTTON_B,
    KeyEvent.KEYCODE_BUTTON_X,
    KeyEvent.KEYCODE_BUTTON_2,
    KeyEvent.KEYCODE_X,
    KeyEvent.KEYCODE_K -> NesMappedAction.Regular(NesButton.B)

    // Turbo A (Xbox Y & RB / PS Triangle & R1 / generic Button 3)
    KeyEvent.KEYCODE_BUTTON_Y,
    KeyEvent.KEYCODE_BUTTON_R1,
    KeyEvent.KEYCODE_BUTTON_3 -> NesMappedAction.Turbo(NesButton.A)

    // Turbo B (Xbox LB / PS L1 / generic Button 4)
    KeyEvent.KEYCODE_BUTTON_L1,
    KeyEvent.KEYCODE_BUTTON_4 -> NesMappedAction.Turbo(NesButton.B)

    // START (Menu / Options / Mode / Enter / generic Button 10)
    KeyEvent.KEYCODE_BUTTON_START,
    KeyEvent.KEYCODE_BUTTON_MODE,
    KeyEvent.KEYCODE_BUTTON_10,
    KeyEvent.KEYCODE_ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER -> NesMappedAction.Regular(NesButton.START)

    // SELECT (View / Share / L3 / Shift / Tab / generic Button 9)
    KeyEvent.KEYCODE_BUTTON_SELECT,
    KeyEvent.KEYCODE_BUTTON_THUMBL,
    KeyEvent.KEYCODE_BUTTON_9,
    KeyEvent.KEYCODE_SHIFT_LEFT,
    KeyEvent.KEYCODE_SHIFT_RIGHT,
    KeyEvent.KEYCODE_TAB -> NesMappedAction.Regular(NesButton.SELECT)

    else -> null
}

/**
 * Converts gamepad HAT switch axes and left analog stick axes into a sanitized NES D-Pad bitmask.
 * Cancels impossible opposing directions (LEFT+RIGHT or UP+DOWN) to prevent glitches on real games.
 */
fun mapAxesToDpadMask(
    hatX: Float,
    hatY: Float,
    stickX: Float,
    stickY: Float,
    deadZone: Float = DEFAULT_ANALOG_DEADZONE
): Int {
    val threshold = deadZone.coerceIn(0.05f, 0.95f)
    var mask = 0

    // HAT switch is digital (-1, 0, +1), use 0.5f cutoff for crisp diagonals
    if (hatX <= -0.5f) mask = mask or NesButton.LEFT
    else if (hatX >= 0.5f) mask = mask or NesButton.RIGHT

    if (hatY <= -0.5f) mask = mask or NesButton.UP
    else if (hatY >= 0.5f) mask = mask or NesButton.DOWN

    // Left analog thumbstick
    if (stickX <= -threshold) mask = mask or NesButton.LEFT
    else if (stickX >= threshold) mask = mask or NesButton.RIGHT

    if (stickY <= -threshold) mask = mask or NesButton.UP
    else if (stickY >= threshold) mask = mask or NesButton.DOWN

    return sanitizeOpposingDirections(mask)
}

/**
 * Clears opposing cardinal direction pairs if both bits are set simultaneously.
 */
fun sanitizeOpposingDirections(mask: Int): Int {
    var clean = mask
    if ((clean and HORIZONTAL_MASK) == HORIZONTAL_MASK) {
        clean = clean and HORIZONTAL_MASK.inv()
    }
    if ((clean and VERTICAL_MASK) == VERTICAL_MASK) {
        clean = clean and VERTICAL_MASK.inv()
    }
    return clean
}

/**
 * Zero-allocation, Activity-level hub routing Bluetooth/USB gamepad and hardware keyboard events
 * into NES Player 1 and Player 2 controller masks regardless of Compose focus state.
 */
object NesHardwareControllerHub {
    @Volatile
    var isCapturing: Boolean = false

    private val _connectedGamepads = MutableStateFlow<List<ConnectedGamepad>>(emptyList())
    val connectedGamepads: StateFlow<List<ConnectedGamepad>> = _connectedGamepads.asStateFlow()

    @Volatile
    private var slot1DeviceId: Int = -1

    @Volatile
    private var slot2DeviceId: Int = -1

    private val p1KeyMask = AtomicInteger(0)
    private val p1TurboMask = AtomicInteger(0)
    private val p1AxisMask = AtomicInteger(0)

    private val p2KeyMask = AtomicInteger(0)
    private val p2TurboMask = AtomicInteger(0)
    private val p2AxisMask = AtomicInteger(0)

    /**
     * Refreshes the list of currently attached physical gamepads and updates P1/P2 slot mapping.
     */
    fun refreshConnectedGamepads(context: Context): List<ConnectedGamepad> {
        val inputManager = context.getSystemService(Context.INPUT_SERVICE) as? InputManager
        val found = mutableListOf<Pair<Int, String>>()
        if (inputManager != null) {
            val ids = inputManager.inputDeviceIds
            for (id in ids) {
                val device = runCatching { inputManager.getInputDevice(id) }.getOrNull()
                if (isPhysicalGamepad(device)) {
                    val label = device?.name?.trim().takeUnless { it.isNullOrEmpty() }
                        ?: "يد تحكم #$id"
                    found.add(id to label)
                }
            }
        }
        found.sortBy { it.first }
        return updateConnectedGamepads(found)
    }

    /**
     * Internal/testable helper updating tracked gamepad slots and clearing released devices.
     */
    internal fun updateConnectedGamepads(devices: List<Pair<Int, String>>): List<ConnectedGamepad> {
        val mapped = devices.mapIndexed { index, (id, name) ->
            ConnectedGamepad(deviceId = id, name = name, slot = index + 1)
        }
        val prevSlot1 = slot1DeviceId
        val prevSlot2 = slot2DeviceId
        val nextSlot1 = mapped.getOrNull(0)?.deviceId ?: -1
        val nextSlot2 = mapped.getOrNull(1)?.deviceId ?: -1

        slot1DeviceId = nextSlot1
        slot2DeviceId = nextSlot2

        if (prevSlot1 != nextSlot1) clearPlayer1()
        if (prevSlot2 != nextSlot2) clearPlayer2()

        _connectedGamepads.value = mapped
        return mapped
    }

    /**
     * Resolves player slot (1 or 2) for a given Android input [deviceId].
     * Returns 2 only when the event comes from the second assigned physical gamepad.
     */
    fun resolvePlayerSlot(deviceId: Int): Int {
        val s2 = slot2DeviceId
        return if (deviceId >= 0 && s2 >= 0 && deviceId == s2) 2 else 1
    }

    /**
     * Intercepts [KeyEvent]s from `Activity.dispatchKeyEvent`.
     * Returns true if consumed by the active NES emulator session.
     */
    fun onKeyEvent(event: KeyEvent): Boolean {
        if (!isCapturing) return false
        val action = mapKeyCodeToNesAction(event.keyCode) ?: return false

        val isDown = when (event.action) {
            KeyEvent.ACTION_DOWN -> true
            KeyEvent.ACTION_UP -> false
            else -> return false
        }

        // Consume key-repeat frames silently without redundant atomic writes
        if (isDown && event.repeatCount > 0) return true

        val slot = if (isPhysicalGamepad(event.device)) resolvePlayerSlot(event.deviceId) else 1
        applyKeyAction(slot = slot, action = action, isDown = isDown)
        return true
    }

    /**
     * Intercepts analog stick and HAT-switch [MotionEvent]s from `Activity.dispatchGenericMotionEvent`.
     * Returns true if consumed by the active NES emulator session.
     */
    fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (!isCapturing) return false
        val isJoystick = (event.source and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK ||
            (event.source and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
        if (!isJoystick || event.action != MotionEvent.ACTION_MOVE) return false

        val device = event.device
        val flatX = device?.getMotionRange(MotionEvent.AXIS_X, event.source)?.flat ?: 0f
        val flatY = device?.getMotionRange(MotionEvent.AXIS_Y, event.source)?.flat ?: 0f
        val deadZone = maxOf(DEFAULT_ANALOG_DEADZONE, flatX, flatY)

        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        val stickX = event.getAxisValue(MotionEvent.AXIS_X)
        val stickY = event.getAxisValue(MotionEvent.AXIS_Y)

        val axisMask = mapAxesToDpadMask(
            hatX = hatX,
            hatY = hatY,
            stickX = stickX,
            stickY = stickY,
            deadZone = deadZone
        )
        val slot = resolvePlayerSlot(event.deviceId)
        setAxisMask(slot = slot, mask = axisMask)
        return true
    }

    /**
     * Applies a key press or release directly to Player 1 or Player 2 bitmasks.
     */
    internal fun applyKeyAction(slot: Int, action: NesMappedAction, isDown: Boolean) {
        val target = when (action) {
            is NesMappedAction.Regular -> if (slot == 2) p2KeyMask else p1KeyMask
            is NesMappedAction.Turbo -> if (slot == 2) p2TurboMask else p1TurboMask
        }
        val bit = when (action) {
            is NesMappedAction.Regular -> action.bit
            is NesMappedAction.Turbo -> action.bit
        }
        if (isDown) {
            target.updateAndGet { it or bit }
        } else {
            target.updateAndGet { it and bit.inv() }
        }
    }

    /**
     * Updates the directional axis bitmask for Player 1 or Player 2.
     */
    internal fun setAxisMask(slot: Int, mask: Int) {
        if (slot == 2) {
            p2AxisMask.set(mask)
        } else {
            p1AxisMask.set(mask)
        }
    }

    /**
     * Computes Player 1's combined hardware controller bitmask for the current [frameIndex].
     * Turbo buttons auto-fire at ~15 Hz (2 frames on, 2 frames off at 60 FPS).
     */
    fun player1Mask(frameIndex: Long): Int {
        val turboOn = ((frameIndex ushr 1) and 1L) == 0L
        val turboBits = if (turboOn) p1TurboMask.get() else 0
        return sanitizeOpposingDirections(p1KeyMask.get() or p1AxisMask.get()) or turboBits
    }

    /**
     * Computes Player 2's combined hardware controller bitmask for the current [frameIndex].
     */
    fun player2Mask(frameIndex: Long): Int {
        val turboOn = ((frameIndex ushr 1) and 1L) == 0L
        val turboBits = if (turboOn) p2TurboMask.get() else 0
        return sanitizeOpposingDirections(p2KeyMask.get() or p2AxisMask.get()) or turboBits
    }

    fun clearPlayer1() {
        p1KeyMask.set(0)
        p1TurboMask.set(0)
        p1AxisMask.set(0)
    }

    fun clearPlayer2() {
        p2KeyMask.set(0)
        p2TurboMask.set(0)
        p2AxisMask.set(0)
    }

    fun clearPressedStates() {
        clearPlayer1()
        clearPlayer2()
    }
}

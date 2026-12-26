package com.mg.gameemu.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.swordfish.libretrodroid.GLRetroView
import kotlin.math.abs

class GamepadInterceptor(
    private val mapper: ScanCodeMapper,
    private val onSaveState: () -> Unit,
    private val onLoadState: () -> Unit,
    private val onExitComboTriggered: () -> Unit
) {
    private val deviceToPort = mutableMapOf<Int, Int>()
    private val pressedScanCodesByPort = mutableMapOf<Int, MutableSet<Int>>()
    private var comboFiredThisHold = false

    fun isFromGamepad(device: InputDevice?, source: Int): Boolean {
        if (device == null) return false
        val isGamepadSource = (source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD) ||
            (source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK)

        val isExternalController = !device.isVirtual && device.id > 0 &&
            (isGamepadSource || device.keyboardType == InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC)

        return isGamepadSource || (isExternalController && (
            device.name.contains("gamepad", true) ||
                device.name.contains("joystick", true) ||
                device.name.contains("controller", true) ||
                device.name.contains("usb", true)
            ))
    }

    fun registerDevice(device: InputDevice?): Int? {
        if (device == null) return null
        if (!isFromGamepad(device, device.sources)) return null

        deviceToPort[device.id]?.let { return it }

        val assignedPort = when {
            !deviceToPort.values.contains(0) -> 0
            !deviceToPort.values.contains(1) -> 1
            else -> return null
        }
        deviceToPort[device.id] = assignedPort
        return assignedPort
    }

    fun unregisterDevice(deviceId: Int, retroView: GLRetroView?): Int? {
        val removedPort = deviceToPort.remove(deviceId) ?: return null
        pressedScanCodesByPort.remove(removedPort)

        retroView?.let { view ->
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, 0f, 0f, removedPort)
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, 0f, 0f, removedPort)
            view.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, 0f, 0f, removedPort)
        }
        return removedPort
    }

    fun getPortForDevice(deviceId: Int): Int? = deviceToPort[deviceId]

    fun resolvePort(device: InputDevice): Int = registerDevice(device) ?: 0

    fun handleKeyEvent(event: KeyEvent, retroView: GLRetroView): Boolean {
        val device = event.device ?: return false
        if (!isFromGamepad(device, event.source)) return false

        val port = resolvePort(device)
        val pressed = pressedScanCodesByPort.getOrPut(port) { mutableSetOf() }
        val mappedKeyCode = mapper.resolveLibretroKeyCode(event)

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                pressed.add(event.scanCode)
                if (port == 0 && !comboFiredThisHold) {
                    if (isExitCombo(pressed, mappedKeyCode)) {
                        comboFiredThisHold = true
                        onExitComboTriggered()
                        return true
                    }
                    if (isSaveStateCombo(pressed, mappedKeyCode)) {
                        comboFiredThisHold = true
                        onSaveState()
                        return true
                    }
                    if (isLoadStateCombo(pressed, mappedKeyCode)) {
                        comboFiredThisHold = true
                        onLoadState()
                        return true
                    }
                }
            }
            KeyEvent.ACTION_UP -> {
                pressed.remove(event.scanCode)
                if (pressed.isEmpty()) comboFiredThisHold = false
            }
        }

        retroView.sendKeyEvent(event.action, mappedKeyCode, port)
        return true
    }

    fun handleMotionEvent(event: MotionEvent, retroView: GLRetroView): Boolean {
        val device = event.device ?: return false
        if (!isFromGamepad(device, event.source)) return false

        val port = resolvePort(device)

        val leftX = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_X))
        val leftY = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_Y))
        retroView.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_LEFT, leftX, leftY, port)

        val rightX = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_Z))
        val rightY = applyDeadzone(event.getAxisValue(MotionEvent.AXIS_RZ))
        retroView.sendMotionEvent(GLRetroView.MOTION_SOURCE_ANALOG_RIGHT, rightX, rightY, port)

        val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
        retroView.sendMotionEvent(GLRetroView.MOTION_SOURCE_DPAD, hatX, hatY, port)

        return true
    }

    private fun applyDeadzone(value: Float, deadzone: Float = 0.18f): Float =
        if (abs(value) < deadzone) 0f else value

    private fun hasSelectPressed(pressed: Set<Int>): Boolean =
        pressed.contains(314) || pressed.contains(296)

    private fun hasStartPressed(pressed: Set<Int>): Boolean =
        pressed.contains(315) || pressed.contains(297)

    private fun isExitCombo(pressed: Set<Int>, latestKeyCode: Int): Boolean =
        hasSelectPressed(pressed) && (hasStartPressed(pressed) || latestKeyCode == KeyEvent.KEYCODE_BUTTON_START)

    private fun isSaveStateCombo(pressed: Set<Int>, latestKeyCode: Int): Boolean =
        hasSelectPressed(pressed) && (
            pressed.contains(311) || pressed.contains(293) || latestKeyCode == KeyEvent.KEYCODE_BUTTON_R1
            )

    private fun isLoadStateCombo(pressed: Set<Int>, latestKeyCode: Int): Boolean =
        hasSelectPressed(pressed) && (
            pressed.contains(310) || pressed.contains(292) || latestKeyCode == KeyEvent.KEYCODE_BUTTON_L1
            )
}

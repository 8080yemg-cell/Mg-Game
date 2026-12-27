package com.mg.gameemu.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View

class GamepadInterceptor(
    private val targetView: View,
    private val onMenuPressed: (() -> Unit)? = null
) {
    private val playerPorts = mutableMapOf<Int, Int>()

    fun resolvePort(deviceId: Int): Int {
        playerPorts[deviceId]?.let { return it }
        val port = if (playerPorts.isEmpty()) 0 else 1
        playerPorts[deviceId] = port
        return port
    }

    fun handleKeyEvent(event: KeyEvent): Boolean {
        val port = resolvePort(event.deviceId)
        if (event.keyCode == KeyEvent.KEYCODE_MENU || event.keyCode == KeyEvent.KEYCODE_BUTTON_MODE) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                onMenuPressed?.invoke()
                return true
            }
        }

        val action = when (event.action) {
            KeyEvent.ACTION_DOWN -> KeyEvent.ACTION_DOWN
            KeyEvent.ACTION_UP -> KeyEvent.ACTION_UP
            else -> return false
        }

        val methodName = if (action == KeyEvent.ACTION_DOWN) "sendKeyEvent" else "sendKeyEvent"
        return try {
            val method = targetView.javaClass.methods.firstOrNull {
                it.name == methodName && it.parameterCount == 3
            }
            if (method != null) {
                method.invoke(targetView, port, action, event.keyCode)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun handleMotionEvent(event: MotionEvent): Boolean {
        val source = event.source
        if ((source and InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK &&
            (source and InputDevice.SOURCE_GAMEPAD) != InputDevice.SOURCE_GAMEPAD
        ) {
            return false
        }

        val port = resolvePort(event.deviceId)
        val x = event.getAxisValue(MotionEvent.AXIS_X)
        val y = event.getAxisValue(MotionEvent.AXIS_Y)

        return try {
            val method = targetView.javaClass.methods.firstOrNull {
                it.name == "sendMotionEvent" && it.parameterCount == 3
            }
            if (method != null) {
                method.invoke(targetView, port, x, y)
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }
}

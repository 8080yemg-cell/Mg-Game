package com.mg.gameemu.input

import android.content.Context
import android.view.KeyEvent

class ScanCodeMapper(context: Context) {

    private val prefs = context.getSharedPreferences("gamepad_scancodes", Context.MODE_PRIVATE)

    private val defaultScanCodeMap = mutableMapOf(
        304 to KeyEvent.KEYCODE_BUTTON_A,
        305 to KeyEvent.KEYCODE_BUTTON_B,
        307 to KeyEvent.KEYCODE_BUTTON_X,
        308 to KeyEvent.KEYCODE_BUTTON_Y,
        310 to KeyEvent.KEYCODE_BUTTON_L1,
        311 to KeyEvent.KEYCODE_BUTTON_R1,
        312 to KeyEvent.KEYCODE_BUTTON_L2,
        313 to KeyEvent.KEYCODE_BUTTON_R2,
        314 to KeyEvent.KEYCODE_BUTTON_SELECT,
        315 to KeyEvent.KEYCODE_BUTTON_START,
        288 to KeyEvent.KEYCODE_BUTTON_Y,
        289 to KeyEvent.KEYCODE_BUTTON_B,
        290 to KeyEvent.KEYCODE_BUTTON_A,
        291 to KeyEvent.KEYCODE_BUTTON_X,
        292 to KeyEvent.KEYCODE_BUTTON_L1,
        293 to KeyEvent.KEYCODE_BUTTON_R1,
        296 to KeyEvent.KEYCODE_BUTTON_SELECT,
        297 to KeyEvent.KEYCODE_BUTTON_START
    )

    fun resolveLibretroKeyCode(event: KeyEvent): Int {
        val scanCode = event.scanCode
        val savedKeyCode = prefs.getInt("scan_$scanCode", -1)
        if (savedKeyCode != -1) return savedKeyCode

        defaultScanCodeMap[scanCode]?.let { return it }

        return when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L2,
            KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_SELECT -> event.keyCode

            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_DPAD_CENTER -> KeyEvent.KEYCODE_BUTTON_A

            else -> event.keyCode
        }
    }

    fun saveCustomMapping(scanCode: Int, targetLibretroKeyCode: Int) {
        prefs.edit().putInt("scan_$scanCode", targetLibretroKeyCode).apply()
    }
}

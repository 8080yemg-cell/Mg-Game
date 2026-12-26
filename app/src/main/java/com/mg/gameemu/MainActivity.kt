package com.mg.gameemu

import android.content.Context
import android.hardware.input.InputManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import com.mg.gameemu.input.GamepadInterceptor
import com.mg.gameemu.input.ScanCodeMapper
import com.swordfish.libretrodroid.GLRetroView
import com.swordfish.libretrodroid.GLRetroViewData
import java.io.File

class GamePlayActivity : FragmentActivity() {

    private lateinit var retroView: GLRetroView
    private lateinit var gamepadInterceptor: GamepadInterceptor
    private lateinit var stateFile: File
    private lateinit var inputManager: InputManager

    private val inputDeviceListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) {
            if (!::gamepadInterceptor.isInitialized) return
            val device = inputManager.getInputDevice(deviceId) ?: return
            val port = gamepadInterceptor.registerDevice(device) ?: return
            val playerLabel = if (port == 0) "Player 1 (P1)" else "Player 2 (P2)"
            showToast("تم توصيل $playerLabel: ${device.name}")
        }

        override fun onInputDeviceRemoved(deviceId: Int) {
            if (!::gamepadInterceptor.isInitialized) return
            val view = if (::retroView.isInitialized) retroView else null
            val port = gamepadInterceptor.unregisterDevice(deviceId, view) ?: return
            val playerLabel = if (port == 0) "Player 1 (P1)" else "Player 2 (P2)"
            showToast("تم فصل ذراع $playerLabel")
        }

        override fun onInputDeviceChanged(deviceId: Int) {
            if (!::gamepadInterceptor.isInitialized) return
            val device = inputManager.getInputDevice(deviceId) ?: return
            val port = gamepadInterceptor.getPortForDevice(deviceId) ?: return
            val playerLabel = if (port == 0) "Player 1 (P1)" else "Player 2 (P2)"
            showToast("تحديث $playerLabel: ${device.name}")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            )

        val romPath = intent.getStringExtra("ROM_PATH") ?: return finish()
        val romFile = File(romPath)
        val coreName = detectCoreForRom(romPath)

        val statesDir = File(filesDir, "states").apply { mkdirs() }
        stateFile = File(statesDir, "${romFile.nameWithoutExtension}.state0")

        val data = GLRetroViewData(this).apply {
            coreFilePath = coreName
            gameFilePath = romPath
            savesDirectory = File(filesDir, "saves").apply { mkdirs() }.absolutePath
            variables = arrayOf()
        }

        retroView = GLRetroView(this, data)
        lifecycle.addObserver(retroView)

        val container = FrameLayout(this)
        container.addView(retroView)
        setContentView(container)

        retroView.isFocusable = true
        retroView.isFocusableInTouchMode = true
        retroView.requestFocus()

        val mapper = ScanCodeMapper(this)
        gamepadInterceptor = GamepadInterceptor(
            mapper = mapper,
            onSaveState = { saveGameState() },
            onLoadState = { loadGameState() },
            onExitComboTriggered = { finish() }
        )

        inputManager = getSystemService(Context.INPUT_SERVICE) as InputManager
        registerAlreadyConnectedDevices()
    }

    override fun onResume() {
        super.onResume()
        inputManager.registerInputDeviceListener(inputDeviceListener, Handler(Looper.getMainLooper()))
    }

    override fun onPause() {
        super.onPause()
        inputManager.unregisterInputDeviceListener(inputDeviceListener)
    }

    private fun registerAlreadyConnectedDevices() {
        for (id in InputDevice.getDeviceIds()) {
            val device = inputManager.getInputDevice(id) ?: continue
            val port = gamepadInterceptor.registerDevice(device) ?: continue
            val playerLabel = if (port == 0) "Player 1 (P1)" else "Player 2 (P2)"
            showToast("جاهز: $playerLabel (${device.name})")
        }
    }

    private fun saveGameState() {
        val bytes = retroView.serializeState()
        if (bytes.isNotEmpty()) {
            stateFile.writeBytes(bytes)
            showToast("تم حفظ الحالة (Slot 0)")
        } else {
            showToast("تعذر حفظ الحالة لهذه اللعبة")
        }
    }

    private fun loadGameState() {
        if (!stateFile.exists()) {
            showToast("لا يوجد ملف حفظ سابق")
            return
        }
        val ok = retroView.unserializeState(stateFile.readBytes())
        showToast(if (ok) "تم استرجاع الحالة (Slot 0)" else "فشل استرجاع الحالة")
    }

    private fun showToast(message: String) {
        runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (::gamepadInterceptor.isInitialized && gamepadInterceptor.handleKeyEvent(event, retroView)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (::gamepadInterceptor.isInitialized && gamepadInterceptor.handleMotionEvent(event, retroView)) {
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun detectCoreForRom(path: String): String = when {
        path.endsWith(".n64", true) ||
            path.endsWith(".z64", true) ||
            path.endsWith(".v64", true) -> "libmupen64plus_next_gles3_libretro_android.so"
        else -> "libgenesis_plus_gx_libretro_android.so"
    }
}

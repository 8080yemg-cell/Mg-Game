package com.mg.gameemu

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import com.mg.gameemu.input.ScanCodeMapper
import java.io.File

class GamePlayActivity : FragmentActivity() {

    private lateinit var container: FrameLayout
    private lateinit var touchOverlay: FrameLayout
    private lateinit var hudBar: LinearLayout
    private lateinit var statusBanner: TextView

    private var retroView: View? = null
    private var touchControlsVisible = true
    private lateinit var mapper: ScanCodeMapper

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        mapper = ScanCodeMapper(this)
        enableImmersiveMode()

        val romPath = intent.getStringExtra("ROM_PATH").orEmpty()
        val romCore = intent.getStringExtra("ROM_CORE").orEmpty().ifBlank { "fceumm" }
        val romTitle = intent.getStringExtra("ROM_TITLE").orEmpty()
            .ifBlank { File(romPath).nameWithoutExtension }

        container = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#080A0F"))
        }

        val coreLibraryFile = resolveCoreLibrary(romCore)
        val romFile = File(romPath)

        if (romFile.exists() && coreLibraryFile != null) {
            val mounted = mountLibretroView(romFile, coreLibraryFile)
            if (!mounted) {
                showFallbackMessage(
                    "تم العثور على النواة (${coreLibraryFile.name}) لكن تعذر ربط عرض LibretroView تلقائياً."
                )
            }
        } else {
            val reason = when {
                !romFile.exists() -> "ملف اللعبة غير موجود: $romPath"
                else -> "ملف النواة غير موجود في jniLibs لـ: $romCore"
            }
            showFallbackMessage(reason)
        }

        hudBar = buildHudBar(romTitle, romCore)
        touchOverlay = buildTouchOverlay()

        container.addView(hudBar)
        container.addView(touchOverlay)

        ViewCompat.setOnApplyWindowInsetsListener(container) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            hudBar.setPadding(
                maxOf(36, sysBars.left + 20),
                maxOf(24, sysBars.top + 12),
                maxOf(36, sysBars.right + 20),
                12
            )
            touchOverlay.setPadding(
                maxOf(36, sysBars.left + 20),
                16,
                maxOf(36, sysBars.right + 20),
                maxOf(32, sysBars.bottom + 16)
            )
            insets
        }

        setContentView(container)
    }

    private fun mountLibretroView(romFile: File, coreLibraryFile: File): Boolean {
        val savesDir = File(filesDir, "saves").apply { mkdirs() }
        val systemDir = File(filesDir, "system").apply { mkdirs() }

        // 1) محاولة GLRetroView + GLRetroViewData عبر الانعكاس
        try {
            val dataClass = Class.forName("com.swordfish.libretrodroid.GLRetroViewData")
            val viewClass = Class.forName("com.swordfish.libretrodroid.GLRetroView")

            val data = dataClass.getConstructor(android.content.Context::class.java)
                .newInstance(this)
            setPropertyIfExists(data, "coreFilePath", coreLibraryFile.absolutePath)
            setPropertyIfExists(data, "gameFilePath", romFile.absolutePath)
            setPropertyIfExists(data, "systemDirectory", systemDir.absolutePath)
            setPropertyIfExists(data, "savesDirectory", savesDir.absolutePath)

            val view = viewClass.getConstructor(android.content.Context::class.java, dataClass)
                .newInstance(this, data) as View

            view.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            container.addView(view, 0)
            retroView = view
            return true
        } catch (_: Throwable) {
        }

        // 2) محاولة RetroView كخيار احتياطي
        try {
            val viewClass = Class.forName("com.swordfish.libretrodroid.RetroView")
            val view = viewClass.getConstructor(android.content.Context::class.java)
                .newInstance(this) as View

            view.javaClass.methods.firstOrNull {
                it.name == "init" && it.parameterTypes.size >= 2
            }?.let { m ->
                try {
                    m.invoke(view, coreLibraryFile.absolutePath, romFile.absolutePath)
                } catch (_: Throwable) {
                }
            }

            view.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            container.addView(view, 0)
            retroView = view
            return true
        } catch (_: Throwable) {
            return false
        }
    }

    private fun setPropertyIfExists(target: Any, propName: String, value: Any) {
        val setter = "set" + propName.replaceFirstChar { it.uppercase() }
        target.javaClass.methods.firstOrNull { it.name == setter && it.parameterCount == 1 }
            ?.invoke(target, value)
    }

    private fun resolveCoreLibrary(coreName: String): File? {
        val nativeDir = File(applicationInfo.nativeLibraryDir)
        val candidates = when (coreName.lowercase()) {
            "fceumm" -> listOf(
                "libfceumm_libretro_android.so",
                "libnestopia_libretro_android.so",
                "libgenesis_plus_gx_libretro_android.so"
            )
            "genesis_plus_gx" -> listOf(
                "libgenesis_plus_gx_libretro_android.so",
                "libfceumm_libretro_android.so"
            )
            "mupen64plus_next" -> listOf(
                "libmupen64plus_next_gles3_libretro_android.so",
                "libmupen64plus_next_gles2_libretro_android.so",
                "libfceumm_libretro_android.so"
            )
            else -> listOf(
                "lib${coreName}_libretro_android.so",
                "libfceumm_libretro_android.so"
            )
        }

        for (name in candidates) {
            val f = File(nativeDir, name)
            if (f.exists()) return f
        }
        return nativeDir.listFiles()?.firstOrNull { it.name.endsWith(".so") }
    }

    private fun buildHudBar(title: String, core: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Color.parseColor("#990E1117"))
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP
        )

        val exitBtn = makeHudButton("خروج") { finish() }
        val toggleTouchBtn = makeHudButton("إخفاء اللمس") {
            touchControlsVisible = !touchControlsVisible
            touchOverlay.visibility = if (touchControlsVisible) View.VISIBLE else View.GONE
            (it as Button).text = if (touchControlsVisible) "إخفاء اللمس" else "إظهار اللمس"
        }

        statusBanner = TextView(this@GamePlayActivity).apply {
            text = "$title  [$core]"
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        addView(exitBtn)
        addView(statusBanner)
        addView(toggleTouchBtn)
    }

    private fun buildTouchOverlay(): FrameLayout = FrameLayout(this).apply {
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        val dpadGrid = GridLayout(this@GamePlayActivity).apply {
            columnCount = 3
            rowCount = 3
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START
            )
        }

        fun addPadCell(label: String?, keyCode: Int?) {
            val cell = FrameLayout(this@GamePlayActivity).apply {
                layoutParams = GridLayout.LayoutParams().apply {
                    width = 96
                    height = 96
                    setMargins(4, 4, 4, 4)
                }
            }
            if (label != null && keyCode != null) {
                cell.addView(makePadButton(label, keyCode))
            }
            dpadGrid.addView(cell)
        }

        addPadCell(null, null)
        addPadCell("▲", KeyEvent.KEYCODE_DPAD_UP)
        addPadCell(null, null)
        addPadCell("◀", KeyEvent.KEYCODE_DPAD_LEFT)
        addPadCell("●", KeyEvent.KEYCODE_DPAD_CENTER)
        addPadCell("▶", KeyEvent.KEYCODE_DPAD_RIGHT)
        addPadCell(null, null)
        addPadCell("▼", KeyEvent.KEYCODE_DPAD_DOWN)
        addPadCell(null, null)

        val actionsBox = LinearLayout(this@GamePlayActivity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            )
        }

        val metaRow = LinearLayout(this@GamePlayActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 12)
        }
        metaRow.addView(makePadButton("SEL", KeyEvent.KEYCODE_BUTTON_SELECT, sizeDp = 72))
        metaRow.addView(makePadButton("START", KeyEvent.KEYCODE_BUTTON_START, sizeDp = 88))

        val faceRow = LinearLayout(this@GamePlayActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        faceRow.addView(makePadButton("B", KeyEvent.KEYCODE_BUTTON_B, accent = "#DC2626"))
        faceRow.addView(makePadButton("A", KeyEvent.KEYCODE_BUTTON_A, accent = "#16A34A"))

        actionsBox.addView(metaRow)
        actionsBox.addView(faceRow)

        addView(dpadGrid)
        addView(actionsBox)
    }

    private fun makeHudButton(label: String, onClick: (View) -> Unit): Button = Button(this).apply {
        text = label
        textSize = 13f
        setTextColor(Color.WHITE)
        isFocusable = true
        background = GradientDrawable().apply {
            cornerRadius = 14f
            setColor(Color.parseColor("#1F2937"))
        }
        setPadding(24, 10, 24, 10)
        setOnClickListener(onClick)
    }

    private fun makePadButton(
        label: String,
        keyCode: Int,
        sizeDp: Int = 92,
        accent: String = "#1F2937"
    ): Button = Button(this).apply {
        text = label
        textSize = 14f
        setTextColor(Color.WHITE)
        isFocusable = false
        val px = (sizeDp * resources.displayMetrics.density).toInt()
        layoutParams = LinearLayout.LayoutParams(px, px).apply {
            setMargins(8, 0, 8, 0)
        }
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(accent))
            setStroke(2, Color.parseColor("#94A3B8"))
        }
        alpha = 0.78f
        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    alpha = 1f
                    dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    alpha = 0.78f
                    dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
                    true
                }
                else -> false
            }
        }
    }

    private fun showFallbackMessage(message: String) {
        val tv = TextView(this).apply {
            text = "$message\n\nتأكد من وجود ملفات .so للنواة داخل jniLibs"
            setTextColor(Color.WHITE)
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        container.addView(tv, 0)
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun mapKeySafe(keyCode: Int): Int {
        val candidates = listOf("mapKeyCode", "map", "getMappedKey")
        for (name in candidates) {
            try {
                val method = mapper.javaClass.methods.firstOrNull {
                    it.name == name && it.parameterCount == 1 &&
                        (it.parameterTypes[0] == Int::class.javaPrimitiveType ||
                            it.parameterTypes[0] == Int::class.javaObjectType)
                } ?: continue
                val res = method.invoke(mapper, keyCode)
                if (res is Int) return res
            } catch (_: Throwable) {
            }
        }
        return keyCode
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val mapped = mapKeySafe(keyCode)
        if (forwardKeyToRetro(KeyEvent.ACTION_DOWN, mapped, event)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        val mapped = mapKeySafe(keyCode)
        if (forwardKeyToRetro(KeyEvent.ACTION_UP, mapped, event)) return true
        return super.onKeyUp(keyCode, event)
    }

    override fun onGenericMotionEvent(event: MotionEvent?): Boolean {
        if (event != null && event.isFromSource(InputDevice.SOURCE_JOYSTICK)) {
            val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
            if (hatX < -0.5f) dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
            if (hatX > 0.5f) dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
            if (hatY < -0.5f) dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP))
            if (hatY > 0.5f) dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        }
        return super.onGenericMotionEvent(event)
    }

    private fun forwardKeyToRetro(action: Int, keyCode: Int, sourceEvent: KeyEvent?): Boolean {
        val target = retroView ?: return false
        return try {
            val method = target.javaClass.methods.firstOrNull {
                it.name == "sendKeyEvent" && it.parameterTypes.size == 3
            }
            if (method != null) {
                method.invoke(target, action, keyCode, sourceEvent?.deviceId ?: 0)
                true
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    override fun onPause() {
        super.onPause()
        invokeLifecycle("onPause")
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveMode()
        invokeLifecycle("onResume")
    }

    override fun onDestroy() {
        invokeLifecycle("onDestroy")
        super.onDestroy()
    }

    private fun invokeLifecycle(name: String) {
        val target = retroView ?: return
        try {
            target.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }
                ?.invoke(target)
        } catch (_: Throwable) {
        }
    }
}

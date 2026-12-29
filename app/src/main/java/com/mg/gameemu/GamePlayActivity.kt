package com.mg.gameemu

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.opengl.GLSurfaceView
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
    private var activeSession: Any? = null
    private var touchControlsVisible = true
    private lateinit var mapper: ScanCodeMapper
    private var lastMountError: String = ""

    private data class CtorAttempt(
        val paramTypes: Array<Class<*>>,
        val args: Array<Any>
    )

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
                    "تعذر تشغيل النواة (${coreLibraryFile.name})\n$lastMountError"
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
        val errors = mutableListOf<String>()

        val viewClassNames = listOf(
            "com.swordfish.libretrodroid.GLRetroView",
            "com.swordfish.libretrodroid.RetroView",
            "com.swordfish.libretrodroid.LibretroDroidView"
        )
        val dataClassNames = listOf(
            "com.swordfish.libretrodroid.GLRetroViewData",
            "com.swordfish.libretrodroid.RetroViewData"
        )

        for (viewName in viewClassNames) {
            val viewClass = try {
                Class.forName(viewName)
            } catch (t: Throwable) {
                errors.add("$viewName: ${t.javaClass.simpleName}")
                continue
            }

            for (dataName in dataClassNames) {
                try {
                    val dataClass = Class.forName(dataName)
                    val data = dataClass.getConstructor(Context::class.java).newInstance(this)
                    setFieldOrSetter(data, "coreFilePath", coreLibraryFile.absolutePath)
                    setFieldOrSetter(data, "gameFilePath", romFile.absolutePath)
                    setFieldOrSetter(data, "systemDirectory", systemDir.absolutePath)
                    setFieldOrSetter(data, "savesDirectory", savesDir.absolutePath)

                    val ctor = viewClass.constructors.firstOrNull { c ->
                        c.parameterTypes.size == 2 &&
                            Context::class.java.isAssignableFrom(c.parameterTypes[0]) &&
                            c.parameterTypes[1].isAssignableFrom(dataClass)
                    }
                    if (ctor != null) {
                        val view = ctor.newInstance(this, data) as View
                        attachRetroView(view)
                        return true
                    }
                } catch (t: Throwable) {
                    val cause = t.cause ?: t
                    errors.add("$dataName: ${cause.javaClass.simpleName}")
                }
            }

            try {
                val simpleCtor = viewClass.getConstructor(Context::class.java)
                val view = simpleCtor.newInstance(this) as View

                val initMethod = view.javaClass.methods.firstOrNull { m ->
                    m.name == "init" && m.parameterTypes.size >= 2 &&
                        m.parameterTypes[0] == String::class.java &&
                        m.parameterTypes[1] == String::class.java
                }
                if (initMethod != null) {
                    when (initMethod.parameterTypes.size) {
                        2 -> initMethod.invoke(view, coreLibraryFile.absolutePath, romFile.absolutePath)
                        3 -> initMethod.invoke(
                            view,
                            coreLibraryFile.absolutePath,
                            romFile.absolutePath,
                            systemDir.absolutePath
                        )
                        else -> initMethod.invoke(
                            view,
                            coreLibraryFile.absolutePath,
                            romFile.absolutePath,
                            systemDir.absolutePath,
                            savesDir.absolutePath
                        )
                    }
                } else {
                    setFieldOrSetter(view, "coreFilePath", coreLibraryFile.absolutePath)
                    setFieldOrSetter(view, "gameFilePath", romFile.absolutePath)
                    setFieldOrSetter(view, "systemDirectory", systemDir.absolutePath)
                    setFieldOrSetter(view, "savesDirectory", savesDir.absolutePath)
                }

                attachRetroView(view)
                return true
            } catch (t: Throwable) {
                val cause = t.cause ?: t
                errors.add("$viewName(Context): ${cause.javaClass.simpleName}")
            }
        }

        try {
            val sessionClass = Class.forName("com.swordfish.libretrodroid.session.LibretroDroidSession")
            val rendererClass = Class.forName("com.swordfish.libretrodroid.session.LibretroDroidRenderer")

            val session = createInstanceFlexible(
                sessionClass,
                listOf(
                    CtorAttempt(arrayOf<Class<*>>(Context::class.java), arrayOf<Any>(this)),
                    CtorAttempt(emptyArray(), emptyArray())
                )
            )

            if (session != null) {
                setFieldOrSetter(session, "corePath", coreLibraryFile.absolutePath)
                setFieldOrSetter(session, "coreFilePath", coreLibraryFile.absolutePath)
                setFieldOrSetter(session, "gamePath", romFile.absolutePath)
                setFieldOrSetter(session, "gameFilePath", romFile.absolutePath)
                setFieldOrSetter(session, "systemDirectory", systemDir.absolutePath)
                setFieldOrSetter(session, "savesDirectory", savesDir.absolutePath)

                invokeMatchingMethod(
                    session,
                    listOf("loadGame", "initialize", "init", "start", "onCreate"),
                    coreLibraryFile.absolutePath,
                    romFile.absolutePath,
                    systemDir.absolutePath,
                    savesDir.absolutePath
                )
                activeSession = session
            }

            val rendererAttempts = buildList {
                if (session != null) {
                    add(CtorAttempt(arrayOf<Class<*>>(Context::class.java, sessionClass), arrayOf<Any>(this@GamePlayActivity, session)))
                    add(CtorAttempt(arrayOf<Class<*>>(sessionClass), arrayOf<Any>(session)))
                }
                add(CtorAttempt(arrayOf<Class<*>>(Context::class.java), arrayOf<Any>(this@GamePlayActivity)))
                add(CtorAttempt(emptyArray(), emptyArray()))
            }

            val renderer = createInstanceFlexible(rendererClass, rendererAttempts)

            val glSurfaceView = GLSurfaceView(this).apply {
                setEGLContextClientVersion(2)
                preserveEGLContextOnPause = true
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }

            if (renderer is GLSurfaceView.Renderer) {
                glSurfaceView.setRenderer(renderer)
                glSurfaceView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                attachRetroView(glSurfaceView)
                return true
            }

            errors.add("Renderer لم يطبق GLSurfaceView.Renderer")
        } catch (t: Throwable) {
            val cause = t.cause ?: t
            errors.add("Session/Renderer: ${cause.javaClass.simpleName}: ${cause.message}")
        }

        lastMountError = errors.takeLast(2).joinToString(" | ")
        return false
    }

    private fun createInstanceFlexible(
        clazz: Class<*>,
        attempts: List<CtorAttempt>
    ): Any? {
        for (attempt in attempts) {
            val types = attempt.paramTypes
            val args = attempt.args
            if (args.size != types.size) continue
            try {
                val ctor = clazz.constructors.firstOrNull { c ->
                    c.parameterTypes.size == types.size &&
                        c.parameterTypes.zip(types).all { (actual, expected) ->
                            actual.isAssignableFrom(expected)
                        }
                }
                if (ctor != null) {
                    return ctor.newInstance(*args)
                }
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun invokeMatchingMethod(
        target: Any,
        names: List<String>,
        corePath: String,
        gamePath: String,
        systemDir: String,
        savesDir: String
    ) {
        for (name in names) {
            val m = target.javaClass.methods.firstOrNull { it.name == name } ?: continue
            try {
                when (m.parameterCount) {
                    0 -> {
                        m.invoke(target)
                        return
                    }
                    1 -> {
                        if (Context::class.java.isAssignableFrom(m.parameterTypes[0])) {
                            m.invoke(target, this)
                            return
                        }
                    }
                    2 -> {
                        m.invoke(target, corePath, gamePath)
                        return
                    }
                    3 -> {
                        m.invoke(target, corePath, gamePath, systemDir)
                        return
                    }
                    4 -> {
                        m.invoke(target, corePath, gamePath, systemDir, savesDir)
                        return
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun attachRetroView(view: View) {
        view.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        container.addView(view, 0)
        retroView = view
    }

    private fun setFieldOrSetter(target: Any, propName: String, value: Any) {
        val setter = "set" + propName.replaceFirstChar { it.uppercase() }
        val m = target.javaClass.methods.firstOrNull { it.name == setter && it.parameterCount == 1 }
        if (m != null) {
            try {
                m.invoke(target, value)
                return
            } catch (_: Throwable) {
            }
        }
        try {
            val f = target.javaClass.getDeclaredField(propName)
            f.isAccessible = true
            f.set(target, value)
        } catch (_: Throwable) {
        }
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

        val cellPx = (64 * resources.displayMetrics.density).toInt()
        fun addPadCell(label: String?, keyCode: Int?) {
            val cell = FrameLayout(this@GamePlayActivity).apply {
                layoutParams = GridLayout.LayoutParams().apply {
                    width = cellPx
                    height = cellPx
                    setMargins(3, 3, 3, 3)
                }
            }
            if (label != null && keyCode != null) {
                val btn = makePadButton(label, keyCode, sizeDp = 62).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
                cell.addView(btn)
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
        metaRow.addView(makePadButton("SEL", KeyEvent.KEYCODE_BUTTON_SELECT, sizeDp = 66))
        metaRow.addView(makePadButton("START", KeyEvent.KEYCODE_BUTTON_START, sizeDp = 78))

        val faceRow = LinearLayout(this@GamePlayActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        faceRow.addView(makePadButton("B", KeyEvent.KEYCODE_BUTTON_B, sizeDp = 76, accent = "#DC2626"))
        faceRow.addView(makePadButton("A", KeyEvent.KEYCODE_BUTTON_A, sizeDp = 76, accent = "#16A34A"))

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
        sizeDp: Int = 74,
        accent: String = "#1F2937"
    ): Button = Button(this).apply {
        text = label
        textSize = 13f
        setTextColor(Color.WHITE)
        isFocusable = false
        setPadding(0, 0, 0, 0)
        val px = (sizeDp * resources.displayMetrics.density).toInt()
        layoutParams = LinearLayout.LayoutParams(px, px).apply {
            setMargins(8, 0, 8, 0)
        }
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(accent))
            setStroke(2, Color.parseColor("#94A3B8"))
        }
        alpha = 0.80f
        setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    alpha = 1f
                    dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    alpha = 0.80f
                    dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
                    true
                }
                else -> false
            }
        }
    }

    private fun showFallbackMessage(message: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#CC111827"))
            setPadding(32, 20, 32, 20)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = (96 * resources.displayMetrics.density).toInt()
            }
        }
        val tv = TextView(this).apply {
            text = message
            setTextColor(Color.WHITE)
            textSize = 13f
            gravity = Gravity.CENTER
        }
        box.addView(tv)
        container.addView(box, 0)
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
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
        activeSession?.let { invokeZeroOrContextLifecycle(it, "onPause") }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveMode()
        invokeLifecycle("onResume")
        activeSession?.let { invokeZeroOrContextLifecycle(it, "onResume") }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveMode()
        }
    }

    override fun onDestroy() {
        invokeLifecycle("onDestroy")
        activeSession?.let { invokeZeroOrContextLifecycle(it, "onDestroy") }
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

    private fun invokeZeroOrContextLifecycle(target: Any, name: String) {
        try {
            val zero = target.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }
            if (zero != null) {
                zero.invoke(target)
                return
            }
            val withCtx = target.javaClass.methods.firstOrNull {
                it.name == name && it.parameterCount == 1 &&
                    Context::class.java.isAssignableFrom(it.parameterTypes[0])
            }
            withCtx?.invoke(target, this)
        } catch (_: Throwable) {
        }
    }
}

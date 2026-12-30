package com.mg.gameemu

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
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
import dalvik.system.DexFile
import java.io.File
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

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
            val mounted = mountSessionEngine(romFile, coreLibraryFile)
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

    private fun mountSessionEngine(romFile: File, coreLibraryFile: File): Boolean {
        val savesDir = File(filesDir, "saves").apply { mkdirs() }
        val systemDir = File(filesDir, "system").apply { mkdirs() }

        try {
            val sessionClass = Class.forName("com.swordfish.libretrodroid.session.LibretroDroidSession")
            val configClass = findOptionalConfigClass()

            val gameSource = findOptionalGameSourceClass()?.let { srcClass ->
                buildObjectWithFallbacks(
                    srcClass,
                    listOf(
                        arrayOf(romFile.absolutePath),
                        arrayOf(romFile.absolutePath, null)
                    )
                )
            }

            val sessionConfig = configClass?.let { cfgClass ->
                buildSessionConfig(
                    configClass = cfgClass,
                    corePath = coreLibraryFile.absolutePath,
                    gameSource = gameSource,
                    systemDir = systemDir.absolutePath,
                    savesDir = savesDir.absolutePath
                )
            }

            val session = buildSessionInstance(
                sessionClass = sessionClass,
                sessionConfig = sessionConfig,
                corePath = coreLibraryFile.absolutePath,
                romPath = romFile.absolutePath,
                systemDir = systemDir.absolutePath,
                savesDir = savesDir.absolutePath
            )

            if (session == null) {
                val sigs = sessionClass.declaredConstructors.joinToString(" | ") { c ->
                    c.parameterTypes.joinToString(",") { it.simpleName }
                }
                lastMountError = "فشل إنشاء LibretroDroidSession\nCtors: $sigs"
                return false
            }

            activeSession = session
            configureSessionPaths(session, coreLibraryFile.absolutePath, romFile.absolutePath, systemDir.absolutePath, savesDir.absolutePath)

            val surfaceView = SurfaceView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        invokeSurfaceMethod(
                            session,
                            listOf("surfaceCreated", "onSurfaceCreated", "setSurface", "attachSurface"),
                            holder.surface
                        )
                    }

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        invokeSurfaceChanged(session, holder.surface, width, height)
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        invokeSurfaceMethod(
                            session,
                            listOf("surfaceDestroyed", "onSurfaceDestroyed", "detachSurface"),
                            holder.surface
                        )
                    }
                })
            }

            attachRetroView(surfaceView)
            invokeLifecycleMethod(session, "start")
            return true
        } catch (t: Throwable) {
            val cause = t.cause ?: t
            lastMountError = "Session Error: ${cause.javaClass.simpleName}: ${cause.message.orEmpty()}"
            return false
        }
    }

    private fun findOptionalConfigClass(): Class<*>? {
        val names = listOf(
            "com.swordfish.libretrodroid.SessionConfig",
            "com.swordfish.libretrodroid.session.SessionConfig"
        )
        for (n in names) {
            runCatching { return Class.forName(n) }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun findOptionalGameSourceClass(): Class<*>? {
        val names = listOf(
            "com.swordfish.libretrodroid.SessionConfig\$GameSource\$Path",
            "com.swordfish.libretrodroid.session.SessionConfig\$GameSource\$Path"
        )
        for (n in names) {
            runCatching { return Class.forName(n) }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun configureSessionPaths(
        session: Any,
        corePath: String,
        romPath: String,
        systemDir: String,
        savesDir: String
    ) {
        val setters = listOf(
            "corePath" to corePath,
            "coreFilePath" to corePath,
            "gamePath" to romPath,
            "gameFilePath" to romPath,
            "systemDirectory" to systemDir,
            "savesDirectory" to savesDir
        )
        for ((prop, value) in setters) {
            val setterName = "set" + prop.replaceFirstChar { it.uppercase() }
            runCatching {
                session.javaClass.methods.firstOrNull { it.name == setterName && it.parameterCount == 1 }
                    ?.invoke(session, value)
            }
            runCatching {
                val f = session.javaClass.getDeclaredField(prop)
                f.isAccessible = true
                f.set(session, value)
            }
        }
    }

    private fun buildSessionConfig(
        configClass: Class<*>,
        corePath: String,
        gameSource: Any?,
        systemDir: String,
        savesDir: String
    ): Any? {
        val candidates = listOfNotNull(
            gameSource?.let { arrayOf<Any?>(corePath, it, systemDir, savesDir, emptyList<Any>(), false, false, null, null) },
            gameSource?.let { arrayOf<Any?>(corePath, it, systemDir, savesDir) },
            arrayOf<Any?>(corePath, gameSource, systemDir, savesDir)
        )
        buildObjectWithFallbacks(configClass, candidates)?.let { return it }

        val sortedCtors = configClass.declaredConstructors
            .filter { Modifier.isPublic(it.modifiers) }
            .sortedBy { it.parameterCount }

        for (ctor in sortedCtors) {
            val args = ctor.parameterTypes.mapIndexed { idx, param ->
                when {
                    param == String::class.java && idx == 0 -> corePath
                    param == String::class.java && systemDir.isNotEmpty() -> systemDir
                    gameSource != null && param.isInstance(gameSource) -> gameSource
                    isBooleanType(param) -> false
                    isIntType(param) -> 0
                    isFloatType(param) -> 1f
                    List::class.java.isAssignableFrom(param) -> emptyList<Any>()
                    Map::class.java.isAssignableFrom(param) -> emptyMap<Any, Any>()
                    else -> null
                }
            }.toTypedArray()

            runCatching {
                ctor.isAccessible = true
                return ctor.newInstance(*args)
            }
        }
        return null
    }

    private fun buildSessionInstance(
        sessionClass: Class<*>,
        sessionConfig: Any?,
        corePath: String,
        romPath: String,
        systemDir: String,
        savesDir: String
    ): Any? {
        val ctors = sessionClass.declaredConstructors
            .filter { Modifier.isPublic(it.modifiers) }
            .sortedBy { it.parameterCount }

        for (ctor in ctors) {
            var stringIndex = 0
            val args = ctor.parameterTypes.map { param ->
                when {
                    Context::class.java.isAssignableFrom(param) -> this
                    sessionConfig != null && param.isInstance(sessionConfig) -> sessionConfig
                    param == String::class.java -> {
                        val picked = when (stringIndex++) {
                            0 -> corePath
                            1 -> romPath
                            2 -> systemDir
                            else -> savesDir
                        }
                        picked
                    }
                    param.name.contains("CoroutineScope") -> createDummyCoroutineScope(param)
                    param.name.contains("Lifecycle") -> lifecycle
                    List::class.java.isAssignableFrom(param) -> emptyList<Any>()
                    isBooleanType(param) -> true
                    else -> null
                }
            }.toTypedArray()

            runCatching {
                ctor.isAccessible = true
                return ctor.newInstance(*args)
            }
        }
        return null
    }

    private fun isBooleanType(type: Class<*>): Boolean =
        type == Boolean::class.javaPrimitiveType || type == Boolean::class.javaObjectType

    private fun isIntType(type: Class<*>): Boolean =
        type == Int::class.javaPrimitiveType || type == Int::class.javaObjectType

    private fun isFloatType(type: Class<*>): Boolean =
        type == Float::class.javaPrimitiveType || type == Float::class.javaObjectType

    private fun createDummyCoroutineScope(scopeClass: Class<*>): Any? {
        if (!scopeClass.isInterface) return null
        return runCatching {
            val emptyCtx = Class.forName("kotlin.coroutines.EmptyCoroutineContext")
                .getField("INSTANCE").get(null)
            Proxy.newProxyInstance(
                scopeClass.classLoader,
                arrayOf(scopeClass)
            ) { _, method, _ ->
                if (method.name == "getCoroutineContext") emptyCtx else null
            }
        }.getOrNull()
    }

    private fun buildObjectWithFallbacks(clazz: Class<*>, attempts: List<Array<Any?>>): Any? {
        for (args in attempts) {
            val ctor = clazz.declaredConstructors.firstOrNull { c ->
                c.parameterCount == args.size && c.parameterTypes.zip(args).all { (p, v) ->
                    v == null || wrapPrimitive(p).isInstance(v)
                }
            } ?: continue
            runCatching {
                ctor.isAccessible = true
                return ctor.newInstance(*args)
            }
        }
        return null
    }

    private fun wrapPrimitive(type: Class<*>): Class<*> = when {
        isBooleanType(type) -> Boolean::class.javaObjectType
        isIntType(type) -> Int::class.javaObjectType
        isFloatType(type) -> Float::class.javaObjectType
        else -> type
    }

    private fun invokeSurfaceMethod(target: Any, names: List<String>, surface: Any) {
        for (name in names) {
            val m = target.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 1 } ?: continue
            runCatching {
                m.invoke(target, surface)
                return
            }
        }
    }

    private fun invokeSurfaceChanged(target: Any, surface: Any, width: Int, height: Int) {
        val m3 = target.javaClass.methods.firstOrNull { it.name == "surfaceChanged" && it.parameterCount == 3 }
        if (m3 != null) {
            runCatching {
                m3.invoke(target, surface, width, height)
                return
            }
        }
        val m2 = target.javaClass.methods.firstOrNull { it.name == "onSurfaceChanged" && it.parameterCount == 2 }
        runCatching { m2?.invoke(target, width, height) }
    }

    private fun attachRetroView(view: View) {
        view.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        container.addView(view, 0)
        retroView = view
    }

    @Suppress("DEPRECATION")
    private fun inspectSessionDexSummary(): String {
        val paths = buildList {
            add(applicationInfo.sourceDir)
            applicationInfo.splitSourceDirs?.let { addAll(it) }
        }
        val matches = mutableListOf<String>()
        for (p in paths) {
            runCatching {
                val dex = DexFile(p)
                val entries = dex.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement()
                    if (name.startsWith("com.swordfish.libretrodroid.") && !name.contains('$')) {
                        matches.add(name.substringAfterLast('.'))
                    }
                }
                dex.close()
            }
        }
        return matches.distinct().sorted().take(8).joinToString(", ")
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
        val summary = inspectSessionDexSummary()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#E6111827"))
            setPadding(28, 16, 28, 16)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = (88 * resources.displayMetrics.density).toInt()
            }
        }
        val tv = TextView(this).apply {
            text = if (summary.isNotBlank()) "$message\n[$summary]" else message
            setTextColor(Color.WHITE)
            textSize = 12f
            maxLines = 4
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
        if (forwardKeyToSession(KeyEvent.ACTION_DOWN, mapped, event)) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        val mapped = mapKeySafe(keyCode)
        if (forwardKeyToSession(KeyEvent.ACTION_UP, mapped, event)) return true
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

    private fun forwardKeyToSession(action: Int, keyCode: Int, sourceEvent: KeyEvent?): Boolean {
        val session = activeSession ?: return false
        val method = session.javaClass.methods.firstOrNull {
            it.name == "sendKeyEvent" && it.parameterTypes.size in 2..3
        } ?: return false
        return runCatching {
            when (method.parameterCount) {
                2 -> method.invoke(session, action, keyCode)
                else -> method.invoke(session, action, keyCode, sourceEvent?.deviceId ?: 0)
            }
            true
        }.getOrDefault(false)
    }

    override fun onPause() {
        super.onPause()
        activeSession?.let { invokeLifecycleMethod(it, "pause") }
    }

    override fun onResume() {
        super.onResume()
        enableImmersiveMode()
        activeSession?.let { invokeLifecycleMethod(it, "resume") }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            enableImmersiveMode()
        }
    }

    override fun onDestroy() {
        activeSession?.let { invokeLifecycleMethod(it, "stop") }
        super.onDestroy()
    }

    private fun invokeLifecycleMethod(target: Any, name: String) {
        runCatching {
            target.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }
                ?.invoke(target)
        }
    }
}

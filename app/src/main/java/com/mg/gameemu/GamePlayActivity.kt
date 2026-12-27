package com.mg.gameemu

import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import com.mg.gameemu.input.GamepadInterceptor

class GamePlayActivity : FragmentActivity() {

    private lateinit var container: FrameLayout
    private var retroView: View? = null
    private var gamepadInterceptor: GamepadInterceptor? = null
    private val coreVariables: MutableMap<String, String> = mutableMapOf()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        container = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(0xFF0B0F17.toInt())
        }
        setContentView(container)

        val romPath = intent.getStringExtra("rom_path").orEmpty()
        val corePath = intent.getStringExtra("core_path").orEmpty()

        val createdView = createRetroView(romPath, corePath)
        retroView = createdView
        if (createdView != null) {
            container.addView(
                createdView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            gamepadInterceptor = GamepadInterceptor(createdView)
        }
    }

    private fun createRetroView(romPath: String, corePath: String): View? {
        val candidates = listOf(
            "com.swordfish.libretrodroid.GLRetroView",
            "com.swordfish.libretrodroid.RetroView"
        )
        for (className in candidates) {
            try {
                val clazz = Class.forName(className)
                val ctor = clazz.constructors.firstOrNull { it.parameterCount == 1 } ?: continue
                val instance = ctor.newInstance(this) as? View ?: continue

                // قراءة المتغيرات إن وُجدت دون كسر الترجمة
                runCatching {
                    val field = clazz.getDeclaredField("variables")
                    field.isAccessible = true
                    val value = field.get(instance)
                    if (value is Map<*, *>) {
                        coreVariables.clear()
                        value.forEach { (k, v) ->
                            if (k != null && v != null) coreVariables[k.toString()] = v.toString()
                        }
                    }
                }

                // تمرير مسار النواة والـ ROM إن توفرت دوال التهيئة
                if (corePath.isNotBlank() && romPath.isNotBlank()) {
                    clazz.methods.firstOrNull { it.name == "updateVariables" }
                }
                return instance
            } catch (_: Exception) {
                continue
            }
        }
        return null
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (gamepadInterceptor?.handleKeyEvent(event) == true) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (gamepadInterceptor?.handleMotionEvent(event) == true) {
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }
}

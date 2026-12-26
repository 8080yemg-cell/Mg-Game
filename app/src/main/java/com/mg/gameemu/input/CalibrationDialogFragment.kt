package com.mg.gameemu.input

import android.app.AlertDialog
import android.app.Dialog
import android.os.Bundle
import android.view.KeyEvent
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.fragment.app.DialogFragment

class CalibrationDialogFragment(
    private val mapper: ScanCodeMapper
) : DialogFragment() {

    private var lastScanCode: Int = -1
    private lateinit var infoText: TextView

    private val targetButtons = listOf(
        "BUTTON_A" to KeyEvent.KEYCODE_BUTTON_A,
        "BUTTON_B" to KeyEvent.KEYCODE_BUTTON_B,
        "BUTTON_X" to KeyEvent.KEYCODE_BUTTON_X,
        "BUTTON_Y" to KeyEvent.KEYCODE_BUTTON_Y,
        "BUTTON_L1" to KeyEvent.KEYCODE_BUTTON_L1,
        "BUTTON_R1" to KeyEvent.KEYCODE_BUTTON_R1,
        "BUTTON_L2 (Z N64)" to KeyEvent.KEYCODE_BUTTON_L2,
        "BUTTON_SELECT" to KeyEvent.KEYCODE_BUTTON_SELECT,
        "BUTTON_START" to KeyEvent.KEYCODE_BUTTON_START
    )

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val ctx = requireContext()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 36, 48, 36)
        }

        infoText = TextView(ctx).apply {
            text = "اضغط أي زر في ذراع التحكم لقراءة scanCode..."
            textSize = 16f
        }

        val spinner = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, targetButtons.map { it.first })
        }

        val saveBtn = Button(ctx).apply {
            text = "حفظ الربط"
            setOnClickListener {
                if (lastScanCode != -1) {
                    val selectedKey = targetButtons[spinner.selectedItemPosition].second
                    mapper.saveCustomMapping(lastScanCode, selectedKey)
                    infoText.text = "تم حفظ scanCode=$lastScanCode -> ${targetButtons[spinner.selectedItemPosition].first}"
                }
            }
        }

        root.addView(infoText)
        root.addView(spinner)
        root.addView(saveBtn)

        return AlertDialog.Builder(ctx)
            .setTitle("معايرة الذراع - Mg Game Emu")
            .setView(root)
            .setNegativeButton("إغلاق", null)
            .create().apply {
                setOnKeyListener { _, _, event ->
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        lastScanCode = event.scanCode
                        val devName = event.device?.name ?: "Unknown"
                        infoText.text = "الجهاز: $devName\nscanCode: ${event.scanCode} | keyCode: ${event.keyCode}"
                        true
                    } else {
                        false
                    }
                }
            }
    }
}

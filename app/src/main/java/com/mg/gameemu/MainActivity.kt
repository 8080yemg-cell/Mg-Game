package com.mg.gameemu

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.mg.gameemu.core.RomItem
import com.mg.gameemu.core.RomScanner
import com.mg.gameemu.input.CalibrationDialogFragment
import com.mg.gameemu.input.ScanCodeMapper

class MainActivity : FragmentActivity() {

    private lateinit var listView: ListView
    private lateinit var statusText: TextView
    private var roms: List<RomItem> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 28, 36, 28)
        }

        val headerBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        statusText = TextView(this).apply {
            text = "Mg Game Emu 0.1.0 - جاري البحث..."
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val calibrateBtn = Button(this).apply {
            text = "معايرة الذراع"
            setOnClickListener {
                CalibrationDialogFragment(ScanCodeMapper(this@MainActivity))
                    .show(supportFragmentManager, "calibrate")
            }
        }

        val rescanBtn = Button(this).apply {
            text = "إعادة فحص"
            setOnClickListener { loadRoms() }
        }

        headerBar.addView(statusText)
        headerBar.addView(calibrateBtn)
        headerBar.addView(rescanBtn)

        listView = ListView(this).apply {
            isFocusable = true
            setOnItemClickListener { _, _, position, _ ->
                val item = roms[position]
                startActivity(
                    Intent(this@MainActivity, GamePlayActivity::class.java).apply {
                        putExtra("ROM_PATH", item.path)
                    }
                )
            }
        }

        root.addView(headerBar)
        root.addView(listView)
        setContentView(root)

        ensureStoragePermissionAndLoad()
    }

    private fun ensureStoragePermissionAndLoad() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                statusText.text = "فعّل صلاحية الوصول للملفات ثم اضغط إعادة فحص"
                return
            }
        } else {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 101)
                return
            }
        }
        loadRoms()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            loadRoms()
        }
    }

    private fun loadRoms() {
        roms = RomScanner.scanRoms()
        if (roms.isEmpty()) {
            statusText.text = "لم يتم العثور على ROMs (ضعها في /Roms أو USB)"
            listView.adapter = null
            return
        }
        statusText.text = "Mg Game Emu 0.1.0 - الألعاب: ${roms.size}"
        listView.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, roms.map { "[${it.system}] ${it.title}" })
    }
}

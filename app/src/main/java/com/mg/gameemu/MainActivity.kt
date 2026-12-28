package com.mg.gameemu

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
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

    private val prefs by lazy { getSharedPreferences("mg_games_prefs", MODE_PRIVATE) }

    private val pickRomFolderLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            if (uri == null) return@registerForActivityResult

            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                // بعض الأجهزة أو وحدات التخزين لا تدعم الصلاحية الدائمة لـ URI
            }

            prefs.edit().putString("roms_tree_uri", uri.toString()).apply()
            loadRoms()
        }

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
            text = "Mg Games 0.1.0 - جاري البحث..."
            textSize = 18f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val calibrateBtn = Button(this).apply {
            text = "معايرة الذراع"
            isFocusable = true
            setOnClickListener {
                CalibrationDialogFragment(ScanCodeMapper(this@MainActivity))
                    .show(supportFragmentManager, "calibrate")
            }
        }

        val pickFolderBtn = Button(this).apply {
            text = "اختيار مجلد ROMs"
            isFocusable = true
            setOnClickListener { openRomFolderPicker() }
        }

        headerBar.addView(statusText)
        headerBar.addView(calibrateBtn)
        headerBar.addView(pickFolderBtn)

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

    private fun openRomFolderPicker() {
        val savedUri = prefs.getString("roms_tree_uri", null)?.let(Uri::parse)
        pickRomFolderLauncher.launch(savedUri)
    }

    private fun getSavedRomsUri(): Uri? =
        prefs.getString("roms_tree_uri", null)?.let(Uri::parse)

    private fun ensureStoragePermissionAndLoad() {
        if (getSavedRomsUri() != null) {
            loadRoms()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                statusText.text = "فعّل صلاحية الملفات أو اضغط اختيار مجلد ROMs"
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
        if (requestCode == 101) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                loadRoms()
            } else {
                statusText.text = "تم رفض صلاحية التخزين؛ استخدم اختيار مجلد ROMs"
            }
        }
    }

    private fun loadRoms() {
        val savedUri = getSavedRomsUri()
        roms = RomScanner.scanRoms()
        if (roms.isEmpty()) {
            val sourceHint = savedUri?.lastPathSegment ?: "/Roms أو USB"
            statusText.text = "لا توجد ROMs في: $sourceHint"
            listView.adapter = null
            return
        }
        statusText.text = "Mg Games 0.1.0 - الألعاب: ${roms.size}"
        listView.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_list_item_1,
            roms.map { "[${it.system}] ${it.title}" }
        )
    }
}

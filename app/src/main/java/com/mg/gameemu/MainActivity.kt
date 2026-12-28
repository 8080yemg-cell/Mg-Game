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
    private val requestRomFolderCode = 202
    private val requestStorageCode = 101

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
            isFocusableInTouchMode = true
            setOnClickListener {
                CalibrationDialogFragment(ScanCodeMapper(this@MainActivity))
                    .show(supportFragmentManager, "calibrate")
            }
        }

        val pickFolderBtn = Button(this).apply {
            text = "اختيار مجلد ROMs"
            isFocusable = true
            isFocusableInTouchMode = true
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
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
            getSavedRomsUri()?.let {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    putExtra("android.provider.extra.INITIAL_URI", it)
                }
            }
        }
        try {
            startActivityForResult(intent, requestRomFolderCode)
        } catch (_: Exception) {
            statusText.text = "تعذر فتح منتقي المجلدات على هذا الجهاز"
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == requestRomFolderCode && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val takeFlags = data.flags and (
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    if (takeFlags != 0) takeFlags else Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }
            prefs.edit().putString("roms_tree_uri", uri.toString()).apply()
            loadRoms()
        }
    }

    private fun getSavedRomsUri(): Uri? =
        prefs.getString("roms_tree_uri", null)?.let {
            try {
                Uri.parse(it)
            } catch (_: Exception) {
                null
            }
        }

    private fun ensureStoragePermissionAndLoad() {
        if (getSavedRomsUri() != null) {
            loadRoms()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (_: Exception) {
                }
                statusText.text = "فعّل صلاحية الملفات أو اضغط اختيار مجلد ROMs"
                return
            }
        } else {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE),
                    requestStorageCode
                )
                return
            }
        }
        loadRoms()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == requestStorageCode) {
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
            statusText.text = "لم يتم العثور على ROMs في: $sourceHint"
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

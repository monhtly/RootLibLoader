package com.sans.rootlibloader

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream

/**
 * RootLibLoader — one screen, no libraries.
 *
 * Picks a mod .so, then as root copies it + the bundled loader script +
 * frida-inject to /data/local/tmp and injects the .so into the already
 * running game with frida-inject. The game APK is never touched, so its
 * original signature (and multiplayer attestation) stays intact.
 */
class MainActivity : Activity() {

    private lateinit var rootStatus: TextView
    private lateinit var packageEdit: EditText
    private lateinit var pickedLabel: TextView
    private lateinit var pathEdit: EditText
    private lateinit var loadButton: Button
    private lateinit var logView: TextView
    private lateinit var scrollView: ScrollView

    private var pickedUri: Uri? = null

    companion object {
        private const val REQ_PICK_SO = 1001
        private const val TMP = "/data/local/tmp"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        checkRoot()
    }

    // ---------- UI ----------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        val pad = dp(16)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        val title = TextView(this).apply {
            text = "RootLibLoader"
            textSize = 26f
            setPadding(0, 0, 0, dp(4))
        }
        root.addView(title)

        rootStatus = TextView(this).apply {
            text = "Root: checking..."
            textSize = 16f
            setPadding(0, 0, 0, dp(12))
        }
        root.addView(rootStatus)

        root.addView(TextView(this).apply { text = "Game package" })
        packageEdit = EditText(this).apply {
            setText("com.fengu.gorillasoccer")
            setSingleLine(true)
        }
        root.addView(packageEdit, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val pickButton = Button(this).apply {
            text = "Pick .so"
            setOnClickListener { pickSo() }
        }
        root.addView(pickButton)

        pickedLabel = TextView(this).apply {
            text = "No .so picked"
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(pickedLabel)

        root.addView(TextView(this).apply { text = "Or .so path (optional)" })
        pathEdit = EditText(this).apply {
            hint = "/sdcard/Download/libmod.so"
            setSingleLine(true)
        }
        root.addView(pathEdit, ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        loadButton = Button(this).apply {
            text = "LOAD"
            textSize = 22f
            gravity = Gravity.CENTER
            setOnClickListener { onLoad() }
        }
        val loadParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        loadParams.topMargin = dp(12)
        loadParams.bottomMargin = dp(12)
        root.addView(loadButton, loadParams)

        val verifyButton = Button(this).apply {
            text = "VERIFY"
            textSize = 18f
            gravity = Gravity.CENTER
            setOnClickListener { onVerify() }
        }
        root.addView(verifyButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(TextView(this).apply { text = "Log" })
        logView = TextView(this).apply {
            textSize = 13f
            setTextIsSelectable(true)
        }
        root.addView(logView)

        scrollView = ScrollView(this).apply { addView(root) }
        setContentView(scrollView)
    }

    // ---------- Log ----------

    private fun log(msg: String) {
        runOnUiThread {
            logView.append(msg + "\n")
            scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
        }
    }

    // ---------- Root helpers ----------

    /** Runs one command as root, returns (exitCode, combined output). */
    private fun runSu(cmd: String): Pair<Int, String> {
        return try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            val out = p.inputStream.bufferedReader().readText() +
                p.errorStream.bufferedReader().readText()
            val code = p.waitFor()
            Pair(code, out)
        } catch (e: Exception) {
            Pair(-1, e.toString())
        }
    }

    private fun checkRoot() {
        Thread {
            val (code, out) = runSu("id")
            runOnUiThread {
                rootStatus.text = if (code == 0 && out.contains("uid=0")) {
                    "Root: OK"
                } else {
                    "Root: not available"
                }
            }
        }.start()
    }

    // ---------- File picker ----------

    private fun pickSo() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQ_PICK_SO)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_SO && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            pickedUri = uri
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                // Not fatal — the Uri is still readable for this session.
            }
            pickedLabel.text = "Picked: " + queryName(uri)
        }
    }

    private fun queryName(uri: Uri): String {
        try {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && idx >= 0) {
                    return c.getString(idx) ?: uri.lastPathSegment ?: "unknown"
                }
            }
        } catch (e: Exception) {
        }
        return uri.lastPathSegment ?: "unknown"
    }

    // ---------- Load ----------

    private fun onLoad() {
        loadButton.isEnabled = false
        Thread {
            try {
                doLoad()
            } finally {
                runOnUiThread { loadButton.isEnabled = true }
            }
        }.start()
    }

    private fun doLoad() {
        val pkg = packageEdit.text.toString().trim()
        if (!pkg.matches(Regex("[A-Za-z0-9._]+"))) {
            log("Bad package name: $pkg")
            return
        }
        log("== RootLibLoader ==")

        // 1. Get the .so into our cache dir.
        val cacheSo = File(cacheDir, "libmod.so")
        val uri = pickedUri
        val pathText = pathEdit.text.toString().trim()
        when {
            uri != null -> {
                try {
                    contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(cacheSo).use { output -> input.copyTo(output) }
                    } ?: run { log("Could not read picked file"); return }
                } catch (e: Exception) {
                    log("Could not read picked file: $e")
                    return
                }
            }
            pathText.isNotEmpty() -> {
                val f = File(pathText)
                if (!f.exists()) {
                    log("No file at $pathText")
                    return
                }
                f.copyTo(cacheSo, overwrite = true)
            }
            else -> {
                log("Pick a .so first")
                return
            }
        }
        log("Got .so (${cacheSo.length()} bytes)")

        // 2. Copy .so + load-lib.js + frida-inject to /data/local/tmp as root.
        val cacheJs = File(cacheDir, "load-lib.js")
        try {
            assets.open("load-lib.js").use { input ->
                FileOutputStream(cacheJs).use { output -> input.copyTo(output) }
            }
        } catch (e: Exception) {
            log("Missing load-lib.js in app assets: $e")
            return
        }
        val cacheInject = File(cacheDir, "frida-inject")
        try {
            assets.open("frida-inject").use { input ->
                FileOutputStream(cacheInject).use { output -> input.copyTo(output) }
            }
        } catch (e: Exception) {
            log("Missing frida-inject in app assets: $e")
            return
        }
        val (cpCode, cpOut) = runSu(
            "cp '${cacheSo.absolutePath}' $TMP/libmod.so && " +
                "cp '${cacheJs.absolutePath}' $TMP/load-lib.js && " +
                "cp '${cacheInject.absolutePath}' $TMP/frida-inject && " +
                "chmod 644 $TMP/libmod.so $TMP/load-lib.js && " +
                "chmod 755 $TMP/frida-inject && echo COPIED"
        )
        if (cpCode != 0 || !cpOut.contains("COPIED")) {
            log("Copy to $TMP failed: $cpOut")
            return
        }
        log("Files in $TMP")

        // 3. Find the game PID. Game must already be running.
        val (pidCode, pidOut) = runSu("pidof $pkg")
        val pid = pidOut.trim().split("\\s+".toRegex()).firstOrNull().orEmpty()
        if (pidCode != 0 || pid.isEmpty() || !pid.all { it.isDigit() }) {
            log("Game isn't running — launch $pkg first, then LOAD")
            return
        }
        log("Game PID: $pid")

        // 4. Inject, detached — frida-inject stays attached in the
        // background; its output goes to inject.log (stderr merged in,
        // so nothing can deadlock waiting on a stream).
        log("Injecting...")
        runSu("nohup $TMP/frida-inject -p $pid -s $TMP/load-lib.js > $TMP/inject.log 2>&1 &")
        Thread.sleep(4000)
        val (_, injectLog) = runSu("cat $TMP/inject.log")
        if (injectLog.isNotBlank()) {
            log(injectLog.trim())
        } else {
            log("(no output from frida-inject yet)")
        }

        // 5. Verify — one verdict line.
        doVerify()
    }

    // ---------- Verify ----------

    private fun onVerify() {
        Thread { doVerify() }.start()
    }

    /** Checks whether the mod is actually live in the game, prints one verdict. */
    private fun doVerify() {
        val pkg = packageEdit.text.toString().trim()
        if (!pkg.matches(Regex("[A-Za-z0-9._]+"))) {
            log("Bad package name: $pkg")
            return
        }
        val (pidCode, pidOut) = runSu("pidof $pkg")
        val pid = pidOut.trim().split("\\s+".toRegex()).firstOrNull().orEmpty()
        if (pidCode != 0 || pid.isEmpty() || !pid.all { it.isDigit() }) {
            log("VERDICT: Game isn't running — launch $pkg first")
            return
        }
        // a. Is the .so mapped into the game process?
        val (_, mapsOut) = runSu("grep -c libmod.so /proc/$pid/maps")
        val count = mapsOut.trim().toIntOrNull() ?: 0
        if (count == 0) {
            log("VERDICT: NOT LIVE — the .so is not inside the game, the load failed")
            return
        }
        // b. Did the mod's hooks fire? Mods log to logcat; the loader
        // script's own output is in inject.log.
        val (_, logOut) = runSu("logcat -d -s TimescaleMod VANTA_SPEED | tail -10")
        if (logOut.isNotBlank()) log(logOut.trim())
        val (_, injectOut) = runSu("cat $TMP/inject.log")
        val combined = logOut + "\n" + injectOut
        val live = combined.contains("both hooks installed") ||
            combined.contains("hooked Time.set_timeScale") ||
            combined.contains("OK loaded")
        if (live) {
            log("VERDICT: MOD LIVE")
        } else {
            log("VERDICT: LOADED BUT NOT RUNNING — the .so is in the game but its hooks never fired. Wait 30s and tap VERIFY again")
        }
    }
}

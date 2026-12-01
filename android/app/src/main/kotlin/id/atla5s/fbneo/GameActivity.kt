package id.atla5s.fbneo

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.os.Process
import android.view.Gravity
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import java.io.File

class GameActivity : Activity(), SurfaceHolder.Callback {
    private lateinit var store: Store
    private lateinit var rom: File
    private lateinit var root: FrameLayout
    private lateinit var screen: SurfaceView
    private lateinit var controls: TouchControls
    private lateinit var menu: ScrollView
    private lateinit var editBar: LinearLayout
    private var emulation: EmuThread? = null
    private var aspect = 4f / 3f
    private var started = false
    private var inForeground = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        val path = intent.getStringExtra(ROM) ?: return finish()
        rom = File(path)
        store.createFolders()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        requestedOrientation = store.requestedOrientation()
        Skins.current = Skins.all.getOrNull(store.uiSkin)

        screen = SurfaceView(this)
        screen.holder.addCallback(this)
        controls = TouchControls(this, store, Native::setInput, ::openMenu)
        menu = buildMenu()
        editBar = buildEditBar()
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(screen, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            addView(controls, FrameLayout.LayoutParams(-1, -1))
            addView(editBar, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            addView(menu, FrameLayout.LayoutParams(dp(320), -1, Gravity.END))
            addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (r - l != or - ol || b - t != ob - ot) post {
                    fitScreen()
                    editBar.translationX = 0f
                    editBar.translationY = 0f
                }
            }
        }
        setContentView(root)

        // debug builds may load the fake core, for the emulator test
        val name = (if (BuildConfig.DEBUG) intent.getStringExtra("core") else null) ?: "fbneo_libretro_android"
        emulation = EmuThread(
            File(applicationInfo.nativeLibraryDir, "lib$name.so").path, rom.path,
            store.system.path, store.saves.path, store.coreOptions(),
            onStarted = {
                runOnUiThread {
                    started = true
                    // emulator test hook (debug builds only)
                    if (BuildConfig.DEBUG && intent.getBooleanExtra("edit", false)) editControls(true)
                }
            },
            onAspect = { value -> runOnUiThread { aspect = value; fitScreen() } },
            onError = { message -> runOnUiThread { fail(message) } },
        ).also { it.start() }
    }

    /** Largest rectangle with the game's aspect ratio, or the whole screen. */
    private fun fitScreen() {
        val width = root.width
        val height = root.height
        if (width == 0 || height == 0) return
        val portrait = height > width
        // upright phone: picture at the top, buttons below it
        val room = if (portrait) height * 62 / 100 else height
        var w = width
        var h = room
        if (!store.stretch) {
            if (width > room * aspect) w = (room * aspect).toInt() else h = (width / aspect).toInt()
        }
        screen.layoutParams = FrameLayout.LayoutParams(w, h,
            if (portrait) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.CENTER)
    }

    private fun buildMenu(): ScrollView {
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(14))
        }
        fun add(text: String, action: () -> Unit) = list.addView(pill(text, onClick = action),
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        fun pair(first: String, firstAction: () -> Unit, second: String, secondAction: () -> Unit) =
            list.addView(LinearLayout(this).apply {
                addView(pill(first, onClick = firstAction), LinearLayout.LayoutParams(0, -2, 1f))
                addView(pill(second, onClick = secondAction),
                    LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        list.addView(label("Menu", 20f, bold = true).apply { setPadding(0, 0, 0, dp(10)) })
        pair("Lanjutkan", { closeMenu() }, "Atur tombol", { editControls(true) })
        for (slot in 1..3) pair("Simpan $slot", { save(slot) }, "Muat $slot", { restore(slot) })
        pair("Frameskip", {
            store.frameskip = (store.frameskip + 1) % 4
            val value = store.frameskip.toString()
            emulation?.post { Native.setOption("fbneo-fixed-frameskip", value) }
            toast("Frameskip: $value")
        }, "Layar", {
            store.stretch = !store.stretch
            fitScreen()
        })
        add("Ganti skin tombol") {
            store.padSkin = PadSkin.values()[(store.padSkin.ordinal + 1) % PadSkin.values().size]
            controls.invalidate()
            toast("Skin tombol: ${store.padSkin.title}")
        }
        pair("Reset", {
            emulation?.post { Native.reset() }
            closeMenu()
        }, "Keluar", { finish() })
        return ScrollView(this).apply {
            setBackgroundColor(Color.argb(235, 14, 17, 30))
            addView(list)
            visibility = View.GONE
        }
    }

    private fun buildEditBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = rounded(Color.argb(225, 14, 17, 30), dp(16).toFloat())
            visibility = View.GONE
        }
        bar.addView(label("Geser tombol. Ketuk untuk memilih.\nTanpa pilihan, ukuran semua ikut berubah.\nPanel ini juga bisa digeser.", 12f)
            .apply { gravity = Gravity.CENTER })
        val row = LinearLayout(this).apply { setPadding(0, dp(8), 0, 0) }
        fun add(text: String, action: () -> Unit) = row.addView(pill(text, onClick = action).apply {
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(4); marginEnd = dp(4) })
        add("−") { controls.resizeSelected(-0.1f) }
        add("+") { controls.resizeSelected(0.1f) }
        add("Awal") { controls.resetLayout() }
        add("Selesai") { editControls(false) }
        bar.addView(row)
        makeDraggable(bar)  // so it never hides the spot where a button should go
        return bar
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeDraggable(view: View) {
        var startX = 0f
        var startY = 0f
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX - v.translationX
                    startY = event.rawY - v.translationY
                }
                MotionEvent.ACTION_MOVE -> {
                    // the panel starts centred: keep all of it on screen
                    val maxX = maxOf(0f, (root.width - v.width) / 2f)
                    val maxY = maxOf(0f, (root.height - v.height) / 2f)
                    v.translationX = (event.rawX - startX).coerceIn(-maxX, maxX)
                    v.translationY = (event.rawY - startY).coerceIn(-maxY, maxY)
                }
            }
            true
        }
    }

    private fun editControls(on: Boolean) {
        menu.visibility = View.GONE
        controls.editing = on
        editBar.visibility = if (on) View.VISIBLE else View.GONE
        // the game stays frozen while buttons are being arranged
        emulation?.paused = on || !inForeground
        hideSystemBars()
    }

    private fun save(slot: Int) {
        if (!started) return
        val path = store.stateFile(rom, slot).path
        emulation?.post {
            val ok = Native.saveState(path)
            runOnUiThread { toast(if (ok) "Tersimpan di slot $slot" else "Gagal menyimpan") }
        }
    }

    private fun restore(slot: Int) {
        val file = store.stateFile(rom, slot)
        if (!started || !file.isFile) return toast("Slot $slot masih kosong")
        emulation?.post {
            val ok = Native.loadState(file.path)
            runOnUiThread { if (ok) closeMenu() else toast("Gagal memuat slot $slot") }
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun openMenu() {
        controls.release()
        menu.visibility = View.VISIBLE
        menu.requestFocus()
        emulation?.paused = true
    }

    private fun closeMenu() {
        menu.visibility = View.GONE
        emulation?.paused = !inForeground
        hideSystemBars()
    }

    private fun fail(message: String) {
        if (isFinishing) return
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Tidak bisa memainkan ${rom.name}")
            .setMessage(message)
            .setPositiveButton("Kembali") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            controls.editing -> editControls(false)
            menu.visibility == View.VISIBLE -> closeMenu()
            else -> openMenu()
        }
    }

    override fun onResume() {
        super.onResume()
        inForeground = true
        hideSystemBars()
        if (::menu.isInitialized) emulation?.paused = menu.visibility == View.VISIBLE || controls.editing
    }

    override fun onStop() {
        if (::controls.isInitialized && controls.editing) editControls(false)  // saves the layout
        super.onStop()
    }

    override fun onPause() {
        inForeground = false
        emulation?.paused = true
        if (::controls.isInitialized) controls.release()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        Native.setSurface(holder.surface)
        emulation?.requestRedraw()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) = Native.setSurface(null)

    override fun onDestroy() {
        super.onDestroy()
        val thread = emulation ?: return
        thread.shutdown()
        thread.join(3000)  // unloading lets the core write its save data
        if (isFinishing) Process.killProcess(Process.myPid())
    }

    companion object {
        const val ROM = "rom"
    }
}

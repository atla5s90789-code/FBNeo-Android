package id.atla5s.fbneo

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.Process
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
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
    private lateinit var timeline: Timeline
    private lateinit var memory: MemoryPanel
    private lateinit var speedButton: TextView
    private lateinit var vibrateButton: TextView
    private lateinit var frameskipButton: TextView
    private lateinit var cpuButton: TextView
    private lateinit var artBack: ImageView
    private lateinit var artFront: ImageView
    private var artwork: Artwork.Loaded? = null
    private var emulation: EmuThread? = null
    private var aspect = 4f / 3f
    private var started = false
    private var inForeground = false
    private var dialogs = 0
    private var loadingTimeline = false
    /** True once it is safe to overwrite the automatic save. */
    private var autoSaveAllowed = false

    private var touchMask = 0
    private var keyMask = 0
    private var axisMask = 0
    private var fastHeld = false
    private var chosenSpeed = 1
    private var triggers = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        val path = intent.getStringExtra(ROM) ?: return finish()
        rom = File(path)
        store.createFolders()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // keeps the CPU from slowing down when the phone warms up (where the phone supports it)
        if (android.os.Build.VERSION.SDK_INT >= 24) try { window.setSustainedPerformanceMode(true) } catch (e: Exception) { }
        requestedOrientation = store.requestedOrientation()
        Skins.current = Skins.all.getOrNull(store.uiSkin)

        screen = SurfaceView(this)
        screen.holder.addCallback(this)
        controls = TouchControls(this, store, { touchMask = it; sendInput() }, ::openMenu, ::openTimeline)
        timeline = Timeline(this, ::finishTimeline)
        memory = MemoryPanel(this, store.cheatFile(rom), { emulation }, ::overlayClosed, ::showDialog)
        menu = buildMenu()
        editBar = buildEditBar()
        artBack = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.GONE }
        artFront = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; visibility = View.GONE }
        root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(artBack, FrameLayout.LayoutParams(-1, -1))
            addView(screen, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            addView(artFront, FrameLayout.LayoutParams(-1, -1))
            addView(controls, FrameLayout.LayoutParams(-1, -1))
            addView(timeline.shade, FrameLayout.LayoutParams(-1, -1))
            addView(timeline.preview, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            addView(timeline.panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            addView(editBar, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            addView(menu, FrameLayout.LayoutParams(dp(320), -1, Gravity.END))
            addView(memory.view, FrameLayout.LayoutParams(-1, -1, Gravity.START))
            addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
                if (r - l != or - ol || b - t != ob - ot) post {
                    applyArtwork()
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
            store.system.path, store.saves.path, store.coreOptions() + store.gameOptions(rom), store.rewind,
            store.smoothSound, Store.soundBuffers[store.soundBuffer].second, Store.frameDelays[store.frameDelay],
            onStarted = { runOnUiThread { gameStarted() } },
            onAspect = { value -> runOnUiThread { aspect = value; fitScreen() } },
            onError = { message, log -> runOnUiThread { fail(message, log) } },
        ).also { it.start() }
    }

    private fun gameStarted() {
        started = true
        val auto = store.autoStateFile(rom)
        if (store.autoResume && auto.isFile && !isFinishing) askResume(auto) else autoSaveAllowed = true
        // emulator test hook (debug builds only)
        if (BuildConfig.DEBUG) when (intent.getStringExtra("show")) {
            "edit" -> editControls(true)
            "menu" -> openMenu()
            "memory" -> memory.open()
        }
        updatePause()
    }

    /** The game runs only when nothing is covering it. */
    private fun updatePause() {
        emulation?.paused = !inForeground || dialogs > 0 || loadingTimeline || timeline.isOpen ||
            memory.isOpen || menu.visibility == View.VISIBLE || controls.editing
    }

    private fun showDialog(dialog: AlertDialog) {
        if (isFinishing) return
        dialogs++
        dialog.setOnDismissListener {
            dialogs--
            overlayClosed()
        }
        updatePause()
        dialog.show()
    }

    private fun overlayClosed() {
        updatePause()
        hideSystemBars()
    }

    private fun dialog() = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)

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
        var gravity = if (portrait) Gravity.TOP or Gravity.CENTER_HORIZONTAL else Gravity.CENTER
        var gameParams = FrameLayout.LayoutParams(w, h, gravity)
        if (store.showArtwork && artwork != null) {
            val hole = artwork?.hole
            val picture = artwork?.picture
            if (hole != null && picture != null) {
                // a frame: the game goes into its opening
                // upright phone: as wide as the screen and at the top, so the buttons stay clear of the game
                val scale = if (portrait) width / picture.width.toFloat()
                    else minOf(width / picture.width.toFloat(), height / picture.height.toFloat())
                val offsetX = (width - picture.width * scale) / 2
                val offsetY = if (portrait) 0f else (height - picture.height * scale) / 2
                if (portrait) {
                    artFront.scaleType = ImageView.ScaleType.MATRIX
                    artFront.imageMatrix = android.graphics.Matrix().apply { postScale(scale, scale) }
                } else {
                    artFront.scaleType = ImageView.ScaleType.FIT_CENTER
                }
                val left = offsetX + hole.left * picture.width * scale
                val top = offsetY + hole.top * picture.height * scale
                val openW = (hole.right - hole.left) * picture.width * scale
                val openH = (hole.bottom - hole.top) * picture.height * scale
                var gw = openW
                var gh = openH
                if (!store.stretch) {
                    if (openW > openH * aspect) gw = openH * aspect else gh = openW / aspect
                }
                gravity = Gravity.TOP or Gravity.START
                gameParams = FrameLayout.LayoutParams(gw.toInt().coerceAtLeast(1), gh.toInt().coerceAtLeast(1), gravity).apply {
                    leftMargin = (left + (openW - gw) / 2).toInt()
                    topMargin = (top + (openH - gh) / 2).toInt()
                }
                w = gameParams.width
                h = gameParams.height
            }
        }
        screen.layoutParams = gameParams
        // the rewind preview covers the game picture; in landscape it makes room for the strip
        timeline.preview.layoutParams = if (portrait || artwork?.hole != null) FrameLayout.LayoutParams(w, h, gravity).apply {
            leftMargin = gameParams.leftMargin
            topMargin = gameParams.topMargin
        } else {
            val small = (height - dp(180)).coerceAtLeast(height / 3)
            FrameLayout.LayoutParams((small * aspect).toInt().coerceAtMost(width), small,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        }
        // on the left in landscape: the navigation bar that comes with the keyboard is on the right
        memory.view.layoutParams = FrameLayout.LayoutParams(if (portrait) -1 else dp(400).coerceAtMost(width), -1, Gravity.START)
    }

    // ---- artwork ----

    private var converting = false

    /** A MAME pack (zip) in the artwork folder is converted once, in the background. */
    private fun convertPackIfNeeded(): Boolean {
        if (converting || !store.showArtwork) return converting
        val name = rom.nameWithoutExtension
        val pack = Artwork.packFor(store.artwork, name) ?: return false
        if (!Artwork.needsImport(store.artwork, name, pack)) return false
        converting = true
        toast("Menyiapkan artwork…")
        Thread {
            val problem = try {
                pack.inputStream().use { Artwork.importPack(it, store.artwork, name) }
            } catch (e: Exception) {
                "Paket artwork rusak"
            } catch (e: OutOfMemoryError) {
                "Memori tidak cukup untuk artwork ini"
            }
            runOnUiThread {
                converting = false
                if (problem != null) {
                    // do not try again at every layout change
                    try { pack.setLastModified(0) } catch (e: SecurityException) { }
                    File(store.artwork, "$name.png").let { if (!it.isFile) try { it.createNewFile() } catch (e: java.io.IOException) { } }
                    toast(problem)
                } else if (!isFinishing) {
                    applyArtwork()
                    fitScreen()
                }
            }
        }.start()
        return true
    }

    /** Picks the picture for the current orientation and applies it. Cheap when nothing changed. */
    private fun applyArtwork() {
        if (convertPackIfNeeded()) return
        val portrait = root.height > root.width
        val file = if (store.showArtwork)
            Artwork.candidates(store.artwork, rom.nameWithoutExtension, portrait).firstOrNull { it.isFile } else null
        val key = file?.let { "${it.path}:${it.lastModified()}" }
        if (key != artwork?.key) {
            artwork = file?.let { Artwork.load(it) }
        }
        val current = artwork
        artBack.visibility = View.GONE
        artFront.visibility = View.GONE
        if (current != null) {
            val view = if (current.hole != null) artFront else artBack
            view.setImageBitmap(current.picture)
            view.visibility = View.VISIBLE
        }
    }

    private fun artworkMenu() {
        val portrait = root.height > root.width
        val here = if (portrait) "potret" else "lanskap"
        val actions = arrayOf(
            "Pilih gambar untuk game ini ($here)",
            "Pilih gambar untuk semua game ($here)",
            "Hapus gambar game ini ($here)",
            "Artwork: " + if (store.showArtwork) "aktif (ketuk untuk mematikan)" else "mati (ketuk untuk menyalakan)",
            "Impor paket artwork MAME (.zip) untuk game ini",
            "Cara membuat gambar bingkai",
        )
        showDialog(dialog().setTitle("Artwork")
            .setItems(actions) { _, i ->
                when (i) {
                    0 -> pickArtwork(false)
                    1 -> pickArtwork(true)
                    2 -> {
                        val gone = Artwork.target(store.artwork, rom.nameWithoutExtension, portrait).delete()
                        applyArtwork(); fitScreen()
                        toast(if (gone) "Gambar game ini dihapus" else "Tidak ada gambar khusus untuk game ini")
                    }
                    3 -> {
                        store.showArtwork = !store.showArtwork
                        applyArtwork(); fitScreen()
                    }
                    4 -> pickPack()
                    5 -> showDialog(dialog().setTitle("Gambar bingkai")
                        .setMessage("Gambar dengan bagian tengah TRANSPARAN (PNG) dianggap bingkai: game ditaruh di dalam lubangnya.\n\n" +
                            "Gambar biasa (tanpa lubang) menjadi latar di belakang game.\n\n" +
                            "Bisa juga taruh file langsung di folder Fbneo/artwork:\n" +
                            "namagame.png, namagame_potret.png, default.png, default_potret.png\n\n" +
                            "Paket artwork MAME (zip dengan default.lay) cukup ditaruh di folder itu dengan nama game, " +
                            "misalnya sengoku3.zip. Aplikasi menyusunnya sendiri untuk layar tegak dan mendatar.")
                        .setPositiveButton("Mengerti", null).create())
                }
            }
            .setNegativeButton("Tutup", null)
            .create())
    }

    private var pickForAll = false

    private fun pickPack() {
        val intent = android.content.Intent(android.content.Intent.ACTION_GET_CONTENT).setType("*/*")
        try {
            startActivityForResult(intent, PICK_PACK)
        } catch (e: android.content.ActivityNotFoundException) {
            toast("Tidak ada aplikasi pemilih file")
        }
    }

    private fun importPack(uri: android.net.Uri) {
        val name = rom.nameWithoutExtension
        toast("Menyiapkan artwork…")
        Thread {
            val problem = try {
                contentResolver.openInputStream(uri)?.use { Artwork.importPack(it, store.artwork, name) }
                    ?: "File tidak bisa dibuka"
            } catch (e: Exception) {
                "Paket artwork rusak"
            } catch (e: OutOfMemoryError) {
                "Memori tidak cukup untuk artwork ini"
            }
            runOnUiThread {
                if (problem != null) toast(problem)
                else if (!isFinishing) {
                    store.showArtwork = true
                    applyArtwork()
                    fitScreen()
                    toast("Artwork terpasang")
                }
            }
        }.start()
    }

    private fun pickArtwork(forAll: Boolean) {
        pickForAll = forAll
        val intent = android.content.Intent(android.content.Intent.ACTION_GET_CONTENT).setType("image/*")
        try {
            startActivityForResult(intent, PICK_ARTWORK)
        } catch (e: android.content.ActivityNotFoundException) {
            toast("Tidak ada aplikasi galeri")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: android.content.Intent?) {
        super.onActivityResult(request, result, data)
        val uri = data?.data
        if (request == PICK_PACK && result == RESULT_OK && uri != null) return importPack(uri)
        if (request != PICK_ARTWORK || result != RESULT_OK || uri == null) return
        try {
            val portrait = root.height > root.width
            val picture = contentResolver.openInputStream(uri)?.use { input ->
                val bytes = input.readBytes()
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1920) sample *= 2
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                    android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            }
            if (picture == null) return toast("Gambar tidak bisa dibaca")
            store.artwork.mkdirs()
            val target = Artwork.target(store.artwork, if (pickForAll) null else rom.nameWithoutExtension, portrait)
            target.outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            store.showArtwork = true
            applyArtwork(); fitScreen()
            toast(if (Artwork.findHole(picture.width, picture.height) { x, y -> picture.getPixel(x, y) ushr 24 } != null &&
                picture.hasAlpha()) "Dipakai sebagai bingkai" else "Dipakai sebagai latar")
        } catch (e: java.io.IOException) {
            toast("Gambar tidak bisa disimpan")
        } catch (e: SecurityException) {
            toast("Gambar tidak bisa dibuka")
        }
    }

    // ---- menu ----

    private fun buildMenu(): ScrollView {
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(10))
        }
        fun button(text: String, action: () -> Unit) = pill(text, onClick = action).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(9), dp(8), dp(9))
        }
        fun pair(first: TextView, second: TextView) = list.addView(LinearLayout(this).apply {
            addView(first, LinearLayout.LayoutParams(0, -2, 1f))
            addView(second, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(8) })
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })

        list.addView(label("Menu", 18f, bold = true).apply { setPadding(0, 0, 0, dp(8)) })
        pair(button("Lanjutkan") { closeMenu() }, button("Atur tombol") { editControls(true) })
        pair(button("Simpan") { chooseSave() }, button("Muat") { chooseLoad() })
        speedButton = button("") {
            chosenSpeed = chosenSpeed % 3 + 1
            applySpeed()
            updateMenuTexts()
        }
        pair(button("⏪ Rewind") { openTimeline() }, speedButton)
        pair(button("Cari memori") {
            menu.visibility = View.GONE
            if (started) memory.open()
            updatePause()
        }, button("Cheat") { memory.showCheats() })
        val vibration = Vibration(this)
        vibrateButton = button("") {
            store.vibrateStrength = (store.vibrateStrength + 1) % Vibration.names.size
            vibration.tap(store.vibrateStrength)
            updateMenuTexts()
        }
        pair(vibrateButton, button("Layar") {
            store.stretch = !store.stretch
            fitScreen()
        })
        frameskipButton = button("") {
            store.frameskip = (store.frameskip + 1) % (Store.MAX_FRAMESKIP + 1)
            val options = Store.frameskipOptions(store.frameskip)
            emulation?.post { options.forEach { (k, v) -> Native.setOption(k, v) } }
            updateMenuTexts()
        }
        cpuButton = button("") {
            val key = "fbneo-cpu-speed-adjust"
            val now = store.gameOptions(rom)[key] ?: "100%"
            val next = Store.cpuSpeeds[(Store.cpuSpeeds.indexOf(now) + 1) % Store.cpuSpeeds.size]
            store.setGameOption(rom, key, next)
            emulation?.post { Native.setOption(key, next) }
            updateMenuTexts()
            toast("Kecepatan CPU $next: lebih ringan, tapi game bisa terasa lebih pelan di dalam")
        }
        pair(frameskipButton, cpuButton)
        pair(button("Skin tombol") {
            store.padSkin = PadSkin.values()[(store.padSkin.ordinal + 1) % PadSkin.values().size]
            controls.invalidate()
            toast("Skin tombol: ${store.padSkin.title}")
        }, button("Label A/1") {
            store.buttonLetters = !store.buttonLetters
            controls.invalidate()
        })
        pair(button("Artwork") { menu.visibility = View.GONE; artworkMenu(); updatePause() },
            button("Pengaturan game") { gameSettings() })
        pair(button("Reset") {
            emulation?.post { Native.reset() }
            closeMenu()
        }, button("Keluar") { finish() })
        return ScrollView(this).apply {
            setBackgroundColor(Color.argb(235, 14, 17, 30))
            isClickable = true
            addView(list)
            visibility = View.GONE
        }
    }

    private fun updateMenuTexts() {
        speedButton.text = "Percepat: ${chosenSpeed}x"
        vibrateButton.text = "Getar: ${Vibration.names[store.vibrateStrength]}"
        frameskipButton.text = "Frameskip: ${Store.frameskipName(store.frameskip)}"
        cpuButton.text = "CPU: ${store.gameOptions(rom)["fbneo-cpu-speed-adjust"] ?: "100%"}"
    }

    private fun openMenu() {
        if (timeline.isOpen || memory.isOpen) return
        controls.release()
        releasePad()
        updateMenuTexts()
        menu.visibility = View.VISIBLE
        menu.requestFocus()
        updatePause()
    }

    private fun closeMenu() {
        menu.visibility = View.GONE
        overlayClosed()
    }

    // ---- the game's own settings (DIP switches, region, difficulty, Neo Geo mode ...) ----

    /** Options handled elsewhere in the app. */
    private val ownOptions = setOf("fbneo-fixed-frameskip", "fbneo-frameskip-type", "fbneo-frameskip-manual-threshold", "fbneo-sample-interpolation", "fbneo-fm-interpolation")

    private fun gameSettings() {
        val thread = emulation
        if (!started || thread == null) return
        thread.post {
            val flat = Native.options()
            runOnUiThread {
                val shown = (flat.indices step 4).map { flat.slice(it..it + 3) }.filter { it[0] !in ownOptions }
                if (shown.isEmpty()) return@runOnUiThread toast("Core tidak punya pengaturan untuk game ini")
                showOptions(shown)
            }
        }
    }

    private fun showOptions(shown: List<List<String>>) {
        val items = shown.map { "${it[1].removePrefix("[Dipswitch] ")}: ${it[3]}" }.toTypedArray()
        showDialog(dialog().setTitle("Pengaturan game")
            .setItems(items) { _, i -> chooseOption(shown, i) }
            .setNeutralButton("Reset game") { _, _ ->
                emulation?.post { Native.reset() }
                closeMenu()
            }
            .setNegativeButton("Tutup", null)
            .create())
    }

    private fun chooseOption(shown: List<List<String>>, i: Int) {
        val (key, name, values, current) = shown[i]
        val choices = values.split('|')
        showDialog(dialog().setTitle(name.removePrefix("[Dipswitch] "))
            .setSingleChoiceItems(choices.toTypedArray(), choices.indexOf(current)) { d, which ->
                val value = choices[which]
                store.setGameOption(rom, key, value)
                emulation?.post { Native.setOption(key, value) }
                d.dismiss()
                toast("Beberapa pilihan baru berlaku setelah Reset game")
                gameSettings()
            }
            .setNegativeButton("Batal", null)
            .create())
    }

    // ---- saves ----

    private fun slots() = (1..SaveSlots.COUNT).map { "Slot $it" to store.stateFile(rom, it) }

    /** Saves the state together with a picture of this moment. */
    private fun write(state: File, done: ((Boolean) -> Unit)? = null) {
        emulation?.post {
            val ok = Native.saveState(state.path)
            if (ok) try {
                Pictures.saveCurrent(SaveSlots.pictureOf(state))
            } catch (e: java.io.IOException) {
                SaveSlots.pictureOf(state).delete()
            }
            if (done != null) runOnUiThread { done(ok) }
        }
    }

    private fun chooseSave() {
        if (!started) return
        showDialog(SaveSlots.show(this, "Simpan ke slot", slots()) { name, file ->
            fun save() = write(file) { ok -> toast(if (ok) "Tersimpan di $name" else "Gagal menyimpan") }
            if (!file.isFile) save() else showDialog(dialog().setTitle("Timpa $name?")
                .setMessage("Simpanan ${SaveSlots.time(file)} akan diganti.")
                .setPositiveButton("Timpa") { _, _ -> save() }
                .setNegativeButton("Batal", null)
                .create())
        })
    }

    private fun chooseLoad() {
        if (!started) return
        val auto = store.autoStateFile(rom)
        val all = if (auto.isFile) listOf("Otomatis" to auto) + slots() else slots()
        showDialog(SaveSlots.show(this, "Muat dari slot", all) { name, file ->
            if (file.isFile) load(file) else toast("$name masih kosong")
        })
    }

    private fun load(file: File) {
        emulation?.post {
            val ok = Native.loadState(file.path)
            runOnUiThread { if (ok) closeMenu() else toast("Gagal memuat simpanan ini") }
        }
    }

    private fun askResume(auto: File) {
        val picture = ImageView(this).apply {
            setImageBitmap(BitmapFactory.decodeFile(SaveSlots.pictureOf(auto).path))
            adjustViewBounds = true
            maxHeight = dp(170)
            setPadding(0, dp(8), 0, 0)
        }
        val question = dialog()
            .setTitle("Lanjutkan permainan terakhir?")
            .setMessage(SaveSlots.time(auto))
            .setView(picture)
            .setPositiveButton("Lanjutkan") { _, _ ->
                load(auto)
                autoSaveAllowed = true
            }
            .setNegativeButton("Mulai baru") { _, _ ->
                emulation?.post { Native.reset() }
                autoSaveAllowed = true
            }
            .setCancelable(false)
            .create()
        showDialog(question)
    }

    // ---- rewind ----

    private fun openTimeline() {
        if (!started || loadingTimeline || timeline.isOpen) return
        if (!store.rewind) return toast("Rewind dimatikan di Pengaturan")
        menu.visibility = View.GONE
        controls.release()
        releasePad()
        loadingTimeline = true
        updatePause()
        val thread = emulation ?: return
        thread.post {
            Native.markNow()
            val tooBig = Native.rewindTooBig()
            val moments = (0 until Native.timelineSize()).mapNotNull { i ->
                val info = Native.timelineInfo(i) ?: return@mapNotNull null
                val pixels = Native.timelinePixels(i) ?: return@mapNotNull null
                val picture = Pictures.bitmap(info[0], info[1], pixels) ?: return@mapNotNull null
                Timeline.Moment(picture, (info[2] / thread.framesPerSecond).toFloat())
            }
            runOnUiThread {
                loadingTimeline = false
                if (moments.size < 2 || isFinishing) {
                    toast(if (tooBig) "Rewind dimatikan untuk game ini: datanya terlalu besar dan bikin game lambat"
                        else "Belum ada rekaman. Main dulu sebentar.")
                    overlayClosed()
                } else {
                    timeline.open(moments)
                    controls.visibility = View.INVISIBLE
                    updatePause()
                }
            }
        }
    }

    private fun finishTimeline(chosen: Int?) {
        controls.visibility = View.VISIBLE
        if (chosen != null) emulation?.post { Native.rewindTo(chosen) }
        overlayClosed()
    }

    // ---- button editor ----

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
        overlayClosed()
    }

    // ---- input from touch and from a physical controller ----

    private fun sendInput() = Native.setInput(touchMask or keyMask or axisMask)

    private fun releasePad() {
        keyMask = 0
        axisMask = 0
        fastHeld = false
        triggers = 0
        applySpeed()
        sendInput()
    }

    private fun applySpeed() {
        emulation?.speed = if (fastHeld) 3 else chosenSpeed
    }

    private fun covered() = menu.visibility == View.VISIBLE || memory.isOpen || timeline.isOpen || controls.editing

    private fun fromController(source: Int) =
        source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (BuildConfig.DEBUG) android.util.Log.d("FbneoInput", "key ${event.keyCode} action ${event.action} " +
            "menu ${menu.visibility == View.VISIBLE} memory ${memory.isOpen} timeline ${timeline.isOpen} " +
            "loading $loadingTimeline dialogs $dialogs")
        val mapped = Gamepad.map(event.keyCode)
        // BUTTON_* codes only come from game controllers, whatever source they report; arrows must
        // come from one. While a panel is open the controller moves between its buttons as usual.
        val ours = KeyEvent.isGamepadButton(event.keyCode) || fromController(event.source)
        if (mapped == null || !ours || covered()) return super.dispatchKeyEvent(event)
        val down = event.action == KeyEvent.ACTION_DOWN
        controls.hiddenForGamepad = true
        when (mapped) {
            Gamepad.MENU -> if (down && event.repeatCount == 0) openMenu()
            Gamepad.REWIND -> if (down && event.repeatCount == 0) openTimeline()
            Gamepad.FAST -> {
                fastHeld = down
                applySpeed()
            }
            else -> {
                keyMask = if (down) keyMask or (1 shl mapped) else keyMask and (1 shl mapped).inv()
                sendInput()
            }
        }
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK || covered()) {
            return super.dispatchGenericMotionEvent(event)
        }
        axisMask = Gamepad.directions(
            event.getAxisValue(MotionEvent.AXIS_HAT_X), event.getAxisValue(MotionEvent.AXIS_HAT_Y),
            event.getAxisValue(MotionEvent.AXIS_X), event.getAxisValue(MotionEvent.AXIS_Y))
        // many controllers report L2 and R2 as analogue triggers
        val left = maxOf(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)) > 0.5f
        val right = maxOf(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)) > 0.5f
        val now = (if (left) 1 else 0) or (if (right) 2 else 0)
        if (now != triggers) {
            val rewindPressed = left && triggers and 1 == 0
            triggers = now
            fastHeld = right
            applySpeed()
            if (rewindPressed) openTimeline()
        }
        if (axisMask != 0) controls.hiddenForGamepad = true
        sendInput()
        return true
    }

    // ---- life cycle ----

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun fail(message: String, log: String) {
        if (isFinishing) return
        val report = "ROM: ${rom.name}\n$message\n\nCatatan core:\n${log.ifBlank { "(kosong)" }}"
        showDialog(dialog()
            .setTitle("Tidak bisa memainkan ${rom.name}")
            .setMessage(report.takeLast(1800))
            .setPositiveButton("Kembali") { _, _ -> finish() }
            .setNeutralButton("Salin catatan") { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Catatan Fbneo", report))
                toast("Catatan disalin")
                finish()
            }
            .setOnCancelListener { finish() }
            .create())
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (BuildConfig.DEBUG) android.util.Log.d("FbneoInput", "back")
        when {
            timeline.isOpen -> timeline.close(null)
            memory.isOpen -> memory.close()
            controls.editing -> editControls(false)
            menu.visibility == View.VISIBLE -> closeMenu()
            else -> openMenu()
        }
    }

    override fun onResume() {
        super.onResume()
        inForeground = true
        hideSystemBars()
        if (::menu.isInitialized) updatePause()
    }

    override fun onPause() {
        inForeground = false
        if (::menu.isInitialized) {
            controls.release()
            releasePad()
            updatePause()
        }
        super.onPause()
    }

    override fun onStop() {
        if (::menu.isInitialized) {
            if (controls.editing) editControls(false)  // saves the layout
            // not for a few seconds of boot screen, which would replace a real save
            val played = (emulation?.frames ?: 0L) > 600L
            if (started && autoSaveAllowed && store.autoResume && played) write(store.autoStateFile(rom))
        }
        super.onStop()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        hideSystemBars()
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
        thread.join(5000)  // lets the core write its save data and finishes the automatic save
        if (isFinishing) Process.killProcess(Process.myPid())
    }

    companion object {
        const val ROM = "rom"
        const val PICK_ARTWORK = 21
        const val PICK_PACK = 22
    }
}

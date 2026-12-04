package id.atla5s.fbneo

import android.Manifest
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Console style home screen: game cards, a cabinet screen with a live demo, and details. */
class HomeActivity : Activity(), SurfaceHolder.Callback, PreviewPlayer.Listener {
    private lateinit var store: Store
    private var games: List<Game> = emptyList()  // what the row shows
    private var allGames: List<Game> = emptyList()
    private var query = ""
    private lateinit var searchButton: TextView
    private lateinit var favoriteButton: TextView
    private var selected = 0
    private var emptyMessage = ""

    private lateinit var backdrop: GradientDrawable
    private var accent = 0
    private var fade: ValueAnimator? = null

    private lateinit var row: RecyclerView
    private lateinit var title: TextView
    private lateinit var detail: TextView
    private lateinit var lower: View
    private lateinit var empty: LinearLayout
    private lateinit var emptyText: TextView
    private lateinit var cabinet: FrameLayout
    private lateinit var glass: FrameLayout
    private lateinit var surface: SurfaceView
    private lateinit var still: ImageView
    private lateinit var badge: TextView
    private val adapter = Cards()

    private val main = Handler(Looper.getMainLooper())
    private var player: PreviewPlayer? = null
    private var active = false
    private val startPreview = Runnable {
        val game = games.getOrNull(selected)
        if (active && game != null && store.preview && game.file.path !in store.previewBlocked) {
            player?.show(game.file.path)
        }
    }

    /** Debug builds may preview the fake core, for the emulator test. */
    private val coreName by lazy {
        (if (BuildConfig.DEBUG) intent.getStringExtra("core") else null) ?: "fbneo_libretro_android"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        // a preview that never finished starting took the app down: do not try it again
        store.previewLoading?.let {
            store.previewBlocked = store.previewBlocked + it
            store.previewLoading = null
        }
        applyLook()
        if (!allowed()) requestPermissions(
            arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE), 1)
    }

    override fun onResume() {
        super.onResume()
        active = true
        hideSystemBars()
        if (allowed() && player == null) {
            val saves = File(cacheDir, "preview-saves").apply { mkdirs() }  // never touches real saves
            player = PreviewPlayer(File(applicationInfo.nativeLibraryDir, "lib$coreName.so").path,
                store, saves.path, this).also { it.start() }
        }
        refresh()
    }

    override fun onPause() {
        active = false
        stopPreview()
        super.onPause()
    }

    override fun onDestroy() {
        player?.shutdown()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        rebuild()
        hideSystemBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (active) onResume()
    }

    private fun allowed() = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED

    // ---- layout ----

    private fun applyLook() {
        Skins.current = Skins.all.getOrNull(store.uiSkin)
        requestedOrientation = store.requestedOrientation()
        rebuild()
    }

    private fun rebuild() {
        stopPreview()
        setContentView(buildLayout())
        if (allGames.isNotEmpty() || emptyMessage.isNotEmpty()) show(allGames, emptyMessage)
    }

    private fun buildLayout(): View {
        val skin = Skins.get()
        val screen = resources.displayMetrics
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        accent = skin.glow ?: skin.background
        backdrop = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(accent, skin.background, skin.background))

        val root = FrameLayout(this).apply { background = backdrop }
        val picture = store.backgroundImage.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path) }
        if (picture != null) {
            root.addView(ImageView(this).apply {
                setImageBitmap(picture)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }, FrameLayout.LayoutParams(-1, -1))
            root.addView(View(this).apply { setBackgroundColor(Color.argb(140, 0, 0, 0)) },
                FrameLayout.LayoutParams(-1, -1))
        }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(-1, -1))
        if (skin.scanlines) root.addView(Scanlines(), FrameLayout.LayoutParams(-1, -1))

        val side = if (portrait) dp(18) else dp(36)
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(side, dp(14), side, dp(4))
            addView(label("Fbneo", 22f, skin.text, bold = true))
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            searchButton = pill("Cari") { searchDialog() }.apply { compact(this) }
            addView(searchButton, spaced())
            addView(pill("Folder ROM") { pickFolder(store.romDir) }.apply { compact(this) }, spaced())
            addView(pill("Pengaturan") { showSettings() }.apply { compact(this) }, spaced())
            if (!portrait) addView(TextClock(context).apply {
                format12Hour = "HH:mm"
                format24Hour = "HH:mm"
                textSize = 18f
                setTextColor(skin.text)
            }, spaced())
        }
        column.addView(top)

        row = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            adapter = this@HomeActivity.adapter
            clipToPadding = false
            clipChildren = false
            itemAnimator = null
            setPadding(side, dp(8), dp(120), dp(8))
        }
        val card = if (portrait) 92 else 96

        title = label("", if (portrait) 22f else 24f, skin.text, bold = true).apply {
            maxLines = if (portrait) 2 else 3
            ellipsize = TextUtils.TruncateAt.END
        }
        detail = label("", 13f, Color.argb(190, 255, 255, 255)).apply { setPadding(0, dp(4), 0, dp(12)) }
        val buttons = LinearLayout(this).apply {
            addView(pill("▶  Main", primary = true) { games.getOrNull(selected)?.let(::start) })
            addView(pill("Cover") { coverMenu() }, spaced())
            favoriteButton = pill("☆") { toggleFavorite() }
            addView(favoriteButton, spaced())
        }
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            addView(title)
            addView(detail)
            addView(buttons)
        }

        // the "cabinet": the live demo, with the cover shown until it starts
        surface = SurfaceView(this).apply { holder.addCallback(this@HomeActivity) }
        still = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        badge = label("DEMO", 10f, skin.accentText, bold = true).apply {
            background = rounded(skin.accent, dp(6).toFloat())
            setPadding(dp(8), dp(2), dp(8), dp(2))
        }
        glass = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(surface, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
            addView(still, FrameLayout.LayoutParams(-1, -1))
        }
        cabinet = FrameLayout(this).apply {
            background = rounded(Color.BLACK, dp(skin.cardRadius).toFloat(), dp(2), skin.accent)
            setPadding(dp(6), dp(6), dp(6), dp(6))
            addView(glass, FrameLayout.LayoutParams(-1, -1))
            addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
            isClickable = true
            setOnClickListener { games.getOrNull(selected)?.let(::start) }
        }

        lower = if (portrait) {
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(10), 0, dp(24))
                addView(cabinet, LinearLayout.LayoutParams(-1, 0, 1f).apply { leftMargin = side; rightMargin = side })
                addView(row, LinearLayout.LayoutParams(-1, dp(card + 34)).apply { topMargin = dp(8) })
                addView(info.apply { setPadding(side, 0, side, 0) }, LinearLayout.LayoutParams(-1, -2))
            }
        } else {
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(row, LinearLayout.LayoutParams(-1, dp(card + 30)))
                addView(LinearLayout(context).apply {
                    setPadding(side, 0, side, dp(18))
                    addView(info, LinearLayout.LayoutParams(0, -1, 1f).apply { rightMargin = dp(18) })
                    val cabinetWidth = minOf((screen.widthPixels * 0.42f).toInt(), dp(340))
                    addView(cabinet, LinearLayout.LayoutParams(cabinetWidth, -1))
                }, LinearLayout.LayoutParams(-1, 0, 1f))
            }
        }
        row.tag = card

        emptyText = label("", 15f, skin.text).apply { gravity = Gravity.CENTER }
        empty = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(side, 0, side, 0)
            addView(emptyText)
            addView(pill("Pilih folder ROM", primary = true) { pickFolder(store.romDir) },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(16) })
        }
        column.addView(FrameLayout(this).apply {
            addView(lower, FrameLayout.LayoutParams(-1, -1))
            addView(empty, FrameLayout.LayoutParams(-1, -1))
        }, LinearLayout.LayoutParams(-1, 0, 1f))
        return root
    }

    private fun compact(view: TextView) {
        view.textSize = 13f
        view.setPadding(dp(14), dp(8), dp(14), dp(8))
    }

    private fun spaced() = LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) }

    private inner class Scanlines : View(this@HomeActivity) {
        private val paint = Paint().apply { color = Color.argb(60, 0, 0, 0) }
        override fun onDraw(canvas: Canvas) {
            val step = dp(3).toFloat()
            var y = 0f
            while (y < height) {
                canvas.drawRect(0f, y, width.toFloat(), y + step / 2, paint)
                y += step
            }
        }
    }

    // ---- game list ----

    private fun refresh() {
        if (!allowed()) {
            show(emptyList(), "Izinkan akses penyimpanan supaya Fbneo bisa membaca ROM.\nBuka lagi aplikasinya setelah mengizinkan.")
            return
        }
        store.createFolders()
        val folder = store.romDir
        thread {
            val found = Games.scan(applicationContext, folder)
            runOnUiThread {
                show(found, "Belum ada game di\n${folder.path}\n\nSalin ROM (.zip) ke folder itu, atau pilih folder lain.")
                if (BuildConfig.DEBUG && intent.getBooleanExtra("autocover", false)) {
                    intent.removeExtra("autocover")
                    download(found)
                }
            }
        }
    }

    private fun show(everything: List<Game>, whenEmpty: String) {
        allGames = everything
        emptyMessage = whenEmpty
        if (everything.isEmpty()) query = ""
        val found = Games.arrange(everything, store.favorites, query)
        games = found
        searchButton.text = if (query.isEmpty()) "Cari" else "✕ $query".take(12)
        lower.visibility = if (found.isEmpty()) View.GONE else View.VISIBLE
        empty.visibility = if (found.isEmpty()) View.VISIBLE else View.GONE
        emptyText.text = whenEmpty
        selected = found.indexOfFirst { it.file.path == store.lastGame }.coerceAtLeast(0)
        adapter.notifyDataSetChanged()
        if (found.isNotEmpty()) {
            row.scrollToPosition(selected)
            describe()
        } else {
            stopPreview()
        }
    }

    private fun select(position: Int) {
        if (position == selected || position !in games.indices) return
        val previous = selected
        selected = position
        store.lastGame = games[position].file.path
        listOf(previous, position).forEach { index ->
            row.findViewHolderForAdapterPosition(index)?.let { adapter.highlight(it.itemView, index == selected) }
        }
        row.smoothScrollToPosition(position)
        describe()
    }

    private fun describe() {
        val game = games[selected]
        val skin = Skins.get()
        title.text = game.title
        favoriteButton.text = if (game.id in store.favorites) "★" else "☆"
        detail.text = "${game.file.name}   •   ${selected + 1} dari ${games.size}"

        stopPreview()
        still.setImageDrawable(null)
        val cover = CardArt.cover(store.covers, game.id, dp(320))
        if (cover != null) still.setImageBitmap(cover) else still.setImageDrawable(CardArt(game, null, 0f))
        still.scaleType = if (cover != null) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.FIT_XY
        if (active) main.postDelayed(startPreview, PREVIEW_DELAY)  // not while the user is still scrolling

        val target = if (skin.glow != null) skin.glow else CardArt.color(game.id, 0.75f, 0.38f)
        fade?.cancel()
        val background = backdrop
        fade = ValueAnimator.ofObject(ArgbEvaluator(), accent, target).apply {
            duration = 350
            addUpdateListener {
                accent = it.animatedValue as Int
                background.colors = intArrayOf(accent, skin.background, skin.background)
            }
            start()
        }
    }

    private fun searchDialog() {
        if (query.isNotEmpty()) {  // a second tap removes the filter
            query = ""
            show(allGames, emptyMessage)
            return
        }
        val field = EditText(this).apply {
            hint = "Judul atau nama file"
            isSingleLine = true
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
        dialog().setTitle("Cari game").setView(field)
            .setPositiveButton("Cari") { _, _ ->
                val wanted = field.text.toString().trim()
                if (Games.arrange(allGames, emptySet(), wanted).isEmpty()) toast("Tidak ada game yang cocok")
                else {
                    query = wanted
                    show(allGames, emptyMessage)
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun toggleFavorite() {
        val game = games.getOrNull(selected) ?: return
        val added = game.id !in store.favorites
        store.favorites = if (added) store.favorites + game.id else store.favorites - game.id
        store.lastGame = game.file.path  // stay on this game after the list is sorted again
        show(allGames, emptyMessage)
        toast(if (added) "Masuk favorit" else "Dihapus dari favorit")
    }

    private fun start(game: Game) {
        stopPreview()
        store.lastGame = game.file.path
        startActivity(Intent(this, GameActivity::class.java).putExtra(GameActivity.ROM, game.file.path))
    }

    // ---- live preview ----

    private fun stopPreview() {
        main.removeCallbacks(startPreview)
        player?.show(null)
        if (::still.isInitialized) {
            still.visibility = View.VISIBLE
            badge.visibility = View.GONE
        }
    }

    override fun onPlaying(rom: String, aspect: Float) {
        runOnUiThread {
            if (!active || games.getOrNull(selected)?.file?.path != rom || aspect <= 0) return@runOnUiThread
            // fit the picture inside the cabinet without stretching
            val width = glass.width
            val height = glass.height
            if (width > 0 && height > 0) {
                var w = width
                var h = height
                if (width > height * aspect) w = (height * aspect).toInt() else h = (width / aspect).toInt()
                surface.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
                player?.requestRedraw()
            }
            still.visibility = View.INVISIBLE
            badge.visibility = View.VISIBLE
        }
    }

    override fun onFailed(rom: String) {
        runOnUiThread {
            if (games.getOrNull(selected)?.file?.path == rom) {
                detail.text = "${detail.text}\nDemo tidak bisa diputar. Cek versi ROM dan BIOS-nya."
            }
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {}

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (holder !== surface.holder) return
        Native.setSurface(holder.surface)
        player?.requestRedraw()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (holder === surface.holder) Native.setSurface(null)
    }

    // ---- dialogs ----

    private fun dialog() = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun coverMenu() {
        val game = games.getOrNull(selected) ?: return
        val items = arrayOf("Pilih gambar dari HP", "Unduh cover game ini",
            "Unduh semua cover yang belum ada", "Hapus cover game ini")
        dialog().setTitle("Cover")
            .setItems(items) { _, index ->
                when (index) {
                    0 -> pickPicture(PICK_COVER)
                    1 -> download(listOf(game))
                    2 -> download(allGames.filter { g ->
                        listOf("png", "jpg").none { File(store.covers, "${g.id}.$it").isFile }
                    })
                    3 -> {
                        Covers.remove(store.covers, game.id)
                        coversChanged()
                    }
                }
            }
            .show()
    }

    private fun coversChanged() {
        CardArt.forget()
        adapter.notifyDataSetChanged()
        if (selected in games.indices) describe()
    }

    private fun download(wanted: List<Game>) {
        if (wanted.isEmpty()) return toast("Semua game sudah punya cover")
        val cancelled = AtomicBoolean(false)
        val progress = dialog().setTitle("Mengunduh cover")
            .setMessage("0 / ${wanted.size}")
            .setCancelable(false)
            .setNegativeButton("Batal") { _, _ -> cancelled.set(true) }
            .show()
        val folder = store.covers
        thread {
            var saved = 0
            var missing = 0
            var offline = false
            for ((index, game) in wanted.withIndex()) {
                if (cancelled.get() || isDestroyed) break
                runOnUiThread { progress.setMessage("${index + 1} / ${wanted.size}\n${game.title}") }
                when (Covers.download(game, folder)) {
                    Covers.Result.SAVED -> saved++
                    Covers.Result.NOT_FOUND -> missing++
                    Covers.Result.NO_CONNECTION -> offline = true
                }
                if (offline) break
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                progress.dismiss()
                toast(if (offline) "Tidak bisa terhubung. Tersimpan: $saved"
                      else "Tersimpan: $saved, tidak ditemukan: $missing")
                coversChanged()
            }
        }
    }

    private var pickingFor: String? = null

    private fun pickPicture(request: Int) {
        pickingFor = games.getOrNull(selected)?.id
        val intent = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try {
            startActivityForResult(Intent.createChooser(intent, "Pilih gambar"), request)
        } catch (e: ActivityNotFoundException) {
            toast("Tidak ada aplikasi untuk memilih gambar")
        }
    }

    override fun onSaveInstanceState(state: Bundle) {
        super.onSaveInstanceState(state)
        state.putString("pickingFor", pickingFor)
    }

    override fun onRestoreInstanceState(state: Bundle) {
        super.onRestoreInstanceState(state)
        pickingFor = state.getString("pickingFor")
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        val target: File
        val size: Int
        val format: Bitmap.CompressFormat
        if (request == PICK_BACKGROUND) {
            target = store.backgroundImage
            size = 1280
            format = Bitmap.CompressFormat.JPEG
        } else {
            val id = pickingFor ?: return
            Covers.remove(store.covers, id)
            target = Covers.coverFile(store.covers, id)
            size = 640
            format = Bitmap.CompressFormat.PNG
        }
        thread {
            val ok = Covers.importPicture(contentResolver, uri, target, size, format)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (!ok) toast("Gambar tidak bisa dibaca")
                CardArt.forget()
                rebuild()
            }
        }
    }

    private fun pickFolder(folder: File) {
        if (!allowed()) return
        val current = if (folder.isDirectory) folder else Environment.getExternalStorageDirectory()
        val children = current.listFiles().orEmpty().filter { it.isDirectory && !it.isHidden }
            .sortedBy { it.name.lowercase() }
        val entries = listOfNotNull(current.parentFile?.takeIf { it.canRead() }) + children
        val labels = entries.map { if (it == current.parentFile) "⬆  Naik satu folder" else it.name }
        val roms = current.listFiles().orEmpty().count { it.extension.lowercase() in setOf("zip", "7z") }
        dialog()
            .setTitle("${current.path}  ($roms ROM)")
            .setItems(labels.toTypedArray()) { _, index -> pickFolder(entries[index]) }
            .setPositiveButton("Pakai folder ini") { _, _ ->
                store.romDir = current
                refresh()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showSettings() {
        val orientations = listOf("ikut HP", "lanskap", "potret")
        val hasBackground = store.backgroundImage.isFile
        val items = arrayOf(
            "Skin aplikasi: ${Skins.get().name}",
            "Skin tombol: ${store.padSkin.title}",
            "Label tombol: " + if (store.buttonLetters) "huruf (A B C)" else "angka (1 2 3)",
            "Gambar latar: " + if (hasBackground) "hapus gambar sendiri" else "pilih dari HP",
            "Orientasi layar: ${orientations[store.orientation]}",
            "Preview dingdong: " + onOff(store.preview),
            "Suara preview: " + onOff(store.previewSound),
            "Frameskip: " + Store.frameskipName(store.frameskip),
            "Mode hemat HP (audio lebih ringan): " + onOff(store.lightMode),
            "Ukuran layar game: " + if (store.stretch) "penuh" else "rasio asli",
            "Kejelasan tombol sentuh: ${store.buttonOpacity}%",
            "Getar tombol: ${Vibration.names[store.vibrateStrength]}",
            "Rewind: " + onOff(store.rewind),
            "Tawarkan lanjut otomatis: " + onOff(store.autoResume),
            "BIOS Neo Geo: ${Store.neoModes[store.neoMode].second}",
            "Artwork di game: " + onOff(store.showArtwork),
            "Profil performa: ${Store.profiles[store.performance].name}",
            "Suara halus saat game lambat: " + onOff(store.smoothSound),
            "Penyangga suara: ${Store.soundBuffers[store.soundBuffer].first}",
            "Delay frame (kurangi lag tombol): " + Store.frameDelays[store.frameDelay].let { if (it == 0) "mati" else "$it ms" },
        )
        dialog()
            .setTitle("Pengaturan")
            .setItems(items) { _, index ->
                when (index) {
                    0 -> store.uiSkin = (store.uiSkin + 1) % Skins.all.size
                    1 -> store.padSkin = PadSkin.values()[(store.padSkin.ordinal + 1) % PadSkin.values().size]
                    2 -> store.buttonLetters = !store.buttonLetters
                    3 -> if (hasBackground) store.backgroundImage.delete() else {
                        pickPicture(PICK_BACKGROUND)
                        return@setItems
                    }
                    4 -> store.orientation = (store.orientation + 1) % orientations.size
                    5 -> {
                        store.preview = !store.preview
                        store.previewBlocked = emptySet()  // gives blocked games another chance
                    }
                    6 -> store.previewSound = !store.previewSound
                    7 -> store.frameskip = (store.frameskip + 1) % (Store.MAX_FRAMESKIP + 1)
                    8 -> store.lightMode = !store.lightMode
                    9 -> store.stretch = !store.stretch
                    10 -> store.buttonOpacity = if (store.buttonOpacity >= 100) 20 else store.buttonOpacity + 20
                    11 -> {
                        store.vibrateStrength = (store.vibrateStrength + 1) % Vibration.names.size
                        Vibration(this).tap(store.vibrateStrength)
                    }
                    12 -> store.rewind = !store.rewind
                    13 -> store.autoResume = !store.autoResume
                    14 -> {
                        chooseNeoBios()
                        return@setItems
                    }
                    15 -> store.showArtwork = !store.showArtwork
                    16 -> {
                        chooseProfile()
                        return@setItems
                    }
                    17 -> store.smoothSound = !store.smoothSound
                    18 -> store.soundBuffer = (store.soundBuffer + 1) % Store.soundBuffers.size
                    19 -> store.frameDelay = (store.frameDelay + 1) % Store.frameDelays.size
                }
                applyLook()
                showSettings()
            }
            .setPositiveButton("Selesai", null)
            .show()
    }

    private fun chooseProfile() {
        val names = Store.profiles.map { "${it.name}\n${it.about}" }.toTypedArray()
        dialog().setTitle("Profil performa")
            .setSingleChoiceItems(names, store.performance) { d, which ->
                store.applyProfile(which)
                d.dismiss()
                toast("Profil ${Store.profiles[which].name}. Berlaku saat game dibuka lagi.")
                showSettings()
            }
            .setNegativeButton("Tutup") { _, _ -> showSettings() }
            .show()
    }

    private fun chooseNeoBios() {
        val found = store.neoBiosFound()
        dialog()
            .setTitle(if (found) "BIOS Neo Geo (neogeo.zip ditemukan)" else "BIOS Neo Geo (neogeo.zip TIDAK ditemukan)")
            .setSingleChoiceItems(Store.neoModes.map { it.second }.toTypedArray(), store.neoMode) { d, which ->
                store.neoMode = which
                d.dismiss()
                if (!found) toast("Taruh neogeo.zip di folder ROM atau system")
                else if (which == 1) toast("UNIBIOS ada di neogeo.zip versi baru. Kalau gagal, lihat catatan error")
                showSettings()
            }
            .setNegativeButton("Tutup") { _, _ -> showSettings() }
            .show()
    }

    private fun onOff(value: Boolean) = if (value) "aktif" else "mati"

    private inner class Cards : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = games.size

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val size = dp(parent.tag as Int)
            val frame = FrameLayout(parent.context).apply {
                isFocusable = true
                isClickable = true
                setPadding(dp(3), dp(3), dp(3), dp(3))
                layoutParams = RecyclerView.LayoutParams(size, size).apply {
                    rightMargin = dp(16)
                    topMargin = dp(6)
                }
                addView(View(context), FrameLayout.LayoutParams(-1, -1))
            }
            return object : RecyclerView.ViewHolder(frame) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val view = holder.itemView as FrameLayout
            val game = games[position]
            view.getChildAt(0).background = CardArt(game, CardArt.cover(store.covers, game.id, dp(320)),
                dp(Skins.get().cardRadius).toFloat())
            view.contentDescription = game.title
            highlight(view, position == selected)
            view.setOnFocusChangeListener { _, focused -> if (focused) select(holder.bindingAdapterPosition) }
            // first tap selects the card, a second tap starts the game
            view.setOnClickListener {
                val index = holder.bindingAdapterPosition
                if (index == selected) games.getOrNull(index)?.let(::start) else select(index)
            }
        }

        fun highlight(view: View, active: Boolean) {
            val skin = Skins.get()
            view.background = if (active) {
                rounded(Color.TRANSPARENT, dp(skin.cardRadius + 3).toFloat(), dp(2), skin.accent)
            } else null
            view.animate().scaleX(if (active) 1.1f else 0.93f).scaleY(if (active) 1.1f else 0.93f)
                .setDuration(140).start()
        }
    }

    private companion object {
        const val PREVIEW_DELAY = 1200L
        const val PICK_COVER = 10
        const val PICK_BACKGROUND = 11
    }
}

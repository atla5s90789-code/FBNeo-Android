package id.atla5s.fbneo

import android.Manifest
import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Environment
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import kotlin.concurrent.thread

/** Console style home screen: a row of game cards over an ambient background. */
class HomeActivity : Activity() {
    private lateinit var store: Store
    private var games: List<Game> = emptyList()
    private var selected = 0

    private val backdrop = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(NIGHT, NIGHT))
    private var accent = NIGHT
    private var fade: ValueAnimator? = null

    private lateinit var row: RecyclerView
    private lateinit var title: TextView
    private lateinit var detail: TextView
    private lateinit var play: TextView
    private lateinit var info: LinearLayout
    private lateinit var empty: LinearLayout
    private lateinit var emptyText: TextView
    private val adapter = Cards()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        setContentView(buildLayout())
        if (!allowed()) requestPermissions(
            arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE), 1)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        refresh()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) = refresh()

    private fun allowed() = checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED

    private fun buildLayout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = backdrop
        }
        val top = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(40), dp(18), dp(40), dp(6))
            addView(label("Fbneo", 22f, bold = true))
            addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
            addView(pill("Folder ROM") { pickFolder(store.romDir) }, spaced())
            addView(pill("Pengaturan") { showSettings() }, spaced())
            addView(TextClock(context).apply {
                format12Hour = "HH:mm"
                format24Hour = "HH:mm"
                textSize = 18f
                setTextColor(Color.WHITE)
            }, spaced())
        }
        root.addView(top)

        row = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            adapter = this@HomeActivity.adapter
            clipToPadding = false
            clipChildren = false
            itemAnimator = null
            setPadding(dp(40), dp(14), dp(200), dp(14))
        }
        root.addView(row, LinearLayout.LayoutParams(-1, dp(CARD + 40)))

        title = label("", 30f, bold = true).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        detail = label("", 14f, Color.argb(190, 255, 255, 255)).apply { setPadding(0, dp(4), 0, dp(14)) }
        play = pill("▶  Main", primary = true) { games.getOrNull(selected)?.let(::start) }
        info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(dp(40), 0, dp(40), dp(30))
            addView(title, LinearLayout.LayoutParams(dp(520), -2))
            addView(detail)
            addView(play, LinearLayout.LayoutParams(-2, -2))
        }
        emptyText = label("", 15f).apply { gravity = Gravity.CENTER }
        empty = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(emptyText)
            addView(pill("Pilih folder ROM", primary = true) { pickFolder(store.romDir) },
                LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(16) })
        }
        val lower = FrameLayout(this).apply {
            addView(info, FrameLayout.LayoutParams(-1, -1))
            addView(empty, FrameLayout.LayoutParams(-1, -1))
        }
        root.addView(lower, LinearLayout.LayoutParams(-1, 0, 1f))
        return root
    }

    private fun spaced() = LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(14) }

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
            }
        }
    }

    private fun show(found: List<Game>, whenEmpty: String) {
        games = found
        row.visibility = if (found.isEmpty()) View.GONE else View.VISIBLE
        info.visibility = row.visibility
        empty.visibility = if (found.isEmpty()) View.VISIBLE else View.GONE
        emptyText.text = whenEmpty
        selected = found.indexOfFirst { it.file.path == store.lastGame }.coerceAtLeast(0)
        adapter.notifyDataSetChanged()
        if (found.isNotEmpty()) {
            row.scrollToPosition(selected)
            describe()
        }
    }

    private fun select(position: Int) {
        if (position == selected || position !in games.indices) return
        val previous = selected
        selected = position
        listOf(previous, position).forEach { index ->
            row.findViewHolderForAdapterPosition(index)?.let { adapter.highlight(it.itemView, index == selected) }
        }
        row.smoothScrollToPosition(position)
        describe()
    }

    private fun describe() {
        val game = games[selected]
        title.text = game.title
        detail.text = "${game.file.name}   •   ${selected + 1} dari ${games.size}"
        val target = CardArt.color(game.id, 0.75f, 0.38f)
        fade?.cancel()
        fade = ValueAnimator.ofObject(ArgbEvaluator(), accent, target).apply {
            duration = 350
            addUpdateListener {
                accent = it.animatedValue as Int
                backdrop.colors = intArrayOf(accent, NIGHT, NIGHT)
            }
            start()
        }
    }

    private fun start(game: Game) {
        store.lastGame = game.file.path
        startActivity(Intent(this, GameActivity::class.java).putExtra(GameActivity.ROM, game.file.path))
    }

    private fun pickFolder(folder: File) {
        if (!allowed()) return
        val current = if (folder.isDirectory) folder else Environment.getExternalStorageDirectory()
        val children = current.listFiles().orEmpty().filter { it.isDirectory && !it.isHidden }
            .sortedBy { it.name.lowercase() }
        val entries = listOfNotNull(current.parentFile?.takeIf { it.canRead() }) + children
        val labels = entries.map { if (it == current.parentFile) "⬆  Naik satu folder" else it.name }
        val roms = current.listFiles().orEmpty().count { it.extension.lowercase() in setOf("zip", "7z") }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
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
        val items = arrayOf(
            "Frameskip: " + if (store.frameskip == 0) "mati" else store.frameskip.toString(),
            "Mode hemat HP (audio lebih ringan): " + onOff(store.lightMode),
            "Ukuran layar: " + if (store.stretch) "penuh" else "rasio asli",
            "Kejelasan tombol sentuh: ${store.buttonOpacity}%",
            "Getar saat ditekan: " + onOff(store.vibrate),
        )
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Pengaturan")
            .setItems(items) { _, index ->
                when (index) {
                    0 -> store.frameskip = (store.frameskip + 1) % 4
                    1 -> store.lightMode = !store.lightMode
                    2 -> store.stretch = !store.stretch
                    3 -> store.buttonOpacity = if (store.buttonOpacity >= 100) 20 else store.buttonOpacity + 20
                    4 -> store.vibrate = !store.vibrate
                }
                showSettings()
            }
            .setPositiveButton("Selesai", null)
            .show()
    }

    private fun onOff(value: Boolean) = if (value) "aktif" else "mati"

    private inner class Cards : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = games.size

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val frame = FrameLayout(parent.context).apply {
                isFocusable = true
                isClickable = true
                setPadding(dp(3), dp(3), dp(3), dp(3))
                layoutParams = RecyclerView.LayoutParams(dp(CARD), dp(CARD)).apply {
                    rightMargin = dp(18)
                    topMargin = dp(6)
                }
                addView(View(context), FrameLayout.LayoutParams(-1, -1))
            }
            return object : RecyclerView.ViewHolder(frame) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val view = holder.itemView as FrameLayout
            val game = games[position]
            view.getChildAt(0).background =
                CardArt(game, CardArt.cover(store.covers, game.id, dp(CARD)), dp(12).toFloat())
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
            view.background = if (active) rounded(Color.TRANSPARENT, dp(15).toFloat(), dp(2), Color.WHITE) else null
            view.animate().scaleX(if (active) 1.1f else 0.94f).scaleY(if (active) 1.1f else 0.94f)
                .setDuration(140).start()
        }
    }

    private companion object {
        const val CARD = 112
        val NIGHT = Color.rgb(9, 11, 20)
    }
}

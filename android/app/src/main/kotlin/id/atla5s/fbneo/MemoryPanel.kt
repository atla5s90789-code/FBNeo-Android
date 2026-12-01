package id.atla5s.fbneo

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * Memory search and cheat list. The game is paused while it is open; the search is kept
 * natively, so the player can close it, play a little, and narrow the results.
 */
class MemoryPanel(
    private val activity: Activity, private val file: File,
    private val emulator: () -> EmuThread?, private val onClose: () -> Unit,
    private val onDialog: (AlertDialog) -> Unit,
) {
    private var type = 0
    private var bcd = false
    private var count = -1
    var cheats: List<Cheat> = emptyList()
        private set

    private lateinit var typeButton: TextView
    private lateinit var bcdButton: TextView
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var filters: LinearLayout
    private lateinit var results: LinearLayout
    private lateinit var cheatButton: TextView

    val view: ScrollView = build()
    val isOpen get() = view.visibility == View.VISIBLE

    init {
        // a lock found earlier starts switched off: writing into RAM while a game boots can break it
        cheats = try {
            if (file.isFile) Cheat.decode(file.readText()).map { it.copy(enabled = false) } else emptyList()
        } catch (e: java.io.IOException) {
            emptyList()
        }
        updateCheatButton()
    }

    private fun build(): ScrollView = with(activity) {
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        fun row(vararg buttons: Pair<String, () -> Unit>): LinearLayout {
            val line = LinearLayout(this)
            buttons.forEachIndexed { i, (text, action) ->
                line.addView(small(pill(text, onClick = action)),
                    LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = dp(6) })
            }
            list.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            return line
        }
        list.addView(label("Pencarian memori", 19f, bold = true))
        val head = row("" to { cycleType() }, "" to { cycleBcd() }, "Tutup" to { close() })
        typeButton = head.getChildAt(0) as TextView
        bcdButton = head.getChildAt(1) as TextView
        input = EditText(this).apply {
            hint = "Angka yang terlihat di game (boleh kosong)"
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
            textSize = 15f
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        list.addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        row("Cari baru" to { start() }, "Ulang dari awal" to { clear() })
        filters = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun filterRow(vararg items: Pair<String, Int>) {
            val line = LinearLayout(this)
            items.forEachIndexed { i, (text, compare) ->
                line.addView(small(pill(text) { filter(compare) }),
                    LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) leftMargin = dp(6) })
            }
            filters.addView(line, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        filterRow("= Angka" to EQUAL, "Berubah" to CHANGED, "Tetap" to UNCHANGED)
        filterRow("Naik" to INCREASED, "Turun" to DECREASED)
        list.addView(filters)
        status = label("", 13f, Color.LTGRAY).apply { setPadding(0, dp(8), 0, 0) }
        list.addView(status)
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        list.addView(results)
        cheatButton = row("" to { showCheats() }).getChildAt(0) as TextView
        ScrollView(this).apply {
            setBackgroundColor(Color.argb(238, 14, 17, 30))
            isClickable = true
            visibility = View.GONE
            addView(list)
        }
    }

    private fun small(button: TextView) = button.apply {
        textSize = 13f
        gravity = android.view.Gravity.CENTER
        setPadding(activity.dp(6), activity.dp(8), activity.dp(6), activity.dp(8))
    }

    fun open() {
        view.visibility = View.VISIBLE
        view.requestFocus()
        emulator()?.post {
            val size = Native.memorySize()
            val existing = Native.searchCount()
            activity.runOnUiThread {
                if (size == 0) status.text = "Core tidak membuka RAM untuk sistem game ini."
                else if (existing >= 0) refresh(existing)
                else {
                    count = -1
                    status.text = "RAM game: ${size / 1024} KB (${size} byte).\n" +
                        "Isi angka (misalnya jumlah nyawa) lalu Cari baru. Kosongkan kalau angkanya tidak terlihat."
                    results.removeAllViews()
                    updateControls()
                }
            }
        }
        updateControls()
    }

    fun close() {
        if (!isOpen) return
        hideKeyboard()
        view.visibility = View.GONE
        onClose()
    }

    private fun hideKeyboard() {
        val keyboard = activity.getSystemService(Activity.INPUT_METHOD_SERVICE) as InputMethodManager
        keyboard.hideSoftInputFromWindow(view.windowToken, 0)
        view.postDelayed({ activity.hideSystemBars() }, 400)  // the keyboard brings them back
    }

    private fun updateControls() {
        typeButton.text = Cheat.typeNames[type]
        bcdButton.text = if (bcd) "Format BCD" else "Format biasa"
        filters.visibility = if (count >= 0) View.VISIBLE else View.GONE
    }

    private fun cycleType() {
        if (count >= 0) return toast("Tekan Ulang dari awal untuk mengganti ukuran")
        type = (type + 1) % Cheat.typeNames.size
        updateControls()
    }

    private fun cycleBcd() {
        if (count >= 0) return toast("Tekan Ulang dari awal untuk mengganti format")
        bcd = !bcd
        updateControls()
    }

    private fun number(): Long? = input.text.toString().trim().toLongOrNull()

    private fun start() {
        hideKeyboard()
        val value = number()
        val wantedType = type
        val wantedBcd = bcd
        status.text = "Mencari…"
        emulator()?.post {
            val found = Native.searchStart(wantedType, wantedBcd, value != null, value ?: 0)
            activity.runOnUiThread { refresh(found) }
        }
    }

    private fun filter(compare: Int) {
        hideKeyboard()
        val value = number()
        if (compare == EQUAL && value == null) return toast("Isi angkanya dulu")
        emulator()?.post {
            val found = Native.searchFilter(compare, value ?: 0)
            activity.runOnUiThread { refresh(found) }
        }
    }

    private fun clear() {
        emulator()?.post { Native.searchClear() }
        count = -1
        results.removeAllViews()
        status.text = "Pencarian dikosongkan."
        updateControls()
    }

    private fun refresh(found: Int) {
        count = found
        updateControls()
        status.text = when {
            found == 0 -> "Tidak ada hasil. Coba ukuran atau format lain, lalu Ulang dari awal."
            found > SHOWN -> "$found kemungkinan. Tutup, main sebentar supaya angkanya berubah, lalu saring lagi."
            else -> "$found hasil. Ketuk hasil untuk mengubah atau mengunci."
        }
        results.removeAllViews()
        if (found == 0 || found > SHOWN) return
        emulator()?.post {
            val flat = Native.searchResults(SHOWN)
            val format = type to bcd
            activity.runOnUiThread {
                results.removeAllViews()
                for (i in flat.indices step 3) {
                    val address = flat[i].toInt()
                    val value = flat[i + 1]
                    val before = flat[i + 2]
                    val text = "${Cheat.hex(address)}   nilai $value" + if (before != value) "  (tadi $before)" else ""
                    results.addView(small(activity.pill(text) { edit(address, format.first, format.second, value) }),
                        LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(4) })
                }
            }
        }
    }

    private fun dialog() = AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)

    private fun valueField(value: Long) = EditText(activity).apply {
        inputType = InputType.TYPE_CLASS_NUMBER
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        setText(value.coerceAtLeast(0).toString())
        selectAll()
    }

    private fun edit(address: Int, type: Int, bcd: Boolean, current: Long) {
        val field = valueField(current)
        onDialog(dialog().setTitle("Alamat ${Cheat.hex(address)}")
            .setView(field)
            .setPositiveButton("Kunci nilai") { _, _ ->
                val value = field.text.toString().toLongOrNull() ?: return@setPositiveButton
                write(address, type, bcd, value) {
                    val cheat = Cheat(address, type, bcd, value, true, "Cheat ${cheats.size + 1}")
                    change(cheats.filterNot { it.address == address && it.type == type } + cheat)
                    toast("Dikunci. Lihat Daftar cheat.")
                }
            }
            .setNeutralButton("Ubah sekali") { _, _ ->
                val value = field.text.toString().toLongOrNull() ?: return@setNeutralButton
                write(address, type, bcd, value) { toast("Nilai diubah") }
            }
            .setNegativeButton("Batal", null)
            .create())
    }

    private fun write(address: Int, type: Int, bcd: Boolean, value: Long, done: () -> Unit) {
        emulator()?.post {
            val ok = Native.poke(address, type, bcd, value)
            activity.runOnUiThread {
                if (ok) {
                    done()
                    if (count >= 0) refresh(count)
                } else toast("Angka terlalu besar untuk ukuran ini")
            }
        }
    }

    private fun updateCheatButton() {
        cheatButton.text = "Daftar cheat (${cheats.count { it.enabled }} aktif dari ${cheats.size})"
    }

    private fun change(list: List<Cheat>) {
        cheats = list
        updateCheatButton()
        val freezes = Cheat.freezes(list)
        emulator()?.post { Native.setFreezes(freezes) }
        try {
            file.parentFile?.mkdirs()
            file.writeText(Cheat.encode(list))
        } catch (e: java.io.IOException) {
            toast("Daftar cheat tidak bisa disimpan")
        }
    }

    fun showCheats() {
        if (cheats.isEmpty()) return toast("Belum ada cheat. Cari nilainya dulu, lalu Kunci nilai.")
        val items = cheats.map {
            "${if (it.enabled) "✓ AKTIF" else "✕ mati"}   ${it.name}\n${Cheat.hex(it.address)} = ${it.value}"
        }.toTypedArray()
        onDialog(dialog().setTitle("Daftar cheat")
            .setItems(items) { _, i -> cheatMenu(i) }
            .setNegativeButton("Tutup", null)
            .create())
    }

    private fun cheatMenu(i: Int) {
        val cheat = cheats.getOrNull(i) ?: return
        val actions = arrayOf(if (cheat.enabled) "Matikan" else "Aktifkan", "Ubah nilai", "Ganti nama", "Hapus")
        onDialog(dialog().setTitle(cheat.name)
            .setItems(actions) { _, action ->
                when (action) {
                    0 -> {
                        change(cheats.mapIndexed { n, c -> if (n == i) c.copy(enabled = !c.enabled) else c })
                        showCheats()
                    }
                    1 -> ask("Nilai baru", valueField(cheat.value)) { text ->
                        val value = text.toLongOrNull() ?: return@ask
                        change(cheats.mapIndexed { n, c -> if (n == i) c.copy(value = value) else c })
                    }
                    2 -> ask("Nama cheat", EditText(activity).apply { setText(cheat.name) }) { text ->
                        change(cheats.mapIndexed { n, c -> if (n == i) c.copy(name = text) else c })
                    }
                    3 -> change(cheats.filterIndexed { n, _ -> n != i })
                }
            }
            .create())
    }

    private fun ask(title: String, field: EditText, done: (String) -> Unit) {
        onDialog(dialog().setTitle(title).setView(field)
            .setPositiveButton("Simpan") { _, _ -> done(field.text.toString()) }
            .setNegativeButton("Batal", null)
            .create())
    }

    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private companion object {
        const val EQUAL = 0
        const val CHANGED = 1
        const val UNCHANGED = 2
        const val INCREASED = 3
        const val DECREASED = 4
        const val SHOWN = 40
    }
}

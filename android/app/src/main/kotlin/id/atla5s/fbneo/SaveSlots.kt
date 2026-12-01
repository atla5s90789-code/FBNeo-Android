package id.atla5s.fbneo

import android.app.Activity
import android.app.AlertDialog
import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Save slots shown with the picture and time of each save. */
object SaveSlots {
    const val COUNT = 5

    fun pictureOf(state: File) = File(state.path + ".png")

    fun time(file: File): String = SimpleDateFormat("d MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(file.lastModified()))

    private fun row(activity: Activity, title: String, state: File): LinearLayout = with(activity) {
        LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(7), dp(18), dp(7))
            isFocusable = true
            isClickable = true
            val attributes = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
            background = attributes.getDrawable(0)
            attributes.recycle()
            addView(ImageView(context).apply {
                setBackgroundColor(Color.BLACK)
                scaleType = ImageView.ScaleType.FIT_CENTER
                val picture = pictureOf(state)
                if (state.isFile && picture.isFile) setImageBitmap(BitmapFactory.decodeFile(picture.path))
            }, LinearLayout.LayoutParams(dp(104), dp(78)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(label(title, 16f, bold = true))
                addView(label(if (state.isFile) time(state) else "Kosong", 12f, Color.LTGRAY))
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(14) })
        }
    }

    /** [slots] pairs a title with its state file. [chosen] is called with the tapped one. */
    fun show(activity: Activity, title: String, slots: List<Pair<String, File>>,
             chosen: (String, File) -> Unit): AlertDialog {
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val dialog = AlertDialog.Builder(activity, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(title)
            .setView(ScrollView(activity).apply { addView(list) })
            .setNegativeButton("Batal", null)
            .create()
        for ((name, file) in slots) {
            list.addView(row(activity, name, file).apply {
                contentDescription = name
                setOnClickListener {
                    dialog.dismiss()
                    chosen(name, file)
                }
            })
        }
        return dialog
    }
}

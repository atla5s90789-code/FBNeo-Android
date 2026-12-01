package id.atla5s.fbneo

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.Locale

/** The visual rewind: a strip of earlier moments; the chosen one is shown over the game. */
class Timeline(private val activity: Activity, private val onDone: (Int?) -> Unit) {
    class Moment(val picture: Bitmap, val secondsAgo: Float)

    private var moments: List<Moment> = emptyList()
    private var index = 0

    /** Hides the paused game, so only the chosen moment is on screen. */
    val shade = View(activity).apply {
        setBackgroundColor(Color.BLACK)
        visibility = View.GONE
    }

    /** Large view of the chosen moment; the activity gives it the shape of the game picture. */
    val preview = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.FIT_XY
        visibility = View.GONE
    }
    private val caption = activity.label("", 15f, bold = true)
    private val seek = SeekBar(activity)
    private val strip = RecyclerView(activity)
    private val adapter = Strip()

    val panel: LinearLayout = with(activity) {
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(10))
            setBackgroundColor(Color.argb(225, 10, 12, 22))
            isClickable = true  // touches must not reach the buttons underneath
            visibility = View.GONE
            addView(caption.apply { gravity = Gravity.CENTER })
            strip.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            strip.adapter = adapter
            strip.itemAnimator = null
            addView(strip, LinearLayout.LayoutParams(-1, dp(66)).apply { topMargin = dp(6) })
            addView(seek, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER
                fun add(text: String, primary: Boolean, action: () -> Unit) = addView(
                    pill(text, primary, action).apply { setPadding(dp(16), dp(8), dp(16), dp(8)) },
                    LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(4); marginEnd = dp(4) })
                add("Batal", false) { close(null) }
                add("◀", false) { choose(index - 1) }
                add("▶", false) { choose(index + 1) }
                add("Main dari sini", true) { close(index) }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        }
    }

    val isOpen get() = panel.visibility == View.VISIBLE

    init {
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) choose(progress)
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
    }

    fun open(list: List<Moment>) {
        moments = list
        index = list.lastIndex
        seek.max = list.lastIndex.coerceAtLeast(0)
        panel.visibility = View.VISIBLE
        shade.visibility = View.VISIBLE
        preview.visibility = View.VISIBLE
        adapter.notifyDataSetChanged()
        choose(list.lastIndex)
        panel.requestFocus()
    }

    fun choose(wanted: Int) {
        if (moments.isEmpty()) return
        val previous = index
        index = wanted.coerceIn(0, moments.lastIndex)
        val moment = moments[index]
        preview.setImageBitmap(moment.picture)
        caption.text = if (index == moments.lastIndex) "Sekarang"
        else String.format(Locale("id", "ID"), "%.1f detik yang lalu", moment.secondsAgo)
        seek.progress = index
        adapter.notifyItemChanged(previous)
        adapter.notifyItemChanged(index)
        strip.scrollToPosition(index)
    }

    /** [result] is the chosen moment, or null to stay where the game was. */
    fun close(result: Int?) {
        if (!isOpen) return
        panel.visibility = View.GONE
        shade.visibility = View.GONE
        preview.visibility = View.GONE
        preview.setImageDrawable(null)
        moments = emptyList()
        adapter.notifyDataSetChanged()
        onDone(result)
    }

    private inner class Strip : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = moments.size

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): RecyclerView.ViewHolder {
            val frame = FrameLayout(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(activity.dp(80), -1).apply { rightMargin = activity.dp(4) }
                setPadding(activity.dp(3), activity.dp(3), activity.dp(3), activity.dp(3))
                addView(ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER },
                    FrameLayout.LayoutParams(-1, -1))
            }
            return object : RecyclerView.ViewHolder(frame) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val frame = holder.itemView as FrameLayout
            (frame.getChildAt(0) as ImageView).setImageBitmap(moments[position].picture)
            frame.setBackgroundColor(if (position == index) Skins.get().accent else Color.TRANSPARENT)
            frame.setOnClickListener { choose(holder.bindingAdapterPosition) }
        }
    }
}

package com.luxtube.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Watch history, or just the unfinished videos, as cards with the title over the thumbnail; two columns when unfolded. */
class HistoryView(
    context: Context,
    private val history: WatchHistory,
    private val onPick: (Watched) -> Unit,
) : FrameLayout(context) {

    private val io = Executors.newFixedThreadPool(3)
    private val thumbnails = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private var items = emptyList<Watched>()
    private val empty = Ui.text(context, "", 14f, R.color.text_dim)
    private val heading = Ui.text(context, "", 24f, R.color.text)
    private var unfinishedOnly = false
    private val adapter = Cards()
    private val grid = GridView(context).apply {
        adapter = this@HistoryView.adapter
        horizontalSpacing = context.dp(16)
        verticalSpacing = context.dp(20)
        setPadding(context.dp(16), context.dp(8), context.dp(16), context.dp(104))
        clipToPadding = false
        selector = GradientDrawable()
        isVerticalScrollBarEnabled = false
        setOnItemClickListener { _, _, position, _ -> onPick(items[position]) }
    }

    init {
        setBackgroundColor(context.getColor(R.color.oled))
        isClickable = true
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(heading.apply {
            setPadding(context.dp(16), context.dp(16), context.dp(16), context.dp(8))
        })
        column.addView(grid, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        addView(column)
        addView(empty, LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
        visibility = GONE
    }

    fun open(unfinished: Boolean) {
        unfinishedOnly = unfinished
        heading.text = if (unfinished) "Continue watching" else "History"
        empty.text = if (unfinished) "Nothing left unfinished" else "Nothing watched yet"
        refresh()
        grid.setSelection(0)
        visibility = VISIBLE
    }

    private fun refresh() {
        items = if (unfinishedOnly) history.unfinished() else history.all()
        empty.visibility = if (items.isEmpty()) VISIBLE else GONE
        adapter.notifyDataSetChanged()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val columns = if (w >= context.dp(700)) 2 else 1
        if (grid.numColumns != columns) post { grid.numColumns = columns }
    }

    fun release() {
        io.shutdownNow()
    }

    private fun load(id: String, into: ImageView) {
        into.tag = id
        val cached = thumbnails[id]
        into.setImageBitmap(cached)
        if (cached != null || !UrlRules.isVideoId(id) || io.isShutdown) return
        io.execute {
            val bitmap = runCatching {
                val c = URL("https://i.ytimg.com/vi/$id/mqdefault.jpg").openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 8000
                try {
                    c.inputStream.use { BitmapFactory.decodeStream(it) }
                } finally {
                    c.disconnect()
                }
            }.getOrNull() ?: return@execute
            post {
                thumbnails.put(id, bitmap)
                if (into.tag == id) into.setImageBitmap(bitmap)
            }
        }
    }

    /** A framed panel around a 16:9 thumbnail with the title over it. */
    private class Card(context: Context) : FrameLayout(context) {
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        val title: TextView = Ui.text(context, "", 15f).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val detail: TextView = Ui.text(context, "", 12f, R.color.text_dim).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val remove = ImageView(context).apply {
            setImageResource(R.drawable.ic_close)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Remove from history"
            imageTintList = ColorStateList.valueOf(context.getColor(R.color.text))
            background = Ui.panel(context, R.color.oled).apply { alpha = 190 }
            isFocusable = false // the card itself stays tappable
        }
        val progress = View(context).apply {
            setBackgroundColor(Ui.accent)
            pivotX = 0f
        }

        init {
            background = Ui.panel(context)
            setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
            val frame = object : FrameLayout(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val width = MeasureSpec.getSize(widthMeasureSpec)
                    super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(width * 9 / 16, MeasureSpec.EXACTLY))
                }
            }
            frame.background = Ui.panel(context, R.color.surface2)
            frame.clipToOutline = true
            frame.addView(image, LayoutParams(MATCH_PARENT, MATCH_PARENT))
            val labels = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(context.dp(10), context.dp(32), context.dp(10), context.dp(8))
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0x00000000, 0xE0000000.toInt(), 0xF0000000.toInt()),
                )
                addView(title)
                addView(detail)
            }
            frame.addView(labels, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
            frame.addView(progress, LayoutParams(MATCH_PARENT, context.dp(3), Gravity.BOTTOM))
            frame.addView(remove, LayoutParams(context.dp(36), context.dp(36), Gravity.TOP or Gravity.END).apply {
                setMargins(0, context.dp(6), context.dp(6), 0)
            })
            addView(frame, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    private inner class Cards : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val card = convertView as? Card ?: Card(parent.context)
            val item = items[position]
            card.title.text = item.title
            val ago = DateUtils.getRelativeTimeSpanString(item.time)
            val stopped = if (item.unfinished) "Stopped at ${DateUtils.formatElapsedTime(item.positionSec)}" else ""
            card.detail.text = listOf(stopped, item.channel, ago.toString()).filter { it.isNotEmpty() }.joinToString(" · ")
            card.progress.visibility = if (item.unfinished) View.VISIBLE else View.GONE
            card.progress.setBackgroundColor(Ui.accent)
            card.progress.scaleX = if (item.durationSec > 0) item.positionSec.toFloat() / item.durationSec else 0f
            card.remove.setOnClickListener {
                history.remove(item.id)
                refresh()
            }
            load(item.id, card.image)
            return card
        }
    }
}

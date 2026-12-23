package com.luxtube.app

import android.content.Context
import android.content.res.ColorStateList
import android.text.TextUtils
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout

/** Title and buttons beside the shrunken video. The video itself is drawn over the left edge. */
class MiniBar(context: Context, onExpand: () -> Unit, onToggle: () -> Unit, onClose: () -> Unit) : LinearLayout(context) {
    private val title = Ui.text(context, "", 13f).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val channel = Ui.text(context, "", 11f, R.color.text_dim).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val toggle = button("Play or pause", R.drawable.ic_pause, onToggle)

    init {
        gravity = Gravity.CENTER_VERTICAL
        background = Ui.panel(context)
        isClickable = true
        setOnClickListener { onExpand() }
        val labels = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(title)
            addView(channel)
        }
        addView(labels, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(VIDEO_WIDTH + 12) })
        addView(toggle, LayoutParams(context.dp(48), context.dp(48)))
        addView(button("Close", R.drawable.ic_close, onClose), LayoutParams(context.dp(48), context.dp(48)))
    }

    private fun button(label: String, icon: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = label
        imageTintList = ColorStateList.valueOf(context.getColor(R.color.text))
        setOnClickListener { onClick() }
    }

    fun show(track: Track) {
        title.text = track.title
        channel.text = track.channel
        toggle.setImageResource(if (track.playing) R.drawable.ic_pause else R.drawable.ic_play)
    }

    companion object {
        const val VIDEO_WIDTH = 128
        const val HEIGHT = 72
    }
}

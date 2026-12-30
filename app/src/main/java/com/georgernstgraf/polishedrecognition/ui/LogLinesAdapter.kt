package com.georgernstgraf.polishedrecognition.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.HorizontalScrollView
import android.widget.TextView
import com.georgernstgraf.polishedrecognition.R
import com.georgernstgraf.polishedrecognition.pipeline.LogTimeline
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * #360: the recycling row adapter of the Debugging Logs list — one
 * [LogTimeline.Line] per `item_log_line.xml` row: local time `MM-dd HH:mm:ss`
 * and stream name in the fixed left cell, the record as one monospaced line
 * that scrolls sideways on its own.
 */
class LogLinesAdapter : BaseAdapter() {

    private val rows = mutableListOf<LogTimeline.Line>()

    private val timeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MM-dd HH:mm:ss", Locale.ROOT)
            .withZone(ZoneId.systemDefault())

    /** Replaces the rows (the screen re-reads the whole log on every open). */
    fun submit(lines: List<LogTimeline.Line>) {
        rows.clear()
        rows.addAll(lines)
        notifyDataSetChanged()
    }

    override fun getCount(): Int = rows.size

    override fun getItem(position: Int): LogTimeline.Line = rows[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView
            ?: LayoutInflater.from(parent.context).inflate(R.layout.item_log_line, parent, false)
                .also { it.tag = Holder(it) }
        val holder = view.tag as Holder
        val line = rows[position]
        holder.time.text = timeFormatter.format(Instant.ofEpochMilli(line.timeMs))
        holder.stream.text = line.stream
        holder.text.text = line.text
        // #360: a recycled row must not keep the previous line's sideways
        // offset (the scroll view clamps only on scrollTo, not on layout).
        holder.scroller.scrollTo(0, 0)
        return view
    }

    private class Holder(view: View) {
        val time: TextView = view.findViewById(R.id.log_line_time)
        val stream: TextView = view.findViewById(R.id.log_line_stream)
        val text: TextView = view.findViewById(R.id.log_line_text)
        val scroller: HorizontalScrollView = view.findViewById(R.id.log_line_scroller)
    }
}

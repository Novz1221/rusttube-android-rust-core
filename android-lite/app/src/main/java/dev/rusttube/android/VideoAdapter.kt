package dev.rusttube.android

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class VideoAdapter(
    private val onClick: (Video) -> Unit,
) : RecyclerView.Adapter<VideoAdapter.Holder>() {

    private val videos = mutableListOf<Video>()

    fun submit(list: List<Video>, append: Boolean = false) {
        if (!append) videos.clear()
        val before = videos.size
        videos.addAll(list)
        if (append) notifyItemRangeInserted(before, list.size) else notifyDataSetChanged()
    }

    fun items(): List<Video> = videos

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_video, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val v = videos[position]
        holder.title.text = v.title
        holder.channel.text = v.channel
        holder.meta.text = listOfNotNull(
            if (v.isLive) "LIVE" else v.duration,
            v.views,
            v.published,
        ).joinToString(" · ")
        holder.thumb.setImageResource(android.R.color.darker_gray)
        ThumbnailLoader.load(v.thumbnail, holder.thumb)
        holder.itemView.setOnClickListener { onClick(v) }
    }

    override fun getItemCount(): Int = videos.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val thumb: ImageView = view.findViewById(R.id.thumb)
        val title: TextView = view.findViewById(R.id.title)
        val channel: TextView = view.findViewById(R.id.channel)
        val meta: TextView = view.findViewById(R.id.meta)
    }
}

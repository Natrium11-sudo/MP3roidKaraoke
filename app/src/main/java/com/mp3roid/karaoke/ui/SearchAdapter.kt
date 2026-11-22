package com.mp3roid.karaoke.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.TextView
import com.mp3roid.karaoke.R
import com.mp3roid.karaoke.data.VideoItem

class SearchAdapter(
    private val context: Context,
    private val onClick: (VideoItem) -> Unit
) : BaseAdapter() {

    private val items = mutableListOf<VideoItem>()

    fun clear() {
        items.clear()
        notifyDataSetChanged()
    }

    fun setData(newItems: List<VideoItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size
    override fun getItem(position: Int): VideoItem? = items.getOrNull(position)
    override fun getItemId(position: Int): Long = position.toLong()
    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val view = convertView ?: LayoutInflater.from(context).inflate(R.layout.item_video, parent, false)
        val item = items[position]
        val thumb = view.findViewById<ImageView>(R.id.thumbImage)
        val title = view.findViewById<TextView>(R.id.titleText)
        val channel = view.findViewById<TextView>(R.id.channelText)
        title.text = item.title
        channel.text = item.channel
        thumb.setImageResource(android.R.drawable.ic_menu_gallery)
        loadImage(thumb, item.thumbnailUrl)
        view.setOnClickListener { onClick(item) }
        return view
    }

    private fun loadImage(imageView: ImageView, url: String) {
        if (url.isBlank()) return
        Thread {
            try {
                val bmp = android.graphics.BitmapFactory.decodeStream(java.net.URL(url).openStream())
                imageView.post { imageView.setImageBitmap(bmp) }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }.start()
    }
}
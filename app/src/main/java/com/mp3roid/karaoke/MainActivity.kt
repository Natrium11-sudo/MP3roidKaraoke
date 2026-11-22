package com.mp3roid.karaoke

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import com.mp3roid.karaoke.data.VideoItem
import com.mp3roid.karaoke.extractor.ExtractorManager
import com.mp3roid.karaoke.ui.SearchAdapter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : Activity() {

    private lateinit var searchInput: EditText
    private lateinit var searchButton: ImageButton
    private lateinit var micButton: ImageButton
    private lateinit var resultsGrid: GridView
    private lateinit var progressBar: ProgressBar
    private lateinit var emptyText: TextView

    private val adapter = SearchAdapter(this) { item -> openPlayer(item) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        searchInput = findViewById(R.id.searchInput)
        searchButton = findViewById(R.id.searchButton)
        micButton = findViewById(R.id.micButton)
        resultsGrid = findViewById(R.id.resultsGrid)
        progressBar = findViewById(R.id.progressBar)
        emptyText = findViewById(R.id.emptyText)

        resultsGrid.adapter = adapter
        resultsGrid.onItemClickListener = AdapterView.OnItemClickListener { _, _, position, _ ->
            adapter.getItem(position)?.let { openPlayer(it) }
        }

        searchButton.setOnClickListener { doSearch() }
        micButton.setOnClickListener { doSearch() }
        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch()
                true
            } else false
        }
    }

    private fun doSearch() {
        val q = searchInput.text.toString().trim()
        if (q.isEmpty()) return
        progressBar.visibility = View.VISIBLE
        emptyText.visibility = View.GONE
        adapter.clear()
        scope.launch {
            val results = withContext(Dispatchers.IO) {
                ExtractorManager.search(q)
            }
            progressBar.visibility = View.GONE
            adapter.setData(results)
            emptyText.visibility = if (results.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun openPlayer(item: VideoItem) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_VIDEO_ID, item.videoId)
            putExtra(PlayerActivity.EXTRA_TITLE, item.title)
        }
        startActivity(intent)
    }
}
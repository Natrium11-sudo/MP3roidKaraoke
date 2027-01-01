package com.mp3roid.karaoke.tv

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import com.mp3roid.karaoke.data.VideoItem
import com.mp3roid.karaoke.extractor.ExtractorManager
import com.mp3roid.karaoke.pairing.PairingProtocol
import com.mp3roid.karaoke.queue.QueueSnapshot
import com.mp3roid.karaoke.queue.toQueueItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TvMainActivity : Activity() {

    private lateinit var pairingText: TextView
    private lateinit var searchInput: EditText
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var resultsList: ListView
    private lateinit var queueList: ListView

    private val resultAdapter = SongAdapter()
    private val queueAdapter = SongAdapter()
    private val results = mutableListOf<VideoItem>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var service: TvQueueService? = null
    private var bound = false
    private var lastSnapshot: QueueSnapshot? = null

    private val stateListener: (QueueSnapshot) -> Unit = { snapshot ->
        lastSnapshot = snapshot
        renderQueue(snapshot)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val svc = (binder as? TvQueueService.LocalBinder)?.getService() ?: return
            service = svc
            bound = true
            svc.addStateListener(stateListener)
            renderPairing(svc)
            renderQueue(svc.state())
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            bound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_tv_main)

        pairingText = findViewById(R.id.pairingText)
        searchInput = findViewById(R.id.searchInput)
        statusText = findViewById(R.id.statusText)
        progressBar = findViewById(R.id.progressBar)
        resultsList = findViewById(R.id.resultsList)
        queueList = findViewById(R.id.queueList)

        resultsList.adapter = resultAdapter
        queueList.adapter = queueAdapter

        resultsList.setOnItemClickListener { _, _, position, _ ->
            val item = results.getOrNull(position) ?: return@setOnItemClickListener
            service?.enqueue(item.toQueueItem())
            statusText.text = getString(R.string.added_to_queue, item.title)
        }

        queueList.setOnItemClickListener { _, _, position, _ ->
            val svc = service ?: return@setOnItemClickListener
            svc.action(PairingProtocol.ACTION_PLAY_INDEX, position)
            openPlayer()
        }

        findViewById<Button>(R.id.searchButton).setOnClickListener { doSearch() }
        findViewById<Button>(R.id.prevButton).setOnClickListener {
            service?.action(PairingProtocol.ACTION_PREVIOUS, -1)
        }
        findViewById<Button>(R.id.nextButton).setOnClickListener {
            service?.action(PairingProtocol.ACTION_NEXT, -1)
        }
        findViewById<Button>(R.id.playButton).setOnClickListener { openPlayer() }
        findViewById<Button>(R.id.removeButton).setOnClickListener {
            val svc = service ?: return@setOnClickListener
            val index = svc.state().currentIndex
            if (index >= 0) {
                svc.action(PairingProtocol.ACTION_REMOVE, index)
                statusText.text = getString(R.string.queue_removed)
            }
        }
        findViewById<Button>(R.id.clearButton).setOnClickListener {
            service?.action(PairingProtocol.ACTION_CLEAR, -1)
        }

        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch()
                true
            } else false
        }
        searchInput.setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(searchInput, 0)
        }
        searchInput.requestFocus()
        statusText.text = getString(R.string.nothing_playing)
    }

    override fun onStart() {
        super.onStart()
        val intent = Intent(this, TvQueueService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }

    override fun onStop() {
        super.onStop()
        if (bound) {
            service?.removeStateListener(stateListener)
            unbindService(connection)
            bound = false
            service = null
        }
    }

    private fun renderPairing(svc: TvQueueService) {
        val ip = svc.localIpAddress()
        if (svc.serverError != null) {
            pairingText.text = getString(
                R.string.pairing_error, ip, svc.serverPort, svc.pairingCode(), svc.serverError ?: ""
            )
        } else {
            pairingText.text = getString(R.string.pairing_info, ip, svc.serverPort, svc.pairingCode())
        }
    }

    private fun renderQueue(snapshot: QueueSnapshot) {
        queueAdapter.setItems(snapshot.items.mapIndexed { index, item ->
            val marker = if (index == snapshot.currentIndex) "▶ " else "${index + 1}. "
            marker + item.title to (item.channel.ifBlank { "${item.durationSeconds}s" })
        })
        val current = snapshot.current
        if (current != null) {
            statusText.text = getString(R.string.now_playing, current.title)
        } else {
            statusText.text = getString(R.string.nothing_playing)
        }
    }

    private fun doSearch() {
        val q = searchInput.text.toString().trim()
        if (q.isEmpty()) return
        progressBar.visibility = View.VISIBLE
        statusText.text = getString(R.string.searching)
        resultAdapter.setItems(emptyList())
        scope.launch {
            val found = withContext(Dispatchers.IO) { ExtractorManager.search(q) }
            progressBar.visibility = View.GONE
            results.clear()
            results.addAll(found)
            resultAdapter.setItems(found.map { it.title to it.channel })
            statusText.text = if (found.isEmpty()) {
                getString(R.string.no_results)
            } else {
                getString(R.string.results_title) + ": " + found.size
            }
        }
    }

    private fun openPlayer() {
        val current = service?.state()?.current
        if (current == null) {
            statusText.text = getString(R.string.nothing_playing)
            return
        }
        val intent = Intent(this, TvPlayerActivity::class.java).apply {
            putExtra(TvPlayerActivity.EXTRA_VIDEO_ID, current.videoId)
            putExtra(TvPlayerActivity.EXTRA_TITLE, current.title)
        }
        startActivity(intent)
    }

    private class SongAdapter : BaseAdapter() {
        private val rows = mutableListOf<Pair<String, String>>()

        fun setItems(newRows: List<Pair<String, String>>) {
            rows.clear()
            rows.addAll(newRows)
            notifyDataSetChanged()
        }

        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): Any? = rows.getOrNull(position)
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView ?: LayoutInflater.from(parent?.context)
                .inflate(R.layout.item_song, parent, false)
            val (title, subtitle) = rows[position]
            view.findViewById<TextView>(R.id.titleText).text = title
            view.findViewById<TextView>(R.id.subtitleText).text = subtitle
            return view
        }
    }
}

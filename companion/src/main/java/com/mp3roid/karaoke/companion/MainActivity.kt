package com.mp3roid.karaoke.companion

import android.app.Activity
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import com.mp3roid.karaoke.data.VideoItem
import com.mp3roid.karaoke.extractor.ExtractorManager
import com.mp3roid.karaoke.pairing.CompanionClient
import com.mp3roid.karaoke.pairing.CompanionResult
import com.mp3roid.karaoke.pairing.PairingProtocol
import com.mp3roid.karaoke.queue.QueueSnapshot
import com.mp3roid.karaoke.queue.toQueueItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var hostInput: EditText
    private lateinit var portInput: EditText
    private lateinit var codeInput: EditText
    private lateinit var pairButton: Button
    private lateinit var pairStatus: TextView
    private lateinit var currentTitle: TextView
    private lateinit var searchInput: EditText
    private lateinit var statusText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var resultsList: ListView
    private lateinit var queueList: ListView

    private val client = CompanionClient()
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val resultAdapter = SongAdapter()
    private val queueAdapter = SongAdapter()
    private val results = mutableListOf<VideoItem>()
    private var snapshot: QueueSnapshot = QueueSnapshot()

    private lateinit var prefs: SharedPreferences
    private var host: String = ""
    private var port: Int = PairingProtocol.DEFAULT_PORT
    private var token: String? = null

    private val pollRunnable = object : Runnable {
        override fun run() {
            refreshState()
            mainHandler.postDelayed(this, 2000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_companion_main)

        prefs = getSharedPreferences("companion_pairing", MODE_PRIVATE)
        host = prefs.getString("host", "") ?: ""
        port = prefs.getInt("port", PairingProtocol.DEFAULT_PORT)
        token = prefs.getString("token", null)

        hostInput = findViewById(R.id.hostInput)
        portInput = findViewById(R.id.portInput)
        codeInput = findViewById(R.id.codeInput)
        pairButton = findViewById(R.id.pairButton)
        pairStatus = findViewById(R.id.pairStatus)
        currentTitle = findViewById(R.id.currentTitle)
        searchInput = findViewById(R.id.searchInput)
        statusText = findViewById(R.id.statusText)
        progressBar = findViewById(R.id.progressBar)
        resultsList = findViewById(R.id.resultsList)
        queueList = findViewById(R.id.queueList)

        resultsList.adapter = resultAdapter
        queueList.adapter = queueAdapter

        hostInput.setText(host)
        portInput.setText(port.toString())
        if (token != null) pairStatus.text = getString(R.string.paired_saved)

        pairButton.setOnClickListener { doPair() }
        codeInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                doPair()
                true
            } else false
        }

        findViewById<Button>(R.id.searchButton).setOnClickListener { doSearch() }
        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch()
                true
            } else false
        }

        resultsList.setOnItemClickListener { _, _, position, _ ->
            val item = results.getOrNull(position) ?: return@setOnItemClickListener
            addToQueue(item)
        }
        queueList.setOnItemClickListener { _, _, position, _ ->
            queueAction(PairingProtocol.ACTION_PLAY_INDEX, position)
        }
        queueList.setOnItemLongClickListener { _, _, position, _ ->
            queueAction(PairingProtocol.ACTION_REMOVE, position)
            true
        }

        findViewById<Button>(R.id.previousButton).setOnClickListener {
            queueAction(PairingProtocol.ACTION_PREVIOUS, -1)
        }
        findViewById<Button>(R.id.playPauseButton).setOnClickListener {
            queueAction(PairingProtocol.ACTION_PLAY_PAUSE, -1)
        }
        findViewById<Button>(R.id.nextButton).setOnClickListener {
            queueAction(PairingProtocol.ACTION_NEXT, -1)
        }
        findViewById<Button>(R.id.clearButton).setOnClickListener {
            queueAction(PairingProtocol.ACTION_CLEAR, -1)
        }

        renderState(snapshot)
    }

    override fun onResume() {
        super.onResume()
        mainHandler.post(pollRunnable)
    }

    override fun onPause() {
        super.onPause()
        mainHandler.removeCallbacks(pollRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
        scope.cancel()
    }

    private fun doPair() {
        val newHost = hostInput.text.toString().trim()
        val newPort = portInput.text.toString().trim().toIntOrNull()
        val code = codeInput.text.toString().trim()
        if (newHost.isEmpty() || newPort == null || newPort !in 1..65535) {
            pairStatus.text = getString(R.string.pair_invalid_input)
            return
        }
        if (code.isEmpty()) {
            pairStatus.text = getString(R.string.pair_need_code)
            return
        }
        pairButton.isEnabled = false
        pairStatus.text = getString(R.string.pairing)
        executor.execute {
            val result = client.pair(newHost, newPort, code)
            runOnUiThread {
                pairButton.isEnabled = true
                if (result.ok && result.token != null) {
                    host = newHost
                    port = newPort
                    token = result.token
                    prefs.edit()
                        .putString("host", host)
                        .putInt("port", port)
                        .putString("token", token)
                        .apply()
                    pairStatus.text = getString(R.string.paired_ok)
                    codeInput.setText("")
                    refreshState()
                } else {
                    pairStatus.text = getString(R.string.paired_failed, result.error ?: "")
                }
            }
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
                getString(R.string.results_count, found.size)
            }
        }
    }

    private fun addToQueue(item: VideoItem) {
        val currentToken = token
        if (currentToken == null) {
            statusText.text = getString(R.string.not_paired)
            return
        }
        statusText.text = getString(R.string.adding, item.title)
        executor.execute {
            val result = client.enqueue(host, port, currentToken, item.toQueueItem())
            runOnUiThread {
                handleResult(result) {
                    statusText.text = getString(R.string.added, item.title)
                }
            }
        }
    }

    private fun queueAction(action: String, index: Int) {
        val currentToken = token ?: run {
            statusText.text = getString(R.string.not_paired)
            return
        }
        executor.execute {
            val result = client.action(host, port, currentToken, action, index)
            runOnUiThread { handleResult(result) { statusText.text = getString(R.string.command_sent) } }
        }
    }

    private fun refreshState() {
        val currentToken = token ?: return
        if (host.isBlank()) return
        executor.execute {
            val result = client.state(host, port, currentToken)
            runOnUiThread { handleResult(result) {} }
        }
    }

    private fun handleResult(result: CompanionResult, onOk: () -> Unit) {
        if (result.ok) {
            result.state?.let {
                snapshot = it
                renderState(it)
            }
            onOk()
        } else {
            val error = result.error ?: ""
            if (error.contains("Nicht gekoppelt")) {
                token = null
                prefs.edit().remove("token").apply()
                pairStatus.text = getString(R.string.pair_expired)
            }
            statusText.text = getString(R.string.request_failed, error)
        }
    }

    private fun renderState(state: QueueSnapshot) {
        val current = state.current
        if (current != null) {
            val status = if (state.paused) getString(R.string.status_paused) else getString(R.string.status_playing)
            currentTitle.text = getString(R.string.current_title, current.title, status)
        } else {
            currentTitle.text = getString(R.string.current_none)
        }
        queueAdapter.setItems(state.items.mapIndexed { index, item ->
            val marker = if (index == state.currentIndex) "▶ " else "${index + 1}. "
            marker + item.title to (item.channel.ifBlank { "${item.durationSeconds}s" })
        })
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

package com.phunguyen.m3uplayer

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/** League list on the left, matches of the focused league on the right. */
class MainActivity : Activity() {

    private enum class NavType { ALL, GROUP, RELOAD, SETTINGS }

    private class Nav(val type: NavType, val label: String, val group: String? = null)

    private val io = Executors.newSingleThreadExecutor()

    private lateinit var titleView: TextView
    private lateinit var statusView: TextView
    private lateinit var emptyView: TextView
    private lateinit var groupsView: RecyclerView
    private lateinit var matchesView: RecyclerView

    private val groupAdapter = GroupAdapter()
    private val matchAdapter = MatchAdapter()

    private var all: List<Match> = emptyList()
    private var shown: List<Match> = emptyList()
    private var navs: List<Nav> = emptyList()
    private var selectedNav = 0
    private var selectedGroup: String? = null
    private var focusedMatchKey: String? = null

    private var loadedUrl: String? = null
    private var renderedText: String? = null
    private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        titleView = findViewById(R.id.title)
        statusView = findViewById(R.id.status)
        emptyView = findViewById(R.id.empty)
        groupsView = findViewById(R.id.groups)
        matchesView = findViewById(R.id.matches)

        groupsView.layoutManager = LinearLayoutManager(this)
        groupsView.itemAnimator = null
        groupsView.adapter = groupAdapter
        matchesView.layoutManager = LinearLayoutManager(this)
        matchesView.itemAnimator = null
        matchesView.adapter = matchAdapter
    }

    /** Runs on app open and every time we come back from the player or settings. */
    override fun onStart() {
        super.onStart()
        load()
    }

    override fun onDestroy() {
        super.onDestroy()
        io.shutdownNow()
    }

    private fun load() {
        val playlist = Store.active(this)
        if (playlist == null) {
            titleView.text = "M3U Player"
            statusView.text = ""
            loadedUrl = null
            renderedText = null
            render("")
            emptyView.text = "Chưa có link nào. Vào Cài đặt để thêm."
            return
        }
        titleView.text = playlist.name
        val url = playlist.url
        if (url != loadedUrl) {
            loadedUrl = url
            renderedText = null
            selectedGroup = null
            focusedMatchKey = null
            render(Store.readCache(this, url) ?: "")
        }
        statusView.text = "Đang tải…"
        loading = true
        updateEmpty()
        io.execute {
            val result = runCatching { Net.fetch(url) }
            result.onSuccess { Store.writeCache(applicationContext, url, it) }
            runOnUiThread {
                if (isDestroyed || url != loadedUrl) return@runOnUiThread
                loading = false
                result.onSuccess {
                    render(it)
                    val now = SimpleDateFormat("HH:mm", Locale.US).format(Date())
                    statusView.text = "Cập nhật lúc $now"
                }.onFailure {
                    statusView.text = "Không tải được danh sách: " + (it.message ?: it.javaClass.simpleName)
                }
                updateEmpty()
            }
        }
    }

    private fun render(text: String) {
        if (text == renderedText) return
        renderedText = text
        all = M3u.parse(text)

        val counts = LinkedHashMap<String, Int>()
        for (m in all) counts[m.group] = (counts[m.group] ?: 0) + 1

        val list = ArrayList<Nav>()
        list.add(Nav(NavType.ALL, "Tất cả (${all.size})"))
        for ((group, count) in counts) list.add(Nav(NavType.GROUP, "$group ($count)", group))
        list.add(Nav(NavType.RELOAD, "Tải lại"))
        list.add(Nav(NavType.SETTINGS, "Cài đặt"))
        navs = list

        if (selectedGroup != null && !counts.containsKey(selectedGroup)) selectedGroup = null
        selectedNav = if (selectedGroup == null) 0 else navs.indexOfFirst { it.group == selectedGroup }

        val restoreKey = focusedMatchKey
        groupAdapter.notifyDataSetChanged()
        applyFilter()
        restoreFocus(restoreKey)
    }

    private fun applyFilter() {
        val group = selectedGroup
        shown = if (group == null) all else all.filter { it.group == group }
        matchAdapter.notifyDataSetChanged()
        updateEmpty()
    }

    private fun updateEmpty() {
        emptyView.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        emptyView.text = if (loading) "Đang tải danh sách…" else "Không có trận nào."
    }

    private fun restoreFocus(matchKey: String?) {
        val index = if (matchKey == null) -1 else shown.indexOfFirst { it.key == matchKey }
        if (index >= 0) {
            matchesView.scrollToPosition(index)
            matchesView.post {
                val view = matchesView.findViewHolderForAdapterPosition(index)?.itemView
                if (view != null) view.requestFocus() else focusSelectedNav()
            }
        } else {
            focusSelectedNav()
        }
    }

    private fun focusSelectedNav() {
        groupsView.scrollToPosition(selectedNav)
        groupsView.post {
            groupsView.findViewHolderForAdapterPosition(selectedNav)?.itemView?.requestFocus()
        }
    }

    private fun focusFirstMatch(): Boolean {
        val view = matchesView.getChildAt(0) ?: return false
        return view.requestFocus()
    }

    private fun onNavFocused(position: Int) {
        focusedMatchKey = null
        val nav = navs.getOrNull(position) ?: return
        if (nav.type != NavType.ALL && nav.type != NavType.GROUP) return
        if (position == selectedNav) return
        selectedNav = position
        selectedGroup = nav.group
        applyFilter()
        matchesView.scrollToPosition(0)
        for (i in 0 until groupsView.childCount) {
            val child = groupsView.getChildAt(i)
            child.isActivated = groupsView.getChildAdapterPosition(child) == selectedNav
        }
    }

    private fun onNavClicked(position: Int) {
        when (navs.getOrNull(position)?.type) {
            NavType.RELOAD -> load()
            NavType.SETTINGS -> startActivity(Intent(this, SettingsActivity::class.java))
            NavType.ALL, NavType.GROUP -> focusFirstMatch()
            null -> Unit
        }
    }

    private fun onMatchClicked(match: Match) {
        if (match.streams.size == 1) {
            play(match, 0)
            return
        }
        val labels = match.streams.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(match.title)
            .setItems(labels) { _, which -> play(match, which) }
            .show()
    }

    private fun play(match: Match, index: Int) {
        startActivity(
            Intent(this, PlayerActivity::class.java)
                .putExtra(PlayerActivity.EXTRA_TITLE, match.title)
                .putExtra(PlayerActivity.EXTRA_KEY, match.key)
                .putExtra(PlayerActivity.EXTRA_PLAYLIST_URL, loadedUrl)
                .putExtra(PlayerActivity.EXTRA_STREAMS, ArrayList(match.streams))
                .putExtra(PlayerActivity.EXTRA_INDEX, index)
        )
    }

    private inner class GroupAdapter : RecyclerView.Adapter<GroupAdapter.Holder>() {
        inner class Holder(val text: TextView) : RecyclerView.ViewHolder(text)

        override fun getItemCount() = navs.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_group, parent, false) as TextView
            val holder = Holder(view)
            view.setOnFocusChangeListener { _, hasFocus ->
                val pos = holder.adapterPosition
                if (hasFocus && pos != RecyclerView.NO_POSITION) onNavFocused(pos)
            }
            view.setOnClickListener {
                val pos = holder.adapterPosition
                if (pos != RecyclerView.NO_POSITION) onNavClicked(pos)
            }
            view.setOnKeyListener { _, keyCode, event ->
                keyCode == KeyEvent.KEYCODE_DPAD_RIGHT &&
                    event.action == KeyEvent.ACTION_DOWN &&
                    (focusFirstMatch() || true)
            }
            return holder
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.text.text = navs[position].label
            holder.text.isActivated = position == selectedNav
        }
    }

    private inner class MatchAdapter : RecyclerView.Adapter<MatchAdapter.Holder>() {
        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val logo: ImageView = view.findViewById(R.id.logo)
            val time: TextView = view.findViewById(R.id.time)
            val name: TextView = view.findViewById(R.id.name)
            val sub: TextView = view.findViewById(R.id.sub)
        }

        override fun getItemCount() = shown.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_match, parent, false)
            val holder = Holder(view)
            view.setOnFocusChangeListener { _, hasFocus ->
                val match = shown.getOrNull(holder.adapterPosition)
                if (hasFocus && match != null) focusedMatchKey = match.key
            }
            view.setOnClickListener {
                shown.getOrNull(holder.adapterPosition)?.let { onMatchClicked(it) }
            }
            view.setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && event.action == KeyEvent.ACTION_DOWN) {
                    focusSelectedNav()
                    true
                } else {
                    false
                }
            }
            return holder
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val match = shown[position]
            holder.name.text = match.title
            holder.time.text = match.time?.replace(' ', '\n') ?: ""
            val count = match.streams.size
            holder.sub.text = if (count > 1) "${match.group} · $count BLV" else match.group
            holder.logo.load(match.logo)
        }
    }
}

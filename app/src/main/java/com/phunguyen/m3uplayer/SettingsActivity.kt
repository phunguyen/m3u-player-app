package com.phunguyen.m3uplayer

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SimpleAdapter
import android.widget.TextView
import android.widget.Toast

/** Add, edit, delete playlist links and choose which one is in use. */
class SettingsActivity : Activity() {

    private lateinit var listView: ListView
    private var playlists: MutableList<Playlist> = mutableListOf()
    private var active = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (40 * resources.displayMetrics.density).toInt()

        val header = TextView(this)
        header.text = "Cài đặt · Danh sách link M3U"
        header.textSize = 22f
        header.setTextColor(getColor(R.color.text))
        header.setPadding(0, 0, 0, pad / 3)

        listView = ListView(this)
        listView.setOnItemClickListener { _, _, position, _ ->
            if (position < playlists.size) showActions(position) else showEditor(-1)
        }

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(pad, pad / 2, pad, pad / 2)
        root.addView(header)
        root.addView(listView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        playlists = Store.playlists(this)
        active = Store.activeIndex(this).coerceIn(0, maxOf(0, playlists.size - 1))
        refresh()
    }

    private fun refresh() {
        val rows = ArrayList<Map<String, String>>()
        playlists.forEachIndexed { i, p ->
            rows.add(mapOf("a" to (if (i == active) "[Đang dùng] " else "") + p.name, "b" to p.url))
        }
        rows.add(mapOf("a" to "+ Thêm link", "b" to "Thêm một danh sách M3U mới"))
        val position = listView.selectedItemPosition
        listView.adapter = SimpleAdapter(
            this, rows, android.R.layout.simple_list_item_2,
            arrayOf("a", "b"), intArrayOf(android.R.id.text1, android.R.id.text2)
        )
        if (position in 0 until rows.size) listView.setSelection(position)
    }

    private fun persist() {
        active = active.coerceIn(0, maxOf(0, playlists.size - 1))
        Store.save(this, playlists, active)
        refresh()
    }

    private fun showActions(position: Int) {
        val playlist = playlists[position]
        AlertDialog.Builder(this)
            .setTitle(playlist.name)
            .setItems(arrayOf("Dùng link này", "Sửa", "Xóa")) { _, which ->
                when (which) {
                    0 -> {
                        active = position
                        persist()
                        finish()
                    }
                    1 -> showEditor(position)
                    2 -> confirmDelete(position)
                }
            }
            .show()
    }

    private fun confirmDelete(position: Int) {
        AlertDialog.Builder(this)
            .setMessage("Xóa \"${playlists[position].name}\"?")
            .setPositiveButton("Xóa") { _, _ ->
                playlists.removeAt(position)
                if (position < active) active--
                persist()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    /** position = -1 adds a new link. */
    private fun showEditor(position: Int) {
        val current = playlists.getOrNull(position)
        val pad = (20 * resources.displayMetrics.density).toInt()

        val nameInput = EditText(this)
        nameInput.hint = "Tên (ví dụ: Socolive)"
        nameInput.setSingleLine()
        nameInput.setText(current?.name ?: "")

        val urlInput = EditText(this)
        urlInput.hint = "https://…/playlist.m3u"
        urlInput.setSingleLine()
        urlInput.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        urlInput.setText(current?.url ?: "https://")

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(pad, pad / 2, pad, 0)
        box.addView(nameInput)
        box.addView(urlInput)

        AlertDialog.Builder(this)
            .setTitle(if (current == null) "Thêm link" else "Sửa link")
            .setView(box)
            .setPositiveButton("Lưu") { _, _ ->
                val url = urlInput.text.toString().trim()
                if (!url.startsWith("http://") && !url.startsWith("https://") || url.length < 12) {
                    Toast.makeText(this, "Link phải bắt đầu bằng http:// hoặc https://", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val name = nameInput.text.toString().trim().ifEmpty { "Danh sách ${playlists.size + 1}" }
                if (current == null) playlists.add(Playlist(name, url)) else playlists[position] = Playlist(name, url)
                persist()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }
}

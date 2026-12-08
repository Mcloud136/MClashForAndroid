package cn.mcloud.mclash.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import androidx.fragment.app.Fragment
import cn.mcloud.mclash.R
import cn.mcloud.mclash.service.IMclashCore
import cn.mcloud.mclash.service.MclashCoreService
import org.json.JSONObject
import kotlin.concurrent.thread

class ProxiesFragment : Fragment(R.layout.fragment_proxies) {
    private var core: IMclashCore? = null
    private var bound = false
    private var groups: List<JSONObject> = emptyList()
    private var members: List<String> = emptyList()
    private var health: Map<String, Int> = emptyMap()
    private var groupIndex = 0

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            core = IMclashCore.Stub.asInterface(service)
            load()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            core = null
        }
    }

    override fun onStart() {
        super.onStart()
        bound = requireContext().bindService(
            Intent(requireContext(), MclashCoreService::class.java),
            connection,
            Context.BIND_AUTO_CREATE,
        )
    }

    override fun onStop() {
        if (bound) {
            requireContext().unbindService(connection)
            bound = false
        }
        core = null
        super.onStop()
    }

    private fun load() {
        val service = core ?: return
        thread {
            val result = runCatching { service.nodes() }.getOrNull().orEmpty()
            val root = runCatching { JSONObject(result) }.getOrNull()
            val ok = root?.optBoolean("ok", false) == true
            val list = mutableListOf<JSONObject>()
            val array = root?.optJSONArray("groups")
            if (ok && array != null) {
                for (i in 0 until array.length()) {
                    array.optJSONObject(i)?.let { list.add(it) }
                }
            }
            val healthMap = mutableMapOf<String, Int>()
            val nodes = root?.optJSONArray("nodes")
            if (ok && nodes != null) {
                for (i in 0 until nodes.length()) {
                    val node = nodes.optJSONObject(i) ?: continue
                    if (node.has("health_ms")) {
                        healthMap[node.optString("name")] = node.optInt("health_ms")
                    }
                }
            }
            Log.i("MCLASH_TEST", "proxies_loaded ok=$ok groups=${list.size}")
            activity?.runOnUiThread {
                groups = list
                health = healthMap
                groupIndex = groupIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0))
                bindGroups()
            }
        }
    }

    private fun bindGroups() {
        val view = view ?: return
        val spinner = view.findViewById<Spinner>(R.id.group_spinner)
        val status = view.findViewById<TextView>(R.id.proxies_status)
        if (groups.isEmpty()) {
            status.text = getString(R.string.proxies_empty)
            spinner.adapter = null
            return
        }
        val labels = groups.map { it.optString("name") }
        spinner.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, labels)
        spinner.setSelection(groupIndex, false)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                selection: View?,
                position: Int,
                id: Long,
            ) {
                groupIndex = position
                bindNodes()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        bindNodes()
    }

    private fun bindNodes() {
        val view = view ?: return
        val list = view.findViewById<ListView>(R.id.node_list)
        val status = view.findViewById<TextView>(R.id.proxies_status)
        val group = groups.getOrNull(groupIndex) ?: return
        val selected = group.optString("selected")
        val array = group.optJSONArray("members")
        val items = mutableListOf<String>()
        if (array != null) {
            for (i in 0 until array.length()) {
                items.add(array.optString(i))
            }
        }
        members = items
        val rows = items.map { name ->
            val mark = if (name == selected) "● " else "○ "
            val ms = health[name]
            mark + name + if (ms != null) "  ${ms}ms" else ""
        }
        list.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, rows)
        Log.i(
            "MCLASH_TEST",
            "proxies_bound group_index=$groupIndex selected_index=${items.indexOf(selected)} members=${items.size}",
        )
        list.onItemClickListener = AdapterView.OnItemClickListener { _, _, position, _ ->
            val name = members.getOrNull(position) ?: return@OnItemClickListener
            select(group.optString("name"), position, name)
        }
        status.text = getString(R.string.proxies_group, group.optString("name"), selected)
    }

    private fun select(group: String, index: Int, name: String) {
        val service = core ?: return
        thread {
            val result = runCatching { service.selectNode(group, name) }.getOrNull().orEmpty()
            val ok = runCatching { JSONObject(result).optBoolean("ok", false) }.getOrDefault(false)
            Log.i("MCLASH_TEST", "proxies_select ok=$ok index=$index")
            if (ok) {
                load()
            } else {
                activity?.runOnUiThread {
                    view?.findViewById<TextView>(R.id.proxies_status)
                        ?.text = getString(R.string.proxies_select_failed)
                }
            }
        }
    }
}

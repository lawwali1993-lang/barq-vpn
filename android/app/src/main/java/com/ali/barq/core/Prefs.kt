package com.ali.barq.core

import android.content.Context
import android.content.SharedPreferences
import com.ali.barq.data.ConfigBuilder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** App settings (SharedPreferences) exposed as a StateFlow snapshot for Compose. */
object Prefs {
    private lateinit var sp: SharedPreferences

    data class Snapshot(
        val selection: String,
        val groupSize: Int,
        val remoteDns: String,
        val ipv6: Boolean,
        val bypassLan: Boolean,
        val bypassIraq: Boolean,
        val tlsFragment: Boolean,
        val blockQuic: Boolean,
        val blockAds: Boolean,
        val perAppMode: String,
        val perAppList: Set<String>,
        val autoBoot: Boolean,
        val freeEnabled: Boolean,
        val warpEndpoint: String,
    )

    private val _state = MutableStateFlow(Snapshot("free:auto", 25, "cloudflare", false, true, false, false, false, false, "off", emptySet(), false, true, "auto"))
    val state: StateFlow<Snapshot> get() = _state

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("barq", Context.MODE_PRIVATE)
        refresh()
    }

    private fun refresh() {
        _state.value = Snapshot(
            selection = sp.getString("selection", "free:auto") ?: "free:auto",
            groupSize = sp.getInt("groupSize", 25),
            remoteDns = sp.getString("remoteDns", "cloudflare") ?: "cloudflare",
            ipv6 = sp.getBoolean("ipv6", false),
            bypassLan = sp.getBoolean("bypassLan", true),
            bypassIraq = sp.getBoolean("bypassIraq", false),
            tlsFragment = sp.getBoolean("tlsFragment", false),
            blockQuic = sp.getBoolean("blockQuic", false),
            blockAds = sp.getBoolean("blockAds", false),
            perAppMode = sp.getString("perAppMode", "off") ?: "off",
            perAppList = sp.getStringSet("perAppList", emptySet())?.toSet() ?: emptySet(),
            autoBoot = sp.getBoolean("autoBoot", false),
            freeEnabled = sp.getBoolean("freeEnabled", true),
            warpEndpoint = sp.getString("warpEndpoint", "auto") ?: "auto",
        )
    }

    val s: Snapshot get() = _state.value

    fun edit(block: SharedPreferences.Editor.() -> Unit) {
        sp.edit().apply(block).apply()
        refresh()
    }

    fun setSelection(v: String) = edit { putString("selection", v) }

    fun getString(key: String, def: String = ""): String = sp.getString(key, def) ?: def
    fun putString(key: String, v: String) = sp.edit().putString(key, v).apply()
    fun getLong(key: String, def: Long = 0L): Long = sp.getLong(key, def)
    fun putLong(key: String, v: Long) = sp.edit().putLong(key, v).apply()
    fun getInt(key: String, def: Int = 0): Int = sp.getInt(key, def)
    fun putInt(key: String, v: Int) = sp.edit().putInt(key, v).apply()

    fun coreOptions(): ConfigBuilder.Options = s.let {
        ConfigBuilder.Options(
            remoteDns = it.remoteDns,
            ipv6 = it.ipv6,
            bypassLan = it.bypassLan,
            bypassIraq = it.bypassIraq,
            tlsFragment = it.tlsFragment,
            blockQuic = it.blockQuic,
            blockAds = it.blockAds,
            logLevel = if (com.ali.barq.BuildConfig.E2E) "info" else "warn",
        )
    }
}

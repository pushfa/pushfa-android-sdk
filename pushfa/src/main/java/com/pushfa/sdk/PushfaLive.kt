package com.pushfa.sdk

import android.content.Context
import android.content.SharedPreferences
import androidx.core.app.NotificationManagerCompat
import com.pushfa.sdk.internal.LiveRenderer
import com.pushfa.sdk.internal.PushfaReportWorker
import org.json.JSONObject

/** Displays activities delivered through the SDK's verified Pushfa message flow. */
internal object PushfaLive {
    private fun store(context: Context, config: PushfaConfig): SharedPreferences =
        context.getSharedPreferences("pushfa_live_" + android.net.Uri.encode(config.apiPublicKey), Context.MODE_PRIVATE)

    private fun now() = System.currentTimeMillis() / 1000

    @Synchronized
    fun cleanStorage(context: Context, config: PushfaConfig) {
        val prefs = store(context, config)
        val editor = prefs.edit().remove("catalog")
        for ((key, value) in prefs.all) {
            if (key.startsWith("local:")) {
                NotificationManagerCompat.from(context).cancel(tag(config, key), LIVE_ID)
                editor.remove(key)
            } else if (key.startsWith("remote:") && value is String &&
                runCatching { JSONObject(value).getLong("expires") }.getOrDefault(0L) <= now()) {
                editor.remove(key)
            }
        }
        editor.apply()
    }

    // Only called after verification of the signed raw map. Keep a tombstone
    // through the original expiry so a delayed update cannot reopen a closed card.
    @JvmSynthetic
    @Synchronized
    fun receive(ctx: Context, config: PushfaConfig, message: PushfaMessage): Boolean {
        if (message.rawData["pushfaApiPublicKey"] != config.apiPublicKey) return false
        return runCatching {
            val state = JSONObject(message.rawData.getValue("pushfa_live"))
            val key = "remote:" + state.getString("id")
            val prefs = store(ctx, config)
            val previous = JSONObject(prefs.getString(key, "{}") ?: "{}")
            val revision = state.getLong("revision")
            if (state.getLong("expires") <= now() || revision <= previous.optLong("revision")
                || revision < previous.optLong("pending")) return false
            if (state.getString("op") == "cancel") {
                // A cancellation is a tombstone only and never sends an ACK.
                NotificationManagerCompat.from(ctx).cancel(tag(config, key), LIVE_ID)
                prefs.edit().putString(key, state.toString()).apply()
                return true
            }
            val shown = display(ctx, config, prefs, key, state, message)
            if (!shown) {
                // A failed display permits a retry of this snapshot, never an older one.
                if (state.getString("op") == "end") {
                    NotificationManagerCompat.from(ctx).cancel(tag(config, key), LIVE_ID)
                    previous.put("revision", revision)
                } else {
                    previous.put("pending", revision)
                }
                prefs.edit().putString(key, previous.put("expires", state.getLong("expires")).toString()).apply()
            }
            shown
        }.getOrDefault(false)
    }

    private fun tag(config: PushfaConfig, key: String) = "pushfa:live:" + config.apiPublicKey + ":" + key

    private fun display(
        ctx: Context, config: PushfaConfig, prefs: SharedPreferences, key: String,
        state: JSONObject, message: PushfaMessage,
    ): Boolean {
        val tag = tag(config, key)
        val expires = state.getLong("expires")
        if (expires <= now()) return false
        LiveRenderer.post(ctx, config, state, message, tag) ?: return false
        val saved = JSONObject().put("revision", state.getLong("revision")).put("expires", expires)
        prefs.edit().putString(key, saved.toString()).apply()
        runCatching { PushfaReportWorker.enqueueDelivery(ctx, message.deliveryAckUrl, message.id) }
        return true
    }

    const val LIVE_ID = -39001
}

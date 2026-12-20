package com.pushfa.sdk.internal

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.pushfa.sdk.Pushfa
import com.pushfa.sdk.PushfaConfig
import com.pushfa.sdk.PushfaLive
import com.pushfa.sdk.PushfaMessage
import com.pushfa.sdk.R
import org.json.JSONObject

/** All layout IDs are SDK resources. Templates cannot supply classes or method names. */
internal class LiveRenderer private constructor(
    private val context: Context,
    private val state: JSONObject,
) {
    private val design = state.getJSONObject("design")
    private val values = state.optJSONObject("data") ?: JSONObject()
    private val rtl = design.optBoolean("rtl", true)
    private val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    private val accent = Color.parseColor(design.getString(if (dark) "dark_color" else "color"))
    private val item = R.id.pushfa_live_item
    private val images = mutableMapOf<String, Bitmap?>()
    private val photos = mutableMapOf<String, Bitmap?>()
    private val plates = mutableMapOf<String, Bitmap?>()
    private val charts = mutableMapOf<String, Bitmap>()
    private val imageDeadline = SystemClock.elapsedRealtime() + 1800L
    private val clockSeconds = mutableMapOf<String, Long>()

    init {
        // Clock rows need absolute anchors. Text and button labels show a snapshot in seconds.
        val now = System.currentTimeMillis() / 1000L
        for (name in listOf("compact", "expanded", "heads")) {
            val rows = design.getJSONArray(name)
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val type = row.getString("type")
                if (type != "countdown" && type != "elapsed") continue
                val field = row.getString("key")
                val delta = values.optLong(field) - now
                clockSeconds[field] = maxOf(0L, if (type == "elapsed") -delta else delta)
            }
        }
    }

    private fun text(value: String) = Regex("""\{\{(\w+)\}\}""").replace(value) {
        val key = it.groupValues[1]
        clockSeconds[key]?.toString() ?: values.optString(key, "")
    }.take(300).let { label ->
        // Keep added time (e.g. ۹۰+۳) in reading order within a Persian sentence.
        if (rtl && '+' in label) numericPlus.replace(label, "\u200E+\u200E") else label
    }

    private fun layout(id: Int) = RemoteViews(context.packageName, id)

    private fun columns(row: JSONObject, colorKey: String, color: Int) =
        layout(R.layout.pushfa_live_columns).apply {
            val cells = row.getJSONArray("cells")
            val ids = intArrayOf(R.id.pushfa_live_first, R.id.pushfa_live_second, R.id.pushfa_live_third)
            for ((index, id) in ids.withIndex()) {
                if (index >= cells.length()) {
                    setViewVisibility(id, View.GONE)
                    continue
                }
                val cell = cells.getJSONObject(if (rtl) cells.length() - index - 1 else index)
                setTextViewText(id, text(cell.getString("text")))
                setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, cell.optInt("size", 14).toFloat())
                setTextColor(id, if (cell.has(colorKey)) Color.parseColor(cell.getString(colorKey)) else color)
            }
        }

    private fun photo(row: JSONObject, field: String = "photo") = photo(values.optString(row.getString(field), ""))

    private fun photo(url: String): Bitmap? {
        if (url.isNotBlank() && url !in photos) {
            if (url !in images) images[url] = when (url) {
                // The two sample flags ship with the SDK, including for offline local activities.
                "https://pushfa.com/newsite/assets/live/argentina.png" ->
                    android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.pushfa_live_argentina)
                "https://pushfa.com/newsite/assets/live/poland.png" ->
                    android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.pushfa_live_poland)
                else -> LiveGraphics.image(url, imageDeadline)
            }
            photos[url] = images[url]?.let { LiveGraphics.photo(it) }
        }
        return photos[url]
    }

    private fun driver(row: JSONObject, color: Int) = layout(R.layout.pushfa_live_driver).apply {
        val number = text(row.getString("plate"))
        if (number !in plates) plates[number] = LiveGraphics.plate(number)
        val plate = plates[number]
        if (plate != null) {
            setImageViewBitmap(R.id.pushfa_live_plate, plate)
            setContentDescription(R.id.pushfa_live_plate, number)
        } else {
            setViewVisibility(R.id.pushfa_live_plate, View.GONE)
            setViewVisibility(R.id.pushfa_live_plate_text, View.VISIBLE)
            setTextViewText(R.id.pushfa_live_plate_text, number)
            setTextColor(R.id.pushfa_live_plate_text, color)
        }
        photo(row)?.let { setImageViewBitmap(R.id.pushfa_live_driver_photo, it) }
        setTextViewText(R.id.pushfa_live_headline, text(row.getString("headline")))
        setTextViewText(R.id.pushfa_live_detail, text(row.getString("detail")))
        setTextColor(R.id.pushfa_live_headline, color)
        setTextColor(R.id.pushfa_live_detail, color)
    }

    private fun media(row: JSONObject, color: Int) = layout(R.layout.pushfa_live_media).apply {
        val right = (row.optString("side", "start") == "start") == rtl
        val leftId = R.id.pushfa_live_photo_left
        val rightId = R.id.pushfa_live_photo_right
        setViewVisibility(if (right) leftId else rightId, View.GONE)
        photo(row)?.let { setImageViewBitmap(if (right) rightId else leftId, it) }
        val mark = if (rtl) "\u200F" else "\u200E"
        setTextViewText(R.id.pushfa_live_headline, mark + text(row.getString("headline")))
        setTextViewText(R.id.pushfa_live_detail, mark + text(row.getString("detail")))
        setTextColor(R.id.pushfa_live_headline, color)
        setTextColor(R.id.pushfa_live_detail, color)
    }

    private fun textRow(row: JSONObject, content: String, color: Int): RemoteViews {
        val align = row.optString("align", "start")
        val id = when {
            align == "center" -> R.layout.pushfa_live_center
            (align == "start") == rtl -> R.layout.pushfa_live_right
            else -> R.layout.pushfa_live_left
        }
        return layout(id).apply {
            setTextViewText(item, (if (rtl) "\u200F" else "\u200E") + content)
            setTextColor(item, color)
            setTextViewTextSize(item, TypedValue.COMPLEX_UNIT_SP, row.optInt("size", 14).toFloat())
        }
    }

    private fun scoreboard(row: JSONObject, compact: Boolean, ink: Int, timeColor: Int): RemoteViews {
        val view = layout(if (compact) R.layout.pushfa_live_scoreboard_compact else R.layout.pushfa_live_scoreboard)
        fun label(field: String) = text("{{" + row.getString(field) + "}}")
        fun team(side: String, flag: Int, name: Int, score: Int) {
            // Explicitly reset the image when Android reuses the preceding notification's views.
            val bitmap = photo(row, side + "_flag")
            if (bitmap != null) view.setImageViewBitmap(flag, bitmap)
            else view.setImageViewResource(flag, R.drawable.pushfa_live_ball)
            view.setTextViewText(name, label(side))
            view.setTextViewText(score, label(side + "_score"))
            view.setTextColor(name, ink)
            view.setTextColor(score, ink)
            view.setTextViewTextSize(score, TypedValue.COMPLEX_UNIT_SP, if (compact) 21f else 26f)
            view.setTextViewTextSize(name, TypedValue.COMPLEX_UNIT_SP, if (compact) 12f else 13f)
        }
        team(if (rtl) "away" else "home", R.id.pushfa_live_flag_left, R.id.pushfa_live_team_left, R.id.pushfa_live_score_left)
        team(if (rtl) "home" else "away", R.id.pushfa_live_flag_right, R.id.pushfa_live_team_right, R.id.pushfa_live_score_right)
        view.setTextViewText(R.id.pushfa_live_match_time, label("clock"))
        view.setTextColor(R.id.pushfa_live_match_time, timeColor)
        return view
    }

    private fun row(row: JSONObject, viewName: String): RemoteViews {
        val compact = viewName == "compact"
        val type = row.getString("type")
        val key = row.optString("key")
        val colorKey = if (dark) "dark_color" else "color"
        val ink = if (dark) Color.WHITE else Color.rgb(32, 35, 40)
        val color = if (row.has(colorKey)) Color.parseColor(row.getString(colorKey)) else ink
        val tint = if (row.has(colorKey)) color else accent
        return when (type) {
            "text" -> when (row.optString("layout")) {
                "columns" -> columns(row, colorKey, color)
                "scoreboard" -> scoreboard(row, compact, ink, tint)
                "flight" -> LiveCards.flight(context, values, viewName, ink, tint)
                "delivery" -> LiveCards.delivery(context, values, key, compact, rtl, ink, tint) { photo(it) }
                "media" -> media(row, color)
                "driver" -> driver(row, color)
                else -> textRow(row, text(row.getString("text")), color)
            }
            "image" -> layout(R.layout.pushfa_live_image).apply {
                val url = row.getString("src")
                if (url !in images) {
                    images[url] = LiveGraphics.image(url, imageDeadline)
                }
                images[url]?.let { setImageViewBitmap(item, it) }
                if (!row.isNull("text")) setContentDescription(item, text(row.getString("text")))
            }
            "countdown", "elapsed" -> {
                val delta = values.optLong(key) * 1000L - System.currentTimeMillis()
                val remaining = type == "countdown"
                if (remaining && (Build.VERSION.SDK_INT < 24 || delta <= 0)) {
                    textRow(row, android.text.format.DateUtils.formatElapsedTime(maxOf(0L, delta / 1000)), color)
                } else {
                    layout(R.layout.pushfa_live_clock).apply {
                        setTextColor(item, color)
                        setChronometer(item, SystemClock.elapsedRealtime() + delta, null, true)
                        if (Build.VERSION.SDK_INT >= 24) setChronometerCountDown(item, remaining)
                    }
                }
            }
            else -> {
                val progress = values.optDouble(key, 0.0).coerceIn(0.0, 100.0)
                val chart = charts.getOrPut(row.toString()) {
                    if (type == "progress" && (row.has("marker") || row.optString("icon").isNotBlank())) {
                        val car = if (row.optString("marker") == "car") context.getDrawable(R.drawable.pushfa_live_car) else null
                        LiveGraphics.route(progress.toFloat(), rtl, tint, car, row.optString("icon", "🚗"))
                    } else {
                        LiveGraphics.chart(row, progress.toFloat(), rtl, tint, color)
                    }
                }
                val resource = when (type) {
                    "progress" -> R.layout.pushfa_live_progress
                    "ring" -> R.layout.pushfa_live_image
                    else -> R.layout.pushfa_live_chart
                }
                layout(resource).apply {
                    setImageViewBitmap(item, chart)
                    setContentDescription(item, progress.toInt().toString() + "%")
                }
            }
        }
    }

    private fun view(name: String): RemoteViews = layout(R.layout.pushfa_live_root).apply {
        removeAllViews(R.id.pushfa_live_rows)
        val rows = design.getJSONArray(name)
        for (i in 0 until rows.length()) addView(R.id.pushfa_live_rows, row(rows.getJSONObject(i), name))
    }

    @SuppressLint("MissingPermission")
    private fun show(config: PushfaConfig, message: PushfaMessage, tag: String): Long? {
        NotificationRenderer.createChannel(context, config)
        if (!Pushfa.areNotificationsEnabled(context)) return null
        if (Build.VERSION.SDK_INT >= 26 && context.getSystemService(NotificationManager::class.java)
                .getNotificationChannel(config.notificationChannelId)?.importance == NotificationManager.IMPORTANCE_NONE) return null
        val id = message.id
        fun click(action: String, url: String?) = PushfaNotificationClickActivity.pendingIntent(
            context, PushfaLive.LIVE_ID, id, message.clickAckUrl, url, action, "$tag:$id"
        )
        val op = state.getString("op")
        val dismissOnTap = op == "end" || design.optBoolean("dismiss_on_tap", false)
        val builder = NotificationCompat.Builder(context, config.notificationChannelId)
            .setSmallIcon(config.smallIconResId.takeIf { it != 0 } ?: android.R.drawable.ic_dialog_info)
            .setColor(accent)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(view("compact"))
            .setCustomBigContentView(view("expanded"))
            .setCustomHeadsUpContentView(view("heads"))
            .setContentIntent(click("body", if (design.isNull("url")) null else design.getString("url")))
            .setOngoing(!dismissOnTap)
            .setAutoCancel(dismissOnTap)
            .setOnlyAlertOnce(true)
            .setSilent(op != "start")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setShowWhen(false)
        val actions = design.optJSONArray("actions")
        for (i in 0 until (actions?.length() ?: 0)) {
            val action = actions!!.getJSONObject(i)
            val actionId = if (i == 0) "btn-left" else "btn-right"
            builder.addAction(0, text(action.getString("title")), click(actionId, action.getString("url")))
        }
        // Start the final display interval after preparing the graphics.
        val now = System.currentTimeMillis()
        val expires = state.getLong("expires") * 1000L
        val deadline = if (op == "end") minOf(expires, now + state.getLong("dismiss") * 1000L) else expires
        if (deadline <= now) return null
        builder.setTimeoutAfter(deadline - now)
        val notification = builder.build()
        if (Build.VERSION.SDK_INT < 26) notification.extras.putLong(LiveExpiryWorker.DEADLINE, deadline)
        val manager = NotificationManagerCompat.from(context)
        manager.notify(tag, PushfaLive.LIVE_ID, notification)
        if (Build.VERSION.SDK_INT < 26) {
            try {
                LiveExpiryWorker.schedule(context, tag, deadline)
            } catch (e: IllegalStateException) {
                manager.cancel(tag, PushfaLive.LIVE_ID)
                return null
            }
        }
        return deadline
    }

    companion object {
        private val numericPlus = Regex("""(?<=[0-9۰-۹٠-٩])\+(?=[0-9۰-۹٠-٩])""")

        @JvmSynthetic
        fun post(context: Context, config: PushfaConfig, state: JSONObject, message: PushfaMessage, tag: String) =
            LiveRenderer(context, state).show(config, message, tag)
    }
}

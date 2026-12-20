package com.pushfa.sdk.internal

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.widget.RemoteViews
import com.pushfa.sdk.R
import org.json.JSONObject

internal object LiveCards {
    private fun RemoteViews.label(id: Int, value: String, color: Int) {
        setTextViewText(id, value)
        setTextColor(id, color)
    }

    private fun RemoteViews.visible(id: Int, show: Boolean) =
        setViewVisibility(id, if (show) View.VISIBLE else View.GONE)

    fun flight(context: Context, data: JSONObject, view: String, ink: Int, accent: Int) =
        RemoteViews(context.packageName, R.layout.pushfa_live_flight).apply {
            val compact = view == "compact"
            val expanded = view == "expanded"
            visible(R.id.pushfa_live_header, !compact)
            visible(R.id.pushfa_live_statuses, !compact)
            visible(R.id.pushfa_live_notice, expanded)
            label(R.id.pushfa_live_flight, data.optString("flight"), ink)
            label(R.id.pushfa_live_seat, data.optString("seat"), ink)
            label(R.id.pushfa_live_origin, data.optString("origin"), ink)
            label(R.id.pushfa_live_departure, data.optString("departure"), accent)
            label(R.id.pushfa_live_arrival, data.optString("arrival"), accent)
            label(R.id.pushfa_live_destination, data.optString("destination"), ink)
            label(R.id.pushfa_live_depart_status, listOf(data.optString("terminal"), data.optString("departure_status"))
                .filter { it.isNotBlank() }.joinToString(" · "), ink)
            label(R.id.pushfa_live_arrive_status, data.optString("arrival_status"), ink)
            val gate = data.optString("gate")
            val notice = data.optString("notice")
            setTextViewText(R.id.pushfa_live_gate, if (expanded || notice.isBlank()) gate else "$gate · $notice")
            setTextViewText(R.id.pushfa_live_notice, notice)
        }

    fun delivery(
        context: Context, data: JSONObject, key: String, compact: Boolean, rtl: Boolean,
        ink: Int, accent: Int, photo: (String) -> Bitmap?,
    ): RemoteViews {
        val progress = data.optDouble(key, 0.0).coerceIn(0.0, 100.0).toFloat()
        val (title, note) = when {
            progress >= 100f -> "delivered" to "delivery_note"
            progress >= 50f -> "shipping" to "ship_note"
            else -> "preparing" to "prepare_note"
        }
        val layout = if (rtl) R.layout.pushfa_live_delivery_rtl else R.layout.pushfa_live_delivery_ltr
        return RemoteViews(context.packageName, layout).apply {
            val padding = if (compact) 0 else (6 * context.resources.displayMetrics.density).toInt()
            setViewPadding(R.id.pushfa_live_delivery, 0, padding, 0, padding)
            label(R.id.pushfa_live_order_title, data.optString(title), ink)
            label(R.id.pushfa_live_order_detail, data.optString(note), ink)
            label(R.id.pushfa_live_count_label, data.optString("count_label"), ink)
            visible(R.id.pushfa_live_order_detail, !compact)
            visible(R.id.pushfa_live_count_label, !compact)
            val ids = intArrayOf(R.id.pushfa_live_product_1, R.id.pushfa_live_product_2, R.id.pushfa_live_product_3)
            var hasProduct = false
            ids.forEachIndexed { index, id ->
                val image = photo(data.optString("item_" + (index + 1)))
                visible(id, image != null)
                if (image != null) {
                    setImageViewBitmap(id, image)
                    hasProduct = true
                }
            }
            visible(R.id.pushfa_live_products, !hasProduct)
            label(R.id.pushfa_live_products, data.optString("products", "📦"), ink)
            setImageViewBitmap(R.id.pushfa_live_timeline, timeline(context, progress, rtl, accent))
            setContentDescription(R.id.pushfa_live_timeline, progress.toInt().toString() + "%")
        }
    }

    private fun timeline(context: Context, progress: Float, rtl: Boolean, accent: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(576, 48, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = 5f
            strokeCap = Paint.Cap.ROUND
        }
        val pending = Color.rgb(171, 181, 192)
        val icons = intArrayOf(R.drawable.pushfa_live_box, R.drawable.pushfa_live_truck, R.drawable.pushfa_live_house)
        if (rtl) canvas.scale(-1f, 1f, 288f, 24f)
        icons.forEachIndexed { index, icon ->
            val x = 24 + index * 264
            if (index < 2) {
                val fraction = (progress / 50f - index).coerceIn(0f, 1f)
                paint.color = pending
                canvas.drawLine(x + 30f, 24f, x + 234f, 24f, paint)
                if (fraction > 0) {
                    paint.color = accent
                    canvas.drawLine(x + 30f, 24f, x + 30f + 204f * fraction, 24f, paint)
                }
            }
            paint.color = if (progress >= index * 50) accent else pending
            canvas.drawCircle(x.toFloat(), 24f, 21f, paint)
            context.getDrawable(icon)?.apply {
                setBounds(x - 13, 11, x + 13, 37)
                draw(canvas)
            }
        }
        return bitmap
    }
}

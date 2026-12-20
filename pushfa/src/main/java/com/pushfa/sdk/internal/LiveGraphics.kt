package com.pushfa.sdk.internal

import android.graphics.*
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.LruCache
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal object LiveGraphics {
    private val cache = LruCache<String, Bitmap>(8)
    private val separators = Regex("""[\s\p{Z}\u200c-\u200f\u202a-\u202e\u2066-\u2069–—-]""")
    private val platePattern = Regex("""(?:پلاک)?([۰-۹]{2})([آ-غف-يپچژکگی])([۰-۹]{3})(?:ایران)?([۰-۹]{2})""")

    // Physical groups, never one bidi string. Unrecognized plates stay readable as text.
    fun plate(value: String): Bitmap? {
        val normalized = buildString {
            for (c in value) append(when (c) {
                in '0'..'9' -> '۰' + (c - '0')
                in '٠'..'٩' -> '۰' + (c - '٠')
                else -> c
            })
        }
        val parts = platePattern.matchEntire(normalized.replace(separators, ""))?.groupValues ?: return null
        val bitmap = Bitmap.createBitmap(336, 84, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val ink = Color.rgb(22, 25, 31)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        canvas.drawRoundRect(2f, 2f, 334f, 82f, 9f, 9f, paint)
        paint.color = Color.rgb(22, 70, 155)
        canvas.drawRoundRect(2f, 2f, 44f, 82f, 9f, 9f, paint)
        canvas.drawRect(20f, 2f, 44f, 82f, paint)
        paint.color = Color.rgb(40, 185, 102)
        canvas.drawRect(10f, 13f, 36f, 18f, paint)
        paint.color = Color.rgb(239, 68, 68)
        canvas.drawRect(10f, 23f, 36f, 28f, paint)
        paint.color = Color.WHITE
        canvas.drawRect(10f, 18f, 36f, 23f, paint)
        fun label(text: String, x: Float, baseline: Float, size: Float, width: Float) {
            paint.textSize = size
            val measured = paint.measureText(text)
            if (measured > width) paint.textSize = size * width / measured
            canvas.drawText(text, x, baseline, paint)
        }
        label("I.R.", 23f, 54f, 12f, 36f)
        label("IRAN", 23f, 69f, 12f, 36f)
        paint.color = ink
        label(parts[1], 82f, 58f, 48f, 60f)
        label(parts[2], 144f, 56f, 48f, 48f)
        label(parts[3], 208f, 58f, 48f, 80f)
        label("ایران", 296f, 27f, 24f, 64f)
        label(parts[4], 296f, 69f, 41f, 64f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        canvas.drawLine(258f, 2f, 258f, 82f, paint)
        paint.strokeWidth = 4f
        canvas.drawRoundRect(2f, 2f, 334f, 82f, 9f, 9f, paint)
        return bitmap
    }

    fun photo(source: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val scale = 96f / minOf(source.width, source.height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate((96f - source.width * scale) / 2, (96f - source.height * scale) / 2)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(matrix) }
        }
        Canvas(result).drawCircle(48f, 48f, 48f, paint)
        return result
    }

    /** Bound both download and decoded dimensions, including on older devices. */
    fun image(url: String, deadline: Long): Bitmap? {
        cache.get(url)?.let { return it }
        if (!url.startsWith("https://") || SystemClock.elapsedRealtime() >= deadline) return null
        return runCatching {
            val connection = URL(url).openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 1200
                connection.readTimeout = 1500
                if (connection.responseCode != 200 || connection.contentLength > 262144) return null
                val bytes = connection.inputStream.use { it.takeBytes(262144, deadline) } ?: return null
                val options = BitmapFactory.Options().apply {
                    inSampleSize = 1
                    inJustDecodeBounds = true
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                if (options.outWidth !in 1..4096 || options.outHeight !in 1..4096) return null
                while (options.outWidth / options.inSampleSize > 400 ||
                    options.outHeight / options.inSampleSize > 100) {
                    options.inSampleSize *= 2
                }
                options.inJustDecodeBounds = false
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.also { cache.put(url, it) }
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }

    private fun java.io.InputStream.takeBytes(limit: Int, deadline: Long): ByteArray? {
        val bytes = ByteArray(limit + 1)
        var size = 0
        while (size <= limit && SystemClock.elapsedRealtime() < deadline) {
            val count = read(bytes, size, bytes.size - size)
            if (count < 0) return bytes.copyOf(size)
            size += count
        }
        return null
    }

    // Fit the whole vehicle at both ends of the existing 16dp progress row.
    fun route(progress: Float, rtl: Boolean, accent: Int, car: Drawable?, icon: String): Bitmap {
        val bitmap = Bitmap.createBitmap(600, 32, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val start = if (rtl) 568f else 32f
        val end = bitmap.width - start
        val position = start + (end - start) * progress / 100f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 8f
            color = Color.argb(96, 139, 149, 164)
        }
        canvas.drawLine(start, 16f, end, 16f, paint)
        paint.color = accent
        canvas.drawLine(start, 16f, position, 16f, paint)
        paint.color = Color.rgb(144, 153, 167)
        canvas.drawCircle(end, 16f, 12f, paint)
        paint.color = Color.rgb(48, 55, 67)
        canvas.drawCircle(end, 16f, 4f, paint)
        if (car != null) {
            canvas.translate(position, 16f)
            if (rtl) canvas.scale(-1f, 1f)
            car.setBounds(-32, -16, 32, 16)
            car.draw(canvas)
        } else {
            paint.color = accent
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 27f
            val width = paint.measureText(icon)
            if (width > 62f) paint.textSize *= 62f / width
            canvas.drawText(icon, position, 16f - (paint.ascent() + paint.descent()) / 2f, paint)
        }
        return bitmap
    }

    fun chart(row: JSONObject, progress: Float, rtl: Boolean, accent: Int, textColor: Int): Bitmap {
        val type = row.getString("type")
        val height = if (type == "progress") 32 else 84
        val bitmap = Bitmap.createBitmap(if (type == "ring") height else 480, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            textAlign = Paint.Align.CENTER
            strokeWidth = 8f
            color = accent
            alpha = 56
        }
        if (type == "ring") {
            paint.style = Paint.Style.STROKE
            canvas.drawCircle(42f, 42f, 34f, paint)
            paint.color = accent
            canvas.drawArc(8f, 8f, 76f, 76f, -90f, progress * 3.6f, false, paint)
            paint.style = Paint.Style.FILL
            paint.textSize = 19f
            paint.color = textColor
            canvas.drawText(progress.toInt().toString() + "%", 42f, 49f, paint)
            return bitmap
        }
        val labels = row.optJSONArray("labels")
        val count = if (type == "steps") labels?.length() ?: 0 else 0
        val pad = if (count > 0) 48f else 17f
        val y = if (count > 0) 24f else 16f
        fun x(fraction: Float) = pad + (480f - pad * 2) * (if (rtl) 1f - fraction else fraction)
        val position = x(progress / 100f)
        canvas.drawLine(x(0f), y, x(1f), y, paint)
        paint.color = accent
        canvas.drawLine(x(0f), y, position, y, paint)
        for (i in 0 until count) {
            val fraction = i.toFloat() / (count - 1)
            paint.color = accent
            if (fraction * 100 > progress) paint.alpha = 100
            canvas.drawCircle(x(fraction), y, 9f, paint)
            paint.color = textColor
            paint.textSize = 20f
            val label = android.text.TextUtils.ellipsize(labels!!.getString(i), android.text.TextPaint(paint),
                92f, android.text.TextUtils.TruncateAt.END)
            canvas.drawText(label.toString(), x(fraction), 73f, paint)
        }
        val icon = row.optString("icon")
        paint.color = accent
        paint.textSize = 28f
        if (icon.isBlank()) canvas.drawCircle(position, y, 11f, paint)
        else canvas.drawText(icon, position, y + 9f, paint)
        return bitmap
    }
}

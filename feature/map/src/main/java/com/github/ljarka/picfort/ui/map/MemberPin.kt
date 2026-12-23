package com.github.ljarka.picfort.ui.map

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** The pin's tip, in dp from the top of its bitmap: this point sits on the position. */
internal const val PIN_TIP_DP = 68f
private const val PIN_WIDTH_DP = 80f
private const val PIN_HEIGHT_DP = 98f

/** How a member looks on the map; equal looks give equal pins. */
internal data class PinLook(
    @ColorInt val color: Int,
    val initials: String,
    /** The member's picture, or null (none, or still loading) for initials. */
    val photo: Bitmap?,
    val age: String,
    val old: Boolean,
    @ColorInt val card: Int,
    @ColorInt val ink: Int,
)

/** A drop in the member's color with their picture, and the position's age below the tip. */
internal fun drawPin(look: PinLook, density: Float): Bitmap {
    val bitmap = createBitmap((PIN_WIDTH_DP * density).toInt(), (PIN_HEIGHT_DP * density).toInt())
    bitmap.density = (density * 160).toInt()
    val canvas = Canvas(bitmap)
    canvas.scale(density, density)
    val center = PIN_WIDTH_DP / 2
    val drop = Path().apply {
        moveTo(center, PIN_TIP_DP)
        // Around the head, from 20 degrees left of its bottom to 20 degrees right of it.
        arcTo(RectF(center - 29, 2f, center + 29, 60f), 110f, 320f)
        close()
    }
    val grey = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = look.color
        if (look.old) colorFilter = grey
        setShadowLayer(3f, 0f, 1.5f, 0x59000000)
    }
    canvas.drawPath(drop, fill)

    canvas.drawCircle(center, 31f, 25f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.card })
    val face = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { if (look.old) colorFilter = grey }
    val radius = 23f
    if (look.photo != null) {
        face.shader = look.photo.filling(RectF(center - radius, 31f - radius, center + radius, 31f + radius))
        canvas.drawCircle(center, 31f, radius, face)
    } else {
        face.color = ColorUtils.blendARGB(look.card, look.color, 0.25f)
        canvas.drawCircle(center, 31f, radius, face)
        val text = textPaint(look.ink, 17f)
        canvas.drawText(look.initials, center, 31f - (text.ascent() + text.descent()) / 2, text)
    }

    val label = textPaint(look.ink, 12f)
    val halfWidth = max(16f, label.measureText(look.age) / 2 + 8)
    val chip = RectF(center - halfWidth, PIN_TIP_DP + 5, center + halfWidth, PIN_TIP_DP + 26)
    canvas.drawRoundRect(
        chip,
        11f,
        11f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = look.card
            setShadowLayer(2f, 0f, 1f, 0x40000000)
        },
    )
    canvas.drawText(look.age, center, chip.centerY() - (label.ascent() + label.descent()) / 2, label)
    return bitmap
}

/** The side of a note's marker; its middle is the place. */
private const val NOTE_SIZE_DP = 62f

/** Colors of the notes' and photos' markers. */
internal data class NoteLook(
    @ColorInt val card: Int,
    @ColorInt val accent: Int,
    @ColorInt val onAccent: Int,
    @ColorInt val ink: Int = onAccent,
)

/** Author badge on a single note's marker: the member's ring color, initials and optional face photo. */
internal data class NoteAuthor(@ColorInt val color: Int, val initials: String, val photo: Bitmap?)

/**
 * A note's marker: a square card, unlike the members' drops, with the post's [photo] or lines of text,
 * and an [author] avatar badge on the bottom-right corner. With a [count], a pile of notes.
 */
internal fun drawNote(
    look: NoteLook,
    density: Float,
    photo: Bitmap? = null,
    count: String? = null,
    author: NoteAuthor? = null,
): Bitmap {
    val size = (NOTE_SIZE_DP * density).toInt()
    val bitmap = createBitmap(size, size)
    bitmap.density = (density * 160).toInt()
    val canvas = Canvas(bitmap)
    canvas.scale(density, density)
    val card = cardPaint(look.card)
    if (count != null) canvas.drawRoundRect(RectF(14f, 7f, 52f, 45f), 11f, 11f, card)
    val body = if (count != null) RectF(8f, 13f, 46f, 51f) else RectF(8f, 8f, 50f, 50f)
    canvas.drawRoundRect(body, 12f, 12f, card)
    body.inset(3f, 3f)
    val inside = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = look.accent }
    if (photo != null) inside.shader = photo.filling(body)
    canvas.drawRoundRect(body, 9f, 9f, inside)
    when {
        count != null -> {
            val text = textPaint(look.onAccent, 15f)
            canvas.drawText(count, body.centerX(), body.centerY() - (text.ascent() + text.descent()) / 2, text)
        }

        photo == null -> {
            val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = look.onAccent
                strokeWidth = 2.5f
                strokeCap = Paint.Cap.ROUND
            }
            listOf(17f, 17f, 10f).forEachIndexed { i, width ->
                val y = body.centerY() + (i - 1) * 6.5f
                canvas.drawLine(body.centerX() - 8.5f, y, body.centerX() - 8.5f + width, y, line)
            }
        }
    }
    if (count == null && author != null) {
        drawAuthorBadge(canvas, look, author, cx = 47f, cy = 47f)
    }
    return bitmap
}

/** Small circular author avatar tucked onto the corner of a note card. */
private fun drawAuthorBadge(canvas: Canvas, look: NoteLook, author: NoteAuthor, cx: Float, cy: Float) {
    canvas.drawCircle(cx, cy, 12.5f, cardPaint(look.card))
    canvas.drawCircle(cx, cy, 11f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = author.color })
    val radius = 9f
    val face = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    if (author.photo != null) {
        face.shader = author.photo.filling(RectF(cx - radius, cy - radius, cx + radius, cy + radius))
        canvas.drawCircle(cx, cy, radius, face)
    } else {
        face.color = ColorUtils.blendARGB(look.card, author.color, 0.25f)
        canvas.drawCircle(cx, cy, radius, face)
        val textSize = if (author.initials.length > 1) 8.5f else 10f
        val text = textPaint(look.ink, textSize)
        canvas.drawText(author.initials, cx, cy - (text.ascent() + text.descent()) / 2, text)
    }
}

private const val PHOTO_SIZE_DP = 48f

/** A best photo (T-153): smaller than a note and with a thinner frame; an empty tile until it is loaded. */
internal fun drawPhoto(look: NoteLook, density: Float, photo: Bitmap?): Bitmap = photoMarker(density) { canvas ->
    val body = RectF(4f, 4f, 44f, 44f)
    canvas.drawRoundRect(body, 7f, 7f, cardPaint(look.card))
    body.inset(2f, 2f)
    val inside = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { color = look.accent }
    if (photo != null) inside.shader = photo.filling(body)
    canvas.drawRoundRect(body, 5f, 5f, inside)
}

/** Several best photos: a circle with their number, unlike a pile of notes. */
internal fun drawPhotoPile(look: NoteLook, density: Float, count: String): Bitmap = photoMarker(density) { canvas ->
    val center = PHOTO_SIZE_DP / 2
    canvas.drawCircle(center, center, 20f, cardPaint(look.card))
    canvas.drawCircle(center, center, 17.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.accent })
    val text = textPaint(look.onAccent, if (count.length > 3) 12f else 14f)
    canvas.drawText(count, center, center - (text.ascent() + text.descent()) / 2, text)
}

private fun photoMarker(density: Float, draw: (Canvas) -> Unit): Bitmap {
    val size = (PHOTO_SIZE_DP * density).toInt()
    val bitmap = createBitmap(size, size)
    bitmap.density = (density * 160).toInt()
    draw(Canvas(bitmap).apply { scale(density, density) })
    return bitmap
}

private fun cardPaint(@ColorInt card: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = card
    setShadowLayer(3f, 0f, 1.5f, 0x59000000)
}

/** The picture cropped to fill [area]. */
private fun Bitmap.filling(area: RectF): Shader {
    val scale = max(area.width() / width, area.height() / height)
    return BitmapShader(this, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(
            Matrix().apply {
                setScale(scale, scale)
                postTranslate(area.centerX() - width * scale / 2, area.centerY() - height * scale / 2)
            },
        )
    }
}

/**
 * Whether a tap [dx], [dy] dp from a member's position is on their drop or its label, and not on the
 * empty corners of the picture, where a note may show.
 */
internal fun hitsPin(dx: Float, dy: Float): Boolean {
    val y = dy + PIN_TIP_DP
    val head = hypot(dx, y - 31f) <= 31f
    val tail = y in 31f..PIN_TIP_DP && abs(dx) <= 30f * (PIN_TIP_DP - y) / 37f
    val label = abs(dx) <= 26f && dy in 3f..28f
    return head || tail || label
}

private fun textPaint(@ColorInt ink: Int, size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = ink
    textSize = size
    textAlign = Paint.Align.CENTER
    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
}

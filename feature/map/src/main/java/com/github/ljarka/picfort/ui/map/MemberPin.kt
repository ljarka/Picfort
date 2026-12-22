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
        val scale = 2 * radius / minOf(look.photo.width, look.photo.height)
        face.shader = BitmapShader(look.photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(
                Matrix().apply {
                    setScale(scale, scale)
                    postTranslate(center - look.photo.width * scale / 2, 31f - look.photo.height * scale / 2)
                },
            )
        }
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

private fun textPaint(@ColorInt ink: Int, size: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = ink
    textSize = size
    textAlign = Paint.Align.CENTER
    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
}

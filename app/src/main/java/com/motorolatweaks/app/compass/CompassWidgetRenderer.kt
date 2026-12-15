package com.motorolatweaks.app.compass

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import androidx.core.content.ContextCompat
import com.motorolatweaks.app.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

object CompassWidgetRenderer {

    fun renderDialBitmap(context: Context, azimuthDeg: Float?): Bitmap {
        val size = 260
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val cx = size / 2f
        val cy = size / 2f
        val radius = size * 0.43f

        val dialBgColor = ContextCompat.getColor(context, R.color.widget_dial_bg)
        val ringStrokeColor = ContextCompat.getColor(context, R.color.widget_card_stroke)
        val primaryTextColor = ContextCompat.getColor(context, R.color.widget_text_primary)
        val secondaryTextColor = ContextCompat.getColor(context, R.color.widget_text_secondary)
        val accentColor = ContextCompat.getColor(context, R.color.widget_accent)
        val northColor = ContextCompat.getColor(context, R.color.widget_north)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = dialBgColor
        }
        canvas.drawCircle(cx, cy, radius, fillPaint)

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = ringStrokeColor
        }
        canvas.drawCircle(cx, cy, radius, strokePaint)

        // Top lubber triangle pointing to current heading
        val lubberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = accentColor
        }
        val lubberPath = Path().apply {
            moveTo(cx, cy - radius - 2f)
            lineTo(cx - 10f, cy - radius - 16f)
            lineTo(cx + 10f, cy - radius - 16f)
            close()
        }
        canvas.drawPath(lubberPath, lubberPaint)

        // Rotating rose
        val rotation = -(azimuthDeg ?: 0f)
        canvas.save()
        canvas.rotate(rotation, cx, cy)

        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        for (deg in 0 until 360 step 10) {
            val isCardinal = deg % 90 == 0
            val isMajor = deg % 30 == 0
            val tickLen = when {
                isCardinal -> 18f
                isMajor -> 12f
                else -> 6f
            }
            tickPaint.strokeWidth = when {
                deg == 0 -> 4.5f
                isMajor -> 3f
                else -> 1.8f
            }
            tickPaint.color = when {
                deg == 0 -> northColor
                isMajor -> primaryTextColor
                else -> secondaryTextColor
            }

            val rad = (deg - 90) * PI / 180.0
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            val outerR = radius - 6f
            val innerR = outerR - tickLen
            canvas.drawLine(
                cx + outerR * cosA,
                cy + outerR * sinA,
                cx + innerR * cosA,
                cy + innerR * sinA,
                tickPaint
            )

            if (isCardinal) {
                val labelR = radius - 34f
                val lx = cx + labelR * cosA
                val ly = cy + labelR * sinA
                val letter = when (deg) {
                    0 -> "N"
                    90 -> "E"
                    180 -> "S"
                    else -> "W"
                }
                labelPaint.color = if (deg == 0) northColor else primaryTextColor
                canvas.save()
                canvas.translate(lx, ly)
                canvas.rotate(deg.toFloat())
                val fm = labelPaint.fontMetrics
                canvas.drawText(letter, 0f, -(fm.ascent + fm.descent) / 2f, labelPaint)
                canvas.restore()
            }
        }

        // North & South needle at center
        val northNeedle = Path().apply {
            moveTo(cx, cy - radius * 0.44f)
            lineTo(cx - 10f, cy)
            lineTo(cx + 10f, cy)
            close()
        }
        val southNeedle = Path().apply {
            moveTo(cx, cy + radius * 0.36f)
            lineTo(cx - 8f, cy)
            lineTo(cx + 8f, cy)
            close()
        }
        val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        needlePaint.color = northColor
        canvas.drawPath(northNeedle, needlePaint)
        needlePaint.color = secondaryTextColor
        needlePaint.alpha = 140
        canvas.drawPath(southNeedle, needlePaint)

        canvas.restore()

        // Center cap
        val capPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = dialBgColor
        }
        canvas.drawCircle(cx, cy, 8f, capPaint)
        strokePaint.strokeWidth = 3f
        strokePaint.color = primaryTextColor
        canvas.drawCircle(cx, cy, 8f, strokePaint)

        return bitmap
    }
}

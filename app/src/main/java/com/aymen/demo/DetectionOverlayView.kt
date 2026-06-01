package com.aymen.demo

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

class DetectionOverlayView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val boxPaint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        isAntiAlias = true
    }

    private val labelPaint = Paint().apply {
        color = Color.WHITE
        textSize = 26f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        style = Paint.Style.FILL
        isAntiAlias = true
        setShadowLayer(3f, 2f, 2f, Color.BLACK)
    }

    private val textBackgroundPaint = Paint().apply {
        style = Paint.Style.FILL
        isAntiAlias = true
    }

    private var detections: List<DetectionResult> = emptyList()
    private var videoWidth: Int = 1280
    private var videoHeight: Int = 720

    data class DetectionResult(
        val boundingBox: RectF,
        val label: String,
        val score: Float,
        val color: Int = Color.RED
    )

    fun setResults(results: List<DetectionResult>) {
        this.detections = results
        postInvalidate()
    }

    fun setVideoResolution(width: Int, height: Int) {
        this.videoWidth = width
        this.videoHeight = height
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0 || videoWidth == 0 || videoHeight == 0) return

        val videoAspectRatio = videoWidth.toFloat() / videoHeight.toFloat()
        val viewAspectRatio = width.toFloat() / height.toFloat()

        val drawWidth: Float
        val drawHeight: Float
        val offsetX: Float
        val offsetY: Float

        if (viewAspectRatio > videoAspectRatio) {
            drawHeight = height.toFloat()
            drawWidth = drawHeight * videoAspectRatio
            offsetX = (width - drawWidth) / 2
            offsetY = 0f
        } else {
            drawWidth = width.toFloat()
            drawHeight = drawWidth / videoAspectRatio
            offsetX = 0f
            offsetY = (height - drawHeight) / 2
        }

        detections.forEach { result ->
            val box = result.boundingBox
            val left = offsetX + box.left * drawWidth
            val top = offsetY + box.top * drawHeight
            val right = offsetX + box.right * drawWidth
            val bottom = offsetY + box.bottom * drawHeight

            boxPaint.color = result.color
            val cornerRadius = 12f
            canvas.drawRoundRect(left, top, right, bottom, cornerRadius, cornerRadius, boxPaint)
            
            val labelText = "${result.label} ${(result.score * 100).toInt()}%"
            val textWidth = labelPaint.measureText(labelText)
            
            textBackgroundPaint.color = result.color
            textBackgroundPaint.alpha = 160 
            
            val textHeight = 36f
            canvas.drawRoundRect(left, top, left + textWidth + 16, top + textHeight, cornerRadius, cornerRadius, textBackgroundPaint)
            canvas.drawText(labelText, left + 8, top + textHeight - 10, labelPaint)
        }
    }
}

package com.stocklite.inventario.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.stocklite.inventario.R
import com.stocklite.inventario.data.SettingsStore
import com.stocklite.inventario.model.CategoryStat

class CategoryBarChartView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var stats: List<CategoryStat> = emptyList()
    private var currencySymbol: String = "S/"

    private val density = resources.displayMetrics.density
    private val sp = resources.displayMetrics.scaledDensity

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_primary)
        textSize = 12f * sp
    }
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_secondary)
        textSize = 11.5f * sp
        textAlign = Paint.Align.RIGHT
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.surface_stroke)
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.brand_primary)
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.text_secondary)
        textSize = 13f * sp
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()

    fun setData(categories: List<CategoryStat>, currencySymbol: String) {
        this.stats = categories.take(6)
        this.currencySymbol = currencySymbol
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val rows = stats.size.coerceAtLeast(1)
        val desiredHeight = if (stats.isEmpty()) {
            (72 * density).toInt()
        } else {
            (rows * 38 * density + 12 * density).toInt()
        }
        setMeasuredDimension(width, resolveSize(desiredHeight, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (stats.isEmpty()) {
            canvas.drawText(
                "Agrega productos para ver la distribución por categoría",
                width / 2f,
                height / 2f + 4 * density,
                emptyPaint
            )
            return
        }

        val maxVal = stats.maxOf { if (it.totalSaleValue > 0) it.totalSaleValue else it.totalUnits.toDouble() }
            .coerceAtLeast(1.0)
        val useValue = stats.any { it.totalSaleValue > 0.0 }
        val rowHeight = 38f * density
        val barHeight = 8f * density
        val radius = 4f * density
        val paddingEnd = 2f * density

        stats.forEachIndexed { idx, stat ->
            val topY = idx * rowHeight + 14f * density
            val labelText = "${stat.name} (${stat.productCount})"
            val rightText = if (useValue) {
                SettingsStore.formatMoneyWithSymbol(currencySymbol, stat.totalSaleValue)
            } else {
                "${stat.totalUnits} uds"
            }

            canvas.drawText(labelText, 0f, topY, labelPaint)
            canvas.drawText(rightText, width - paddingEnd, topY, valuePaint)

            val barTop = topY + 7f * density
            val barBottom = barTop + barHeight
            rect.set(0f, barTop, width - paddingEnd, barBottom)
            canvas.drawRoundRect(rect, radius, radius, trackPaint)

            val metric = if (useValue) stat.totalSaleValue else stat.totalUnits.toDouble()
            val ratio = (metric / maxVal).toFloat().coerceIn(0.03f, 1f)
            rect.set(0f, barTop, (width - paddingEnd) * ratio, barBottom)
            canvas.drawRoundRect(rect, radius, radius, barPaint)
        }
    }
}

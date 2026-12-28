package com.stocklite.inventario.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.stocklite.inventario.R
import com.stocklite.inventario.data.SettingsStore
import com.stocklite.inventario.databinding.ItemProductBinding
import com.stocklite.inventario.model.Product
import com.stocklite.inventario.model.StockStatus
import java.util.Locale

class ProductAdapter(
    private val getCurrency: () -> String,
    private val onClick: (Product) -> Unit,
    private val onQuickMinus: (Product) -> Unit,
    private val onQuickPlus: (Product) -> Unit,
    private val onMoveClick: (Product) -> Unit
) : ListAdapter<Product, ProductAdapter.ProductVH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ProductVH {
        val binding = ItemProductBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ProductVH(binding)
    }

    override fun onBindViewHolder(holder: ProductVH, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ProductVH(private val b: ItemProductBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: Product) {
            val ctx = b.root.context
            val symbol = getCurrency()

            b.tvProductName.text = item.name
            val metaParts = buildList {
                if (item.sku.isNotBlank()) add("SKU: ${item.sku}")
                if (item.category.isNotBlank()) add(item.category)
                if (item.supplier.isNotBlank()) add(item.supplier)
            }
            b.tvProductMeta.text = metaParts.joinToString(" · ")

            b.tvStockBadge.text = "${item.stock} ${item.unit}"
            val (bgRes, textRes) = when (item.status) {
                StockStatus.OUT_OF_STOCK -> R.color.status_out_bg to R.color.status_out_text
                StockStatus.LOW -> R.color.status_low_bg to R.color.status_low_text
                StockStatus.OK -> R.color.status_ok_bg to R.color.status_ok_text
            }
            ViewCompat.setBackgroundTintList(
                b.tvStockBadge,
                ColorStateList.valueOf(ContextCompat.getColor(ctx, bgRes))
            )
            b.tvStockBadge.setTextColor(ContextCompat.getColor(ctx, textRes))

            val saleStr = SettingsStore.formatMoneyWithSymbol(symbol, item.salePrice)
            val costStr = SettingsStore.formatMoneyWithSymbol(symbol, item.costPrice)
            val marginText = if (item.salePrice > 0) {
                String.format(Locale.US, " (%.0f%%)", item.marginPercent)
            } else ""
            b.tvProductPrices.text = "Venta: $saleStr · Costo: $costStr$marginText"

            val locText = buildString {
                if (item.location.isNotBlank()) append("Ubic.: ${item.location} · ")
                append("Mín: ${item.minStock} ${item.unit}")
            }
            b.tvProductLocation.text = locText
            b.tvProductLocation.visibility = View.VISIBLE

            b.btnQuickMinus.isEnabled = item.stock > 0
            b.root.setOnClickListener { onClick(item) }
            b.btnQuickMinus.setOnClickListener { onQuickMinus(item) }
            b.btnQuickPlus.setOnClickListener { onQuickPlus(item) }
            b.btnMoveStock.setOnClickListener { onMoveClick(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<Product>() {
            override fun areItemsTheSame(oldItem: Product, newItem: Product) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: Product, newItem: Product) = oldItem == newItem
        }
    }
}

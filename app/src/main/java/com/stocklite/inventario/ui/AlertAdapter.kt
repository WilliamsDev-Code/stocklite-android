package com.stocklite.inventario.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.stocklite.inventario.R
import com.stocklite.inventario.databinding.ItemAlertBinding
import com.stocklite.inventario.model.Product
import com.stocklite.inventario.model.StockStatus

class AlertAdapter(
    private val onRestock: (Product) -> Unit
) : ListAdapter<Product, AlertAdapter.AlertVH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AlertVH {
        val binding = ItemAlertBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return AlertVH(binding)
    }

    override fun onBindViewHolder(holder: AlertVH, position: Int) {
        holder.bind(getItem(position))
    }

    inner class AlertVH(private val b: ItemAlertBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: Product) {
            val ctx = b.root.context
            b.tvAlertName.text = item.name
            val label = if (item.status == StockStatus.OUT_OF_STOCK) {
                "Agotado · Mínimo: ${item.minStock} ${item.unit}"
            } else {
                "Quedan ${item.stock} ${item.unit} (mínimo ${item.minStock})"
            }
            b.tvAlertStock.text = label
            val colorRes = if (item.status == StockStatus.OUT_OF_STOCK) {
                R.color.status_out_text
            } else {
                R.color.status_low_text
            }
            b.tvAlertStock.setTextColor(ContextCompat.getColor(ctx, colorRes))
            b.btnAlertRestock.setOnClickListener { onRestock(item) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<Product>() {
            override fun areItemsTheSame(oldItem: Product, newItem: Product) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: Product, newItem: Product) = oldItem == newItem
        }
    }
}

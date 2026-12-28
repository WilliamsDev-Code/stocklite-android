package com.stocklite.inventario.ui

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.stocklite.inventario.R
import com.stocklite.inventario.databinding.ItemMovementBinding
import com.stocklite.inventario.model.MovementType
import com.stocklite.inventario.model.StockMovement
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MovementAdapter : ListAdapter<StockMovement, MovementAdapter.MovVH>(DIFF) {

    private val dateFmt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MovVH {
        val binding = ItemMovementBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return MovVH(binding)
    }

    override fun onBindViewHolder(holder: MovVH, position: Int) {
        holder.bind(getItem(position))
    }

    inner class MovVH(private val b: ItemMovementBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(m: StockMovement) {
            val ctx = b.root.context
            b.tvMovBadge.text = m.type.label
            val (bgRes, textRes) = when (m.type) {
                MovementType.IN -> R.color.status_ok_bg to R.color.status_ok_text
                MovementType.OUT -> R.color.status_out_bg to R.color.status_out_text
                MovementType.ADJUST -> R.color.status_adjust_bg to R.color.status_adjust_text
            }
            ViewCompat.setBackgroundTintList(
                b.tvMovBadge,
                ColorStateList.valueOf(ContextCompat.getColor(ctx, bgRes))
            )
            b.tvMovBadge.setTextColor(ContextCompat.getColor(ctx, textRes))

            b.tvMovProduct.text = if (m.productSku.isNotBlank()) {
                "${m.productName} (${m.productSku})"
            } else {
                m.productName
            }
            b.tvMovReason.text = m.reason.ifBlank { m.type.label }
            b.tvMovDate.text = dateFmt.format(Date(m.timestamp))

            val deltaSign = when (m.type) {
                MovementType.IN -> "+${m.quantity}"
                MovementType.OUT -> "-${m.quantity}"
                MovementType.ADJUST -> {
                    val diff = m.newStock - m.previousStock
                    if (diff >= 0) "+$diff" else "$diff"
                }
            }
            b.tvMovDelta.text = deltaSign
            b.tvMovDelta.setTextColor(ContextCompat.getColor(ctx, textRes))
            b.tvMovTransition.text = "${m.previousStock} → ${m.newStock}"
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<StockMovement>() {
            override fun areItemsTheSame(oldItem: StockMovement, newItem: StockMovement) = oldItem.id == newItem.id
            override fun areContentsTheSame(oldItem: StockMovement, newItem: StockMovement) = oldItem == newItem
        }
    }
}

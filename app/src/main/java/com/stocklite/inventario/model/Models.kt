package com.stocklite.inventario.model

enum class StockStatus {
    OUT_OF_STOCK,
    LOW,
    OK
}

enum class MovementType(val code: String, val label: String) {
    IN("IN", "Entrada"),
    OUT("OUT", "Salida"),
    ADJUST("ADJUST", "Ajuste");

    companion object {
        fun fromCode(code: String): MovementType =
            entries.firstOrNull { it.code == code } ?: ADJUST
    }
}

enum class SortOption(val label: String) {
    NAME_ASC("Nombre (A-Z)"),
    STOCK_ASC("Menor stock"),
    STOCK_DESC("Mayor stock"),
    VALUE_DESC("Mayor valor"),
    RECENT("Recientes")
}

enum class StockFilter(val label: String) {
    ALL("Todos"),
    LOW("Stock bajo"),
    OUT("Agotados"),
    OK("Disponibles")
}

data class Product(
    val id: Long = 0,
    val name: String,
    val sku: String = "",
    val category: String = "General",
    val unit: String = "und",
    val stock: Int = 0,
    val minStock: Int = 5,
    val costPrice: Double = 0.0,
    val salePrice: Double = 0.0,
    val location: String = "",
    val supplier: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val status: StockStatus
        get() = when {
            stock <= 0 -> StockStatus.OUT_OF_STOCK
            stock <= minStock -> StockStatus.LOW
            else -> StockStatus.OK
        }

    val totalCostValue: Double
        get() = stock * costPrice

    val totalSaleValue: Double
        get() = stock * salePrice

    val profitPerUnit: Double
        get() = salePrice - costPrice

    val marginPercent: Double
        get() = if (salePrice > 0.0) ((salePrice - costPrice) / salePrice) * 100.0 else 0.0
}

data class StockMovement(
    val id: Long = 0,
    val productId: Long,
    val productName: String,
    val productSku: String = "",
    val type: MovementType,
    val quantity: Int,
    val previousStock: Int,
    val newStock: Int,
    val unitPrice: Double = 0.0,
    val reason: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

data class CategoryStat(
    val name: String,
    val productCount: Int,
    val totalUnits: Int,
    val totalCostValue: Double,
    val totalSaleValue: Double
)

data class InventorySummary(
    val totalProducts: Int,
    val totalUnits: Int,
    val totalCostValue: Double,
    val totalSaleValue: Double,
    val lowStockCount: Int,
    val outOfStockCount: Int,
    val categories: List<CategoryStat>
) {
    val potentialProfit: Double
        get() = totalSaleValue - totalCostValue
}

data class CurrencyOption(
    val code: String,
    val symbol: String,
    val label: String
) {
    companion object {
        val ALL = listOf(
            CurrencyOption("PEN", "S/", "Soles (S/)"),
            CurrencyOption("USD", "$", "Dólares ($)"),
            CurrencyOption("EUR", "€", "Euros (€)"),
            CurrencyOption("MXN", "$", "Pesos MX ($)"),
            CurrencyOption("COP", "$", "Pesos CO ($)"),
            CurrencyOption("CLP", "$", "Pesos CL ($)"),
            CurrencyOption("ARS", "$", "Pesos AR ($)")
        )
    }
}

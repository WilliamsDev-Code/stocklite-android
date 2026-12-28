package com.stocklite.inventario.data

import com.stocklite.inventario.model.MovementType
import com.stocklite.inventario.model.Product
import com.stocklite.inventario.model.StockMovement
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BackupPayload(
    val categories: List<String>,
    val products: List<Product>,
    val movements: List<StockMovement>
)

object ExportImportHelper {

    private const val UTF8_BOM = "\uFEFF"

    fun escapeCsv(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        return if (needsQuotes) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }

    fun productsToCsv(products: List<Product>): String {
        val sb = StringBuilder(UTF8_BOM)
        sb.appendLine("ID,Nombre,SKU,Categoria,Unidad,Stock,StockMinimo,PrecioCosto,PrecioVenta,ValorCosto,ValorVenta,Ubicacion,Proveedor,Notas")
        products.forEach { p ->
            sb.appendLine(
                listOf(
                    p.id.toString(),
                    escapeCsv(p.name),
                    escapeCsv(p.sku),
                    escapeCsv(p.category),
                    escapeCsv(p.unit),
                    p.stock.toString(),
                    p.minStock.toString(),
                    String.format(Locale.US, "%.2f", p.costPrice),
                    String.format(Locale.US, "%.2f", p.salePrice),
                    String.format(Locale.US, "%.2f", p.totalCostValue),
                    String.format(Locale.US, "%.2f", p.totalSaleValue),
                    escapeCsv(p.location),
                    escapeCsv(p.supplier),
                    escapeCsv(p.notes)
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    fun movementsToCsv(movements: List<StockMovement>): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder(UTF8_BOM)
        sb.appendLine("ID,Fecha,Producto,SKU,Tipo,Cantidad,StockAnterior,StockNuevo,PrecioUnitario,Motivo")
        movements.forEach { m ->
            sb.appendLine(
                listOf(
                    m.id.toString(),
                    escapeCsv(sdf.format(Date(m.timestamp))),
                    escapeCsv(m.productName),
                    escapeCsv(m.productSku),
                    escapeCsv(m.type.label),
                    m.quantity.toString(),
                    m.previousStock.toString(),
                    m.newStock.toString(),
                    String.format(Locale.US, "%.2f", m.unitPrice),
                    escapeCsv(m.reason)
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    fun toBackupJson(
        categories: List<String>,
        products: List<Product>,
        movements: List<StockMovement>
    ): String {
        val root = JSONObject()
        root.put("app", "StockLite")
        root.put("version", 1)
        root.put("exportedAt", System.currentTimeMillis())

        val catArr = JSONArray()
        categories.forEach { catArr.put(it) }
        root.put("categories", catArr)

        val prodArr = JSONArray()
        products.forEach { p ->
            prodArr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("sku", p.sku)
                    put("category", p.category)
                    put("unit", p.unit)
                    put("stock", p.stock)
                    put("minStock", p.minStock)
                    put("costPrice", p.costPrice)
                    put("salePrice", p.salePrice)
                    put("location", p.location)
                    put("supplier", p.supplier)
                    put("notes", p.notes)
                    put("createdAt", p.createdAt)
                    put("updatedAt", p.updatedAt)
                }
            )
        }
        root.put("products", prodArr)

        val movArr = JSONArray()
        movements.forEach { m ->
            movArr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("productId", m.productId)
                    put("productName", m.productName)
                    put("productSku", m.productSku)
                    put("type", m.type.code)
                    put("quantity", m.quantity)
                    put("previousStock", m.previousStock)
                    put("newStock", m.newStock)
                    put("unitPrice", m.unitPrice)
                    put("reason", m.reason)
                    put("timestamp", m.timestamp)
                }
            )
        }
        root.put("movements", movArr)
        return root.toString(2)
    }

    fun fromBackupJson(jsonText: String): BackupPayload {
        val root = JSONObject(jsonText)
        val categories = mutableListOf<String>()
        val catArr = root.optJSONArray("categories")
        if (catArr != null) {
            for (i in 0 until catArr.length()) {
                val c = catArr.optString(i).trim()
                if (c.isNotEmpty()) categories.add(c)
            }
        }

        val products = mutableListOf<Product>()
        val prodArr = root.optJSONArray("products")
        if (prodArr != null) {
            for (i in 0 until prodArr.length()) {
                val o = prodArr.getJSONObject(i)
                val name = o.optString("name").trim()
                if (name.isEmpty()) continue
                products.add(
                    Product(
                        id = o.optLong("id", (i + 1).toLong()),
                        name = name,
                        sku = o.optString("sku", ""),
                        category = o.optString("category", "General").ifBlank { "General" },
                        unit = o.optString("unit", "und").ifBlank { "und" },
                        stock = o.optInt("stock", 0).coerceAtLeast(0),
                        minStock = o.optInt("minStock", 5).coerceAtLeast(0),
                        costPrice = o.optDouble("costPrice", 0.0).coerceAtLeast(0.0),
                        salePrice = o.optDouble("salePrice", 0.0).coerceAtLeast(0.0),
                        location = o.optString("location", ""),
                        supplier = o.optString("supplier", ""),
                        notes = o.optString("notes", ""),
                        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                        updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                    )
                )
            }
        }

        val movements = mutableListOf<StockMovement>()
        val movArr = root.optJSONArray("movements")
        if (movArr != null) {
            for (i in 0 until movArr.length()) {
                val o = movArr.getJSONObject(i)
                movements.add(
                    StockMovement(
                        id = o.optLong("id", 0L),
                        productId = o.optLong("productId", 0L),
                        productName = o.optString("productName", ""),
                        productSku = o.optString("productSku", ""),
                        type = MovementType.fromCode(o.optString("type", "ADJUST")),
                        quantity = o.optInt("quantity", 0),
                        previousStock = o.optInt("previousStock", 0),
                        newStock = o.optInt("newStock", 0),
                        unitPrice = o.optDouble("unitPrice", 0.0),
                        reason = o.optString("reason", ""),
                        timestamp = o.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }
        }

        return BackupPayload(categories = categories, products = products, movements = movements)
    }
}

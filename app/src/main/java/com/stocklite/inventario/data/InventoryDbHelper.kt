package com.stocklite.inventario.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.stocklite.inventario.model.CategoryStat
import com.stocklite.inventario.model.InventorySummary
import com.stocklite.inventario.model.MovementType
import com.stocklite.inventario.model.Product
import com.stocklite.inventario.model.SortOption
import com.stocklite.inventario.model.StockFilter
import com.stocklite.inventario.model.StockMovement
import kotlin.math.abs

class InventoryDbHelper(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE COLLATE NOCASE
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE products (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                sku TEXT NOT NULL DEFAULT '',
                category TEXT NOT NULL DEFAULT 'General',
                unit TEXT NOT NULL DEFAULT 'und',
                stock INTEGER NOT NULL DEFAULT 0,
                min_stock INTEGER NOT NULL DEFAULT 5,
                cost_price REAL NOT NULL DEFAULT 0.0,
                sale_price REAL NOT NULL DEFAULT 0.0,
                location TEXT NOT NULL DEFAULT '',
                supplier TEXT NOT NULL DEFAULT '',
                notes TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE movements (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                product_id INTEGER NOT NULL,
                product_name TEXT NOT NULL,
                product_sku TEXT NOT NULL DEFAULT '',
                type TEXT NOT NULL,
                quantity INTEGER NOT NULL,
                previous_stock INTEGER NOT NULL,
                new_stock INTEGER NOT NULL,
                unit_price REAL NOT NULL DEFAULT 0.0,
                reason TEXT NOT NULL DEFAULT '',
                timestamp INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL("CREATE INDEX idx_products_name ON products(name COLLATE NOCASE)")
        db.execSQL("CREATE INDEX idx_products_sku ON products(sku COLLATE NOCASE)")
        db.execSQL("CREATE INDEX idx_products_category ON products(category COLLATE NOCASE)")
        db.execSQL("CREATE INDEX idx_products_stock ON products(stock, min_stock)")
        db.execSQL("CREATE INDEX idx_movements_timestamp ON movements(timestamp DESC)")
        db.execSQL("CREATE INDEX idx_movements_product ON movements(product_id)")

        DEFAULT_CATEGORIES.forEach { cat ->
            val cv = ContentValues().apply { put("name", cat) }
            db.insertWithOnConflict("categories", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Future migrations go here without dropping user data
    }

    fun getAllCategories(): List<String> {
        val result = linkedSetOf<String>()
        readableDatabase.rawQuery("SELECT name FROM categories ORDER BY name COLLATE NOCASE ASC", null).use { c ->
            while (c.moveToNext()) result.add(c.getString(0))
        }
        readableDatabase.rawQuery("SELECT DISTINCT category FROM products ORDER BY category COLLATE NOCASE ASC", null).use { c ->
            while (c.moveToNext()) {
                val cat = c.getString(0).trim()
                if (cat.isNotEmpty()) result.add(cat)
            }
        }
        if (result.isEmpty()) result.add("General")
        return result.toList()
    }

    fun addCategory(name: String): Boolean {
        val clean = name.trim()
        if (clean.isEmpty()) return false
        val cv = ContentValues().apply { put("name", clean) }
        return writableDatabase.insertWithOnConflict("categories", null, cv, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    fun deleteCategory(name: String): Boolean {
        val clean = name.trim()
        if (clean.equals("General", ignoreCase = true)) return false
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues().apply { put("category", "General") }
            db.update("products", cv, "category = ? COLLATE NOCASE", arrayOf(clean))
            val deleted = db.delete("categories", "name = ? COLLATE NOCASE", arrayOf(clean))
            db.setTransactionSuccessful()
            return deleted > 0
        } finally {
            db.endTransaction()
        }
    }

    fun insertProduct(product: Product, initialReason: String = "Stock inicial"): Long {
        val now = System.currentTimeMillis()
        val cleanCat = product.category.trim().ifEmpty { "General" }
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertWithOnConflict(
                "categories",
                null,
                ContentValues().apply { put("name", cleanCat) },
                SQLiteDatabase.CONFLICT_IGNORE
            )
            val cv = product.copy(category = cleanCat, createdAt = now, updatedAt = now).toContentValues()
            val id = db.insertOrThrow("products", null, cv)

            if (product.stock > 0) {
                insertMovementInternal(
                    db,
                    StockMovement(
                        productId = id,
                        productName = product.name.trim(),
                        productSku = product.sku.trim(),
                        type = MovementType.IN,
                        quantity = product.stock,
                        previousStock = 0,
                        newStock = product.stock,
                        unitPrice = product.costPrice,
                        reason = initialReason,
                        timestamp = now
                    )
                )
            }
            db.setTransactionSuccessful()
            return id
        } finally {
            db.endTransaction()
        }
    }

    fun updateProduct(product: Product, adjustReason: String = "Edición de producto"): Boolean {
        val existing = getProductById(product.id) ?: return false
        val now = System.currentTimeMillis()
        val cleanCat = product.category.trim().ifEmpty { "General" }
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertWithOnConflict(
                "categories",
                null,
                ContentValues().apply { put("name", cleanCat) },
                SQLiteDatabase.CONFLICT_IGNORE
            )
            val updated = product.copy(
                category = cleanCat,
                stock = product.stock.coerceAtLeast(0),
                createdAt = existing.createdAt,
                updatedAt = now
            )
            val rows = db.update("products", updated.toContentValues(), "id = ?", arrayOf(product.id.toString()))

            if (updated.stock != existing.stock) {
                val diff = updated.stock - existing.stock
                insertMovementInternal(
                    db,
                    StockMovement(
                        productId = updated.id,
                        productName = updated.name.trim(),
                        productSku = updated.sku.trim(),
                        type = MovementType.ADJUST,
                        quantity = abs(diff),
                        previousStock = existing.stock,
                        newStock = updated.stock,
                        unitPrice = updated.costPrice,
                        reason = adjustReason,
                        timestamp = now
                    )
                )
            }
            db.setTransactionSuccessful()
            return rows > 0
        } finally {
            db.endTransaction()
        }
    }

    fun deleteProduct(productId: Long): Boolean {
        return writableDatabase.delete("products", "id = ?", arrayOf(productId.toString())) > 0
    }

    fun getProductById(id: Long): Product? {
        readableDatabase.rawQuery("SELECT * FROM products WHERE id = ?", arrayOf(id.toString())).use { c ->
            return if (c.moveToFirst()) c.toProduct() else null
        }
    }

    fun recordMovement(
        productId: Long,
        type: MovementType,
        amount: Int,
        reason: String = ""
    ): Product? {
        if (amount < 0) return null
        val db = writableDatabase
        db.beginTransaction()
        try {
            val current = getProductByIdInternal(db, productId) ?: return null
            val newStock = when (type) {
                MovementType.IN -> current.stock + amount
                MovementType.OUT -> (current.stock - amount).coerceAtLeast(0)
                MovementType.ADJUST -> amount.coerceAtLeast(0)
            }
            val effectiveQty = when (type) {
                MovementType.IN -> newStock - current.stock
                MovementType.OUT -> current.stock - newStock
                MovementType.ADJUST -> abs(newStock - current.stock)
            }
            if (newStock == current.stock && effectiveQty == 0) {
                db.setTransactionSuccessful()
                return current
            }

            val now = System.currentTimeMillis()
            val cv = ContentValues().apply {
                put("stock", newStock)
                put("updated_at", now)
            }
            db.update("products", cv, "id = ?", arrayOf(productId.toString()))

            val defaultReason = when (type) {
                MovementType.IN -> "Reposición de stock"
                MovementType.OUT -> "Venta / salida"
                MovementType.ADJUST -> "Conteo físico / ajuste"
            }

            insertMovementInternal(
                db,
                StockMovement(
                    productId = current.id,
                    productName = current.name,
                    productSku = current.sku,
                    type = type,
                    quantity = effectiveQty,
                    previousStock = current.stock,
                    newStock = newStock,
                    unitPrice = if (type == MovementType.OUT) current.salePrice else current.costPrice,
                    reason = reason.trim().ifEmpty { defaultReason },
                    timestamp = now
                )
            )
            db.setTransactionSuccessful()
            return current.copy(stock = newStock, updatedAt = now)
        } finally {
            db.endTransaction()
        }
    }

    fun queryProducts(
        search: String = "",
        category: String? = null,
        filter: StockFilter = StockFilter.ALL,
        sort: SortOption = SortOption.NAME_ASC
    ): List<Product> {
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()

        val q = search.trim()
        if (q.isNotEmpty()) {
            where.add("(name LIKE ? OR sku LIKE ? OR category LIKE ? OR location LIKE ? OR supplier LIKE ?)")
            val like = "%$q%"
            repeat(5) { args.add(like) }
        }

        if (!category.isNullOrBlank() && !category.equals("Todas", ignoreCase = true)) {
            where.add("category = ? COLLATE NOCASE")
            args.add(category)
        }

        when (filter) {
            StockFilter.OUT -> where.add("stock <= 0")
            StockFilter.LOW -> where.add("stock > 0 AND stock <= min_stock")
            StockFilter.OK -> where.add("stock > min_stock")
            StockFilter.ALL -> Unit
        }

        val orderBy = when (sort) {
            SortOption.NAME_ASC -> "name COLLATE NOCASE ASC"
            SortOption.STOCK_ASC -> "stock ASC, name COLLATE NOCASE ASC"
            SortOption.STOCK_DESC -> "stock DESC, name COLLATE NOCASE ASC"
            SortOption.VALUE_DESC -> "(stock * sale_price) DESC, name COLLATE NOCASE ASC"
            SortOption.RECENT -> "updated_at DESC"
        }

        val sql = buildString {
            append("SELECT * FROM products")
            if (where.isNotEmpty()) {
                append(" WHERE ")
                append(where.joinToString(" AND "))
            }
            append(" ORDER BY ")
            append(orderBy)
        }

        val list = mutableListOf<Product>()
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) list.add(c.toProduct())
        }
        return list
    }

    fun getAllProducts(): List<Product> = queryProducts(sort = SortOption.NAME_ASC)

    fun getLowStockProducts(limit: Int = 8): List<Product> {
        val list = mutableListOf<Product>()
        readableDatabase.rawQuery(
            "SELECT * FROM products WHERE stock <= min_stock ORDER BY stock ASC, name COLLATE NOCASE ASC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) list.add(c.toProduct())
        }
        return list
    }

    fun queryMovements(
        search: String = "",
        type: MovementType? = null,
        limit: Int = 200
    ): List<StockMovement> {
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()

        val q = search.trim()
        if (q.isNotEmpty()) {
            where.add("(product_name LIKE ? OR product_sku LIKE ? OR reason LIKE ?)")
            val like = "%$q%"
            repeat(3) { args.add(like) }
        }
        if (type != null) {
            where.add("type = ?")
            args.add(type.code)
        }

        val sql = buildString {
            append("SELECT * FROM movements")
            if (where.isNotEmpty()) {
                append(" WHERE ")
                append(where.joinToString(" AND "))
            }
            append(" ORDER BY timestamp DESC, id DESC LIMIT ?")
        }
        args.add(limit.toString())

        val list = mutableListOf<StockMovement>()
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) list.add(c.toMovement())
        }
        return list
    }

    fun getSummary(): InventorySummary {
        var totalProducts = 0
        var totalUnits = 0
        var totalCost = 0.0
        var totalSale = 0.0
        var lowCount = 0
        var outCount = 0

        readableDatabase.rawQuery(
            """
            SELECT
                COUNT(*) AS cnt,
                COALESCE(SUM(stock), 0) AS units,
                COALESCE(SUM(stock * cost_price), 0.0) AS cost_val,
                COALESCE(SUM(stock * sale_price), 0.0) AS sale_val,
                COALESCE(SUM(CASE WHEN stock > 0 AND stock <= min_stock THEN 1 ELSE 0 END), 0) AS low_cnt,
                COALESCE(SUM(CASE WHEN stock <= 0 THEN 1 ELSE 0 END), 0) AS out_cnt
            FROM products
            """.trimIndent(),
            null
        ).use { c ->
            if (c.moveToFirst()) {
                totalProducts = c.getInt(0)
                totalUnits = c.getInt(1)
                totalCost = c.getDouble(2)
                totalSale = c.getDouble(3)
                lowCount = c.getInt(4)
                outCount = c.getInt(5)
            }
        }

        val categories = mutableListOf<CategoryStat>()
        readableDatabase.rawQuery(
            """
            SELECT
                category,
                COUNT(*) AS cnt,
                COALESCE(SUM(stock), 0) AS units,
                COALESCE(SUM(stock * cost_price), 0.0) AS cost_val,
                COALESCE(SUM(stock * sale_price), 0.0) AS sale_val
            FROM products
            GROUP BY category COLLATE NOCASE
            ORDER BY sale_val DESC, units DESC
            """.trimIndent(),
            null
        ).use { c ->
            while (c.moveToNext()) {
                categories.add(
                    CategoryStat(
                        name = c.getString(0),
                        productCount = c.getInt(1),
                        totalUnits = c.getInt(2),
                        totalCostValue = c.getDouble(3),
                        totalSaleValue = c.getDouble(4)
                    )
                )
            }
        }

        return InventorySummary(
            totalProducts = totalProducts,
            totalUnits = totalUnits,
            totalCostValue = totalCost,
            totalSaleValue = totalSale,
            lowStockCount = lowCount,
            outOfStockCount = outCount,
            categories = categories
        )
    }

    fun replaceAllData(
        categories: List<String>,
        products: List<Product>,
        movements: List<StockMovement>
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("movements", null, null)
            db.delete("products", null, null)
            db.delete("categories", null, null)

            (DEFAULT_CATEGORIES + categories).distinctBy { it.lowercase() }.forEach { cat ->
                if (cat.isNotBlank()) {
                    db.insertWithOnConflict(
                        "categories",
                        null,
                        ContentValues().apply { put("name", cat.trim()) },
                        SQLiteDatabase.CONFLICT_IGNORE
                    )
                }
            }

            val idMap = mutableMapOf<Long, Long>()
            products.forEach { p ->
                val newId = db.insertOrThrow("products", null, p.toContentValues())
                idMap[p.id] = newId
                db.insertWithOnConflict(
                    "categories",
                    null,
                    ContentValues().apply { put("name", p.category.trim().ifEmpty { "General" }) },
                    SQLiteDatabase.CONFLICT_IGNORE
                )
            }

            movements.forEach { m ->
                val mappedProductId = idMap[m.productId] ?: m.productId
                insertMovementInternal(db, m.copy(productId = mappedProductId))
            }

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun clearAllData() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("movements", null, null)
            db.delete("products", null, null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun seedDemoDataIfEmpty(): Boolean {
        val count = readableDatabase.rawQuery("SELECT COUNT(*) FROM products", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        if (count > 0) return false
        loadDemoData()
        return true
    }

    fun loadDemoData() {
        val demoProducts = listOf(
            Product(name = "Arroz Extra 5 kg", sku = "ABR-001", category = "Abarrotes", unit = "bolsa", stock = 24, minStock = 8, costPrice = 18.50, salePrice = 23.00, location = "Pasillo A-1", supplier = "Distribuidora Norte"),
            Product(name = "Aceite Vegetal 1 L", sku = "ABR-002", category = "Abarrotes", unit = "bot", stock = 4, minStock = 10, costPrice = 6.80, salePrice = 8.90, location = "Pasillo A-2", supplier = "Distribuidora Norte"),
            Product(name = "Leche Evaporada 400 g", sku = "BEB-014", category = "Bebidas", unit = "lata", stock = 42, minStock = 15, costPrice = 3.60, salePrice = 4.50, location = "Estante B-1", supplier = "Lácteos Andinos"),
            Product(name = "Agua Mineral 625 ml", sku = "BEB-020", category = "Bebidas", unit = "bot", stock = 0, minStock = 12, costPrice = 1.20, salePrice = 2.00, location = "Vitrina Fría", supplier = "Bebidas Sur"),
            Product(name = "Detergente Líquido 1.8 L", sku = "LIM-005", category = "Limpieza", unit = "bot", stock = 9, minStock = 5, costPrice = 14.00, salePrice = 19.50, location = "Pasillo C-1", supplier = "Higiene Total"),
            Product(name = "Cable USB-C Carga Rápida", sku = "ELE-101", category = "Electrónica", unit = "und", stock = 3, minStock = 5, costPrice = 9.00, salePrice = 18.00, location = "Mostrador 2", supplier = "TechImport"),
            Product(name = "Cuaderno A4 Cuadriculado", sku = "OFI-031", category = "Oficina", unit = "und", stock = 30, minStock = 10, costPrice = 4.20, salePrice = 6.50, location = "Estante D-3", supplier = "Papelería Central")
        )
        demoProducts.forEach { p ->
            insertProduct(p, initialReason = "Inventario inicial")
        }
    }

    private fun getProductByIdInternal(db: SQLiteDatabase, id: Long): Product? {
        db.rawQuery("SELECT * FROM products WHERE id = ?", arrayOf(id.toString())).use { c ->
            return if (c.moveToFirst()) c.toProduct() else null
        }
    }

    private fun insertMovementInternal(db: SQLiteDatabase, movement: StockMovement) {
        val cv = ContentValues().apply {
            put("product_id", movement.productId)
            put("product_name", movement.productName)
            put("product_sku", movement.productSku)
            put("type", movement.type.code)
            put("quantity", movement.quantity)
            put("previous_stock", movement.previousStock)
            put("new_stock", movement.newStock)
            put("unit_price", movement.unitPrice)
            put("reason", movement.reason)
            put("timestamp", movement.timestamp)
        }
        db.insertOrThrow("movements", null, cv)
    }

    private fun Product.toContentValues(): ContentValues = ContentValues().apply {
        put("name", name.trim())
        put("sku", sku.trim())
        put("category", category.trim().ifEmpty { "General" })
        put("unit", unit.trim().ifEmpty { "und" })
        put("stock", stock.coerceAtLeast(0))
        put("min_stock", minStock.coerceAtLeast(0))
        put("cost_price", costPrice.coerceAtLeast(0.0))
        put("sale_price", salePrice.coerceAtLeast(0.0))
        put("location", location.trim())
        put("supplier", supplier.trim())
        put("notes", notes.trim())
        put("created_at", createdAt)
        put("updated_at", updatedAt)
    }

    private fun Cursor.toProduct(): Product = Product(
        id = getLong(getColumnIndexOrThrow("id")),
        name = getString(getColumnIndexOrThrow("name")),
        sku = getString(getColumnIndexOrThrow("sku")),
        category = getString(getColumnIndexOrThrow("category")),
        unit = getString(getColumnIndexOrThrow("unit")),
        stock = getInt(getColumnIndexOrThrow("stock")),
        minStock = getInt(getColumnIndexOrThrow("min_stock")),
        costPrice = getDouble(getColumnIndexOrThrow("cost_price")),
        salePrice = getDouble(getColumnIndexOrThrow("sale_price")),
        location = getString(getColumnIndexOrThrow("location")),
        supplier = getString(getColumnIndexOrThrow("supplier")),
        notes = getString(getColumnIndexOrThrow("notes")),
        createdAt = getLong(getColumnIndexOrThrow("created_at")),
        updatedAt = getLong(getColumnIndexOrThrow("updated_at"))
    )

    private fun Cursor.toMovement(): StockMovement = StockMovement(
        id = getLong(getColumnIndexOrThrow("id")),
        productId = getLong(getColumnIndexOrThrow("product_id")),
        productName = getString(getColumnIndexOrThrow("product_name")),
        productSku = getString(getColumnIndexOrThrow("product_sku")),
        type = MovementType.fromCode(getString(getColumnIndexOrThrow("type"))),
        quantity = getInt(getColumnIndexOrThrow("quantity")),
        previousStock = getInt(getColumnIndexOrThrow("previous_stock")),
        newStock = getInt(getColumnIndexOrThrow("new_stock")),
        unitPrice = getDouble(getColumnIndexOrThrow("unit_price")),
        reason = getString(getColumnIndexOrThrow("reason")),
        timestamp = getLong(getColumnIndexOrThrow("timestamp"))
    )

    companion object {
        private const val DB_NAME = "stocklite_inventario.db"
        private const val DB_VERSION = 1
        val DEFAULT_CATEGORIES = listOf(
            "General",
            "Abarrotes",
            "Bebidas",
            "Limpieza",
            "Electrónica",
            "Oficina",
            "Ferretería",
            "Ropa"
        )
    }
}

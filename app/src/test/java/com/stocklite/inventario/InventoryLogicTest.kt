package com.stocklite.inventario

import com.stocklite.inventario.data.ExportImportHelper
import com.stocklite.inventario.data.SettingsStore
import com.stocklite.inventario.model.MovementType
import com.stocklite.inventario.model.Product
import com.stocklite.inventario.model.StockMovement
import com.stocklite.inventario.model.StockStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryLogicTest {

    @Test
    fun productStatusAndValuationAreAccurate() {
        val ok = Product(name = "Arroz", stock = 20, minStock = 5, costPrice = 10.0, salePrice = 15.0)
        val low = Product(name = "Aceite", stock = 5, minStock = 5, costPrice = 6.0, salePrice = 8.0)
        val out = Product(name = "Agua", stock = 0, minStock = 10, costPrice = 1.0, salePrice = 2.0)

        assertEquals(StockStatus.OK, ok.status)
        assertEquals(StockStatus.LOW, low.status)
        assertEquals(StockStatus.OUT_OF_STOCK, out.status)

        assertEquals(200.0, ok.totalCostValue, 0.001)
        assertEquals(300.0, ok.totalSaleValue, 0.001)
        assertEquals(5.0, ok.profitPerUnit, 0.001)
        assertEquals(33.333, ok.marginPercent, 0.01)
    }

    @Test
    fun csvEscapingHandlesCommasQuotesAndBom() {
        val products = listOf(
            Product(
                id = 1,
                name = "Café \"Especial\", 500g",
                sku = "CAF-01",
                category = "Abarrotes",
                unit = "bolsa",
                stock = 12,
                minStock = 4,
                costPrice = 15.5,
                salePrice = 22.0,
                location = "A-1",
                supplier = "Finca Sur",
                notes = "Tueste medio"
            )
        )
        val csv = ExportImportHelper.productsToCsv(products)
        assertTrue(csv.startsWith("\uFEFFID,Nombre,SKU"))
        assertTrue(csv.contains("\"Café \"\"Especial\"\", 500g\""))
        assertTrue(csv.contains("186.00,264.00"))
    }

    @Test
    fun moneyFormattingUsesSymbolAndTwoDecimals() {
        assertEquals("S/ 1,250.50", SettingsStore.formatMoneyWithSymbol("S/", 1250.5))
        assertEquals("$ 0.00", SettingsStore.formatMoneyWithSymbol("$", 0.0))
    }

    @Test
    fun movementTypeCodeRoundTripWorks() {
        assertEquals(MovementType.IN, MovementType.fromCode("IN"))
        assertEquals(MovementType.OUT, MovementType.fromCode("OUT"))
        assertEquals(MovementType.ADJUST, MovementType.fromCode("ADJUST"))
        assertEquals(MovementType.ADJUST, MovementType.fromCode("UNKNOWN"))
    }

    @Test
    fun movementsCsvContainsExpectedColumns() {
        val movements = listOf(
            StockMovement(
                id = 7,
                productId = 1,
                productName = "Leche",
                productSku = "BEB-1",
                type = MovementType.IN,
                quantity = 10,
                previousStock = 5,
                newStock = 15,
                unitPrice = 3.5,
                reason = "Compra proveedor",
                timestamp = 1700000000000L
            )
        )
        val csv = ExportImportHelper.movementsToCsv(movements)
        assertTrue(csv.contains("Leche,BEB-1,Entrada,10,5,15,3.50,Compra proveedor"))
    }
}

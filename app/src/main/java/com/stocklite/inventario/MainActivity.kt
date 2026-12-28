package com.stocklite.inventario

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.stocklite.inventario.data.ExportImportHelper
import com.stocklite.inventario.data.InventoryDbHelper
import com.stocklite.inventario.data.ReleaseInfo
import com.stocklite.inventario.data.SettingsStore
import com.stocklite.inventario.data.UpdateCheckResult
import com.stocklite.inventario.data.UpdateManager
import com.stocklite.inventario.databinding.ActivityMainBinding
import com.stocklite.inventario.databinding.DialogDownloadUpdateBinding
import com.stocklite.inventario.databinding.DialogProductFormBinding
import com.stocklite.inventario.databinding.DialogStockMovementBinding
import com.stocklite.inventario.model.CurrencyOption
import com.stocklite.inventario.model.MovementType
import com.stocklite.inventario.model.Product
import com.stocklite.inventario.model.SortOption
import com.stocklite.inventario.model.StockFilter
import com.stocklite.inventario.ui.AlertAdapter
import com.stocklite.inventario.ui.MovementAdapter
import com.stocklite.inventario.ui.ProductAdapter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var db: InventoryDbHelper
    private lateinit var settings: SettingsStore

    private lateinit var productAdapter: ProductAdapter
    private lateinit var movementAdapter: MovementAdapter
    private lateinit var alertAdapter: AlertAdapter

    private var productSearch: String = ""
    private var selectedCategory: String = "Todas"
    private var selectedStockFilter: StockFilter = StockFilter.ALL
    private var selectedSort: SortOption = SortOption.NAME_ASC

    private var kardexSearch: String = ""
    private var selectedMovementType: MovementType? = null

    private var pendingExportContent: String = ""
    private var pendingInstallApk: File? = null
    private val updateExecutor = Executors.newSingleThreadExecutor()

    private val unknownSourcesLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val apk = pendingInstallApk
        if (apk != null && apk.exists() && UpdateManager.canRequestPackageInstalls(this)) {
            pendingInstallApk = null
            launchApkInstaller(apk)
        }
    }

    private val createFileLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri: Uri? ->
        if (uri != null && pendingExportContent.isNotEmpty()) {
            runCatching {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(pendingExportContent.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                toast("Archivo guardado correctamente")
            }.onFailure {
                toast("No se pudo guardar el archivo: ${it.message}")
            }
        }
    }

    private val openBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("Archivo vacío")
                val payload = ExportImportHelper.fromBackupJson(text)
                db.replaceAllData(payload.categories, payload.products, payload.movements)
                payload.products.size
            }.onSuccess { count ->
                toast("Respaldo restaurado ($count productos)")
                refreshAll()
            }.onFailure {
                toast("Archivo de respaldo inválido")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        settings = SettingsStore(this)
        AppCompatDelegate.setDefaultNightMode(settings.themeMode)

        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupSystemBarInsets()

        db = InventoryDbHelper(this)

        setupAdapters()
        setupNavigation()
        setupDashboard()
        setupProductsPanel()
        setupKardexPanel()
        setupSettingsPanel()

        binding.fabAddProduct.setOnClickListener {
            showProductFormDialog(null)
        }

        refreshAll()
        maybeCheckUpdatesSilently()
    }

    private fun setupSystemBarInsets() {
        val headerBaseTop = binding.topHeaderContainer.paddingTop
        val navBaseBottom = binding.bottomNav.paddingBottom
        val fabBaseBottom = (binding.fabAddProduct.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            val bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            binding.topHeaderContainer.updatePadding(top = headerBaseTop + bars.top)
            binding.bottomNav.updatePadding(bottom = navBaseBottom + bars.bottom)
            binding.fabAddProduct.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = fabBaseBottom + bars.bottom
            }
            windowInsets
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun setupAdapters() {
        productAdapter = ProductAdapter(
            getCurrency = { settings.currencySymbol },
            onClick = { showProductFormDialog(it) },
            onQuickMinus = { product ->
                if (product.stock > 0) {
                    db.recordMovement(product.id, MovementType.OUT, 1, "Salida rápida (-1)")
                    refreshAll()
                }
            },
            onQuickPlus = { product ->
                db.recordMovement(product.id, MovementType.IN, 1, "Entrada rápida (+1)")
                refreshAll()
            },
            onMoveClick = { product -> showStockMovementDialog(product) }
        )

        movementAdapter = MovementAdapter()
        alertAdapter = AlertAdapter { product -> showStockMovementDialog(product, MovementType.IN) }
    }

    private fun setupNavigation() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            binding.panelDashboard.root.visibility = View.GONE
            binding.panelProducts.root.visibility = View.GONE
            binding.panelKardex.root.visibility = View.GONE
            binding.panelSettings.root.visibility = View.GONE

            when (item.itemId) {
                R.id.nav_dashboard -> {
                    binding.panelDashboard.root.visibility = View.VISIBLE
                    binding.tvHeaderSubtitle.text = "Resumen general"
                    binding.fabAddProduct.show()
                }
                R.id.nav_products -> {
                    binding.panelProducts.root.visibility = View.VISIBLE
                    binding.tvHeaderSubtitle.text = "Catálogo de productos"
                    binding.fabAddProduct.show()
                }
                R.id.nav_kardex -> {
                    binding.panelKardex.root.visibility = View.VISIBLE
                    binding.tvHeaderSubtitle.text = "Historial de movimientos"
                    binding.fabAddProduct.hide()
                }
                R.id.nav_settings -> {
                    binding.panelSettings.root.visibility = View.VISIBLE
                    binding.tvHeaderSubtitle.text = "Configuración y respaldos"
                    binding.fabAddProduct.hide()
                }
            }
            true
        }
    }

    private fun setupDashboard() {
        val dash = binding.panelDashboard
        dash.rvAlerts.layoutManager = LinearLayoutManager(this)
        dash.rvAlerts.adapter = alertAdapter

        dash.cardKpiLow.setOnClickListener {
            selectedStockFilter = StockFilter.LOW
            binding.panelProducts.chipFilterLow.isChecked = true
            binding.bottomNav.selectedItemId = R.id.nav_products
            refreshProducts()
        }
        dash.cardKpiOut.setOnClickListener {
            selectedStockFilter = StockFilter.OUT
            binding.panelProducts.chipFilterOut.isChecked = true
            binding.bottomNav.selectedItemId = R.id.nav_products
            refreshProducts()
        }
    }

    private fun setupProductsPanel() {
        val prod = binding.panelProducts
        prod.rvProducts.layoutManager = LinearLayoutManager(this)
        prod.rvProducts.adapter = productAdapter

        prod.etSearchProducts.addTextChangedListener(SimpleTextWatcher {
            productSearch = it
            refreshProducts()
        })

        prod.chipGroupStatus.setOnCheckedStateChangeListener { _, checkedIds ->
            selectedStockFilter = when (checkedIds.firstOrNull()) {
                R.id.chipFilterLow -> StockFilter.LOW
                R.id.chipFilterOut -> StockFilter.OUT
                R.id.chipFilterOk -> StockFilter.OK
                else -> StockFilter.ALL
            }
            refreshProducts()
        }

        prod.btnSortProducts.setOnClickListener {
            val options = SortOption.entries.map { it.label }.toTypedArray()
            val currentIdx = SortOption.entries.indexOf(selectedSort)
            MaterialAlertDialogBuilder(this)
                .setTitle("Ordenar productos")
                .setSingleChoiceItems(options, currentIdx) { dialog, which ->
                    selectedSort = SortOption.entries[which]
                    refreshProducts()
                    dialog.dismiss()
                }
                .show()
        }
    }

    private fun setupKardexPanel() {
        val kx = binding.panelKardex
        kx.rvMovements.layoutManager = LinearLayoutManager(this)
        kx.rvMovements.adapter = movementAdapter

        kx.etSearchKardex.addTextChangedListener(SimpleTextWatcher {
            kardexSearch = it
            refreshKardex()
        })

        kx.chipGroupMovementType.setOnCheckedStateChangeListener { _, checkedIds ->
            selectedMovementType = when (checkedIds.firstOrNull()) {
                R.id.chipMovIn -> MovementType.IN
                R.id.chipMovOut -> MovementType.OUT
                R.id.chipMovAdjust -> MovementType.ADJUST
                else -> null
            }
            refreshKardex()
        }
    }

    private fun setupSettingsPanel() {
        val st = binding.panelSettings

        st.btnSelectCurrency.setOnClickListener {
            val items = CurrencyOption.ALL.map { it.label }.toTypedArray()
            val currentIdx = CurrencyOption.ALL.indexOfFirst { it.code == settings.currencyCode }.coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Seleccionar moneda")
                .setSingleChoiceItems(items, currentIdx) { dialog, which ->
                    settings.currencyCode = CurrencyOption.ALL[which].code
                    refreshAll()
                    dialog.dismiss()
                }
                .show()
        }

        st.btnSelectTheme.setOnClickListener {
            val labels = arrayOf("Automático (sistema)", "Claro", "Oscuro")
            val modes = intArrayOf(
                AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
                AppCompatDelegate.MODE_NIGHT_NO,
                AppCompatDelegate.MODE_NIGHT_YES
            )
            val currentIdx = modes.indexOf(settings.themeMode).coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle("Apariencia")
                .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                    settings.themeMode = modes[which]
                    updateSettingsLabels()
                    dialog.dismiss()
                }
                .show()
        }

        st.btnAddCategory.setOnClickListener {
            val name = st.etNewCategory.text?.toString()?.trim().orEmpty()
            if (name.isEmpty()) {
                toast("Escribe un nombre de categoría")
                return@setOnClickListener
            }
            if (db.addCategory(name)) {
                st.etNewCategory.setText("")
                toast("Categoría agregada")
                refreshCategories()
            } else {
                toast("Esa categoría ya existe")
            }
        }

        st.btnExportProductsCsv.setOnClickListener {
            val products = db.getAllProducts()
            if (products.isEmpty()) {
                toast("No hay productos para exportar")
                return@setOnClickListener
            }
            pendingExportContent = ExportImportHelper.productsToCsv(products)
            createFileLauncher.launch("stocklite_productos_${dateStamp()}.csv")
        }

        st.btnExportKardexCsv.setOnClickListener {
            val movements = db.queryMovements(limit = 5000)
            if (movements.isEmpty()) {
                toast("No hay movimientos para exportar")
                return@setOnClickListener
            }
            pendingExportContent = ExportImportHelper.movementsToCsv(movements)
            createFileLauncher.launch("stocklite_kardex_${dateStamp()}.csv")
        }

        st.btnExportJson.setOnClickListener {
            pendingExportContent = ExportImportHelper.toBackupJson(
                categories = db.getAllCategories(),
                products = db.getAllProducts(),
                movements = db.queryMovements(limit = 10000)
            )
            createFileLauncher.launch("stocklite_respaldo_${dateStamp()}.json")
        }

        st.btnImportJson.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Restaurar respaldo JSON")
                .setMessage("Esto reemplazará tu inventario actual con los datos del respaldo seleccionado. ¿Continuar?")
                .setPositiveButton("Seleccionar archivo") { _, _ ->
                    openBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }

        st.btnSaveGithubRepo.setOnClickListener {
            val raw = st.etGithubRepo.text?.toString()?.trim().orEmpty()
            if (raw.isEmpty()) {
                settings.githubRepo = ""
                updateSettingsLabels()
                toast("Repositorio borrado")
                return@setOnClickListener
            }
            val normalized = UpdateManager.normalizeRepo(raw)
            if (normalized == null) {
                st.etGithubRepo.error = "Usa el formato usuario/repositorio"
                return@setOnClickListener
            }
            st.etGithubRepo.error = null
            settings.githubRepo = normalized
            st.etGithubRepo.setText(normalized)
            updateSettingsLabels()
            toast("Repositorio guardado: $normalized")
        }

        st.switchAutoUpdates.setOnCheckedChangeListener { _, isChecked ->
            settings.autoCheckUpdates = isChecked
        }

        st.btnCheckUpdates.setOnClickListener {
            val rawInput = st.etGithubRepo.text?.toString()?.trim().orEmpty()
            val candidate = rawInput.ifEmpty { settings.githubRepo }
            val normalized = UpdateManager.normalizeRepo(candidate)
            if (normalized == null) {
                st.etGithubRepo.error = "Ingresa tu usuario/repositorio de GitHub"
                toast("Primero configura tu usuario/repositorio de GitHub")
                return@setOnClickListener
            }
            st.etGithubRepo.error = null
            if (normalized != settings.githubRepo) {
                settings.githubRepo = normalized
                st.etGithubRepo.setText(normalized)
            }
            checkForUpdates(silent = false)
        }

        st.btnClearAll.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("Vaciar base de datos")
                .setMessage("Se eliminarán todos los productos, categorías e historial de movimientos guardados localmente. Esta acción no se puede deshacer.")
                .setPositiveButton("Vaciar") { _, _ ->
                    db.clearAllData()
                    toast("Base de datos vaciada")
                    refreshAll()
                }
                .setNegativeButton("Cancelar", null)
                .show()
        }
    }

    private fun showProductFormDialog(existing: Product?) {
        val dialog = BottomSheetDialog(this)
        val form = DialogProductFormBinding.inflate(layoutInflater)
        dialog.setContentView(form.root)

        val categories = db.getAllCategories()
        form.actCategory.setAdapter(ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, categories))

        if (existing != null) {
            form.tvFormTitle.text = "Editar producto"
            form.etName.setText(existing.name)
            form.etSku.setText(existing.sku)
            form.etUnit.setText(existing.unit)
            form.actCategory.setText(existing.category, false)
            form.etStock.setText(existing.stock.toString())
            form.etMinStock.setText(existing.minStock.toString())
            if (existing.costPrice > 0) form.etCostPrice.setText(String.format(Locale.US, "%.2f", existing.costPrice))
            if (existing.salePrice > 0) form.etSalePrice.setText(String.format(Locale.US, "%.2f", existing.salePrice))
            form.etLocation.setText(existing.location)
            form.etSupplier.setText(existing.supplier)
            form.etNotes.setText(existing.notes)
            form.btnDeleteProduct.visibility = View.VISIBLE
        } else {
            form.tvFormTitle.text = "Nuevo producto"
            form.etMinStock.setText(settings.defaultMinStock.toString())
            form.actCategory.setText("", false)
        }

        fun updateMargin() {
            val cost = form.etCostPrice.text?.toString()?.toDoubleOrNull() ?: 0.0
            val sale = form.etSalePrice.text?.toString()?.toDoubleOrNull() ?: 0.0
            if (sale > 0) {
                val profit = sale - cost
                val pct = (profit / sale) * 100.0
                form.tvMarginPreview.text = String.format(
                    Locale.US,
                    "Ganancia por unidad: %s (margen %.1f%%)",
                    settings.formatMoney(profit),
                    pct
                )
            } else {
                form.tvMarginPreview.text = ""
            }
        }
        updateMargin()
        val priceWatcher = SimpleTextWatcher { updateMargin() }
        form.etCostPrice.addTextChangedListener(priceWatcher)
        form.etSalePrice.addTextChangedListener(priceWatcher)

        form.btnDeleteProduct.setOnClickListener {
            if (existing != null) {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Eliminar producto")
                    .setMessage("¿Eliminar «${existing.name}» del inventario?")
                    .setPositiveButton("Eliminar") { _, _ ->
                        db.deleteProduct(existing.id)
                        toast("Producto eliminado")
                        dialog.dismiss()
                        refreshAll()
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }
        }

        form.btnCancelForm.setOnClickListener { dialog.dismiss() }

        form.btnSaveProduct.setOnClickListener {
            val name = form.etName.text?.toString()?.trim().orEmpty()
            if (name.isEmpty()) {
                form.etName.error = "Ingresa un nombre"
                return@setOnClickListener
            }

            val product = Product(
                id = existing?.id ?: 0L,
                name = name,
                sku = form.etSku.text?.toString()?.trim().orEmpty(),
                category = form.actCategory.text?.toString()?.trim().orEmpty(),
                unit = form.etUnit.text?.toString()?.trim().orEmpty().ifEmpty { "und" },
                stock = (form.etStock.text?.toString()?.toIntOrNull() ?: 0).coerceAtLeast(0),
                minStock = (form.etMinStock.text?.toString()?.toIntOrNull() ?: 5).coerceAtLeast(0),
                costPrice = (form.etCostPrice.text?.toString()?.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                salePrice = (form.etSalePrice.text?.toString()?.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                location = form.etLocation.text?.toString()?.trim().orEmpty(),
                supplier = form.etSupplier.text?.toString()?.trim().orEmpty(),
                notes = form.etNotes.text?.toString()?.trim().orEmpty()
            )

            if (existing == null) {
                db.insertProduct(product)
                toast("Producto creado")
            } else {
                db.updateProduct(product)
                toast("Producto actualizado")
            }
            dialog.dismiss()
            refreshAll()
        }

        dialog.show()
    }

    private fun showStockMovementDialog(product: Product, initialType: MovementType = MovementType.IN) {
        val dialog = BottomSheetDialog(this)
        val mv = DialogStockMovementBinding.inflate(layoutInflater)
        dialog.setContentView(mv.root)

        mv.tvMoveTitle.text = product.name
        mv.tvMoveCurrentStock.text = "Stock actual: ${product.stock} ${product.unit}"

        var currentType = initialType
        when (initialType) {
            MovementType.IN -> mv.toggleMoveType.check(R.id.btnTypeIn)
            MovementType.OUT -> mv.toggleMoveType.check(R.id.btnTypeOut)
            MovementType.ADJUST -> mv.toggleMoveType.check(R.id.btnTypeAdjust)
        }

        fun updatePreview() {
            val amount = (mv.etMoveQty.text?.toString()?.toIntOrNull() ?: 0).coerceAtLeast(0)
            val nextStock = when (currentType) {
                MovementType.IN -> product.stock + amount
                MovementType.OUT -> (product.stock - amount).coerceAtLeast(0)
                MovementType.ADJUST -> amount
            }
            mv.tilMoveQty.hint = if (currentType == MovementType.ADJUST) "Nuevo stock exacto" else "Cantidad"
            mv.tvMovePreview.text = "Stock resultante: $nextStock ${product.unit}"
        }
        updatePreview()

        mv.toggleMoveType.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            currentType = when (checkedId) {
                R.id.btnTypeOut -> MovementType.OUT
                R.id.btnTypeAdjust -> MovementType.ADJUST
                else -> MovementType.IN
            }
            if (currentType == MovementType.ADJUST) {
                mv.etMoveQty.setText(product.stock.toString())
            } else if (mv.etMoveQty.text.isNullOrBlank()) {
                mv.etMoveQty.setText("1")
            }
            updatePreview()
        }

        mv.etMoveQty.addTextChangedListener(SimpleTextWatcher { updatePreview() })
        mv.btnCancelMove.setOnClickListener { dialog.dismiss() }

        mv.btnConfirmMove.setOnClickListener {
            val amount = mv.etMoveQty.text?.toString()?.toIntOrNull()
            if (amount == null || amount < 0 || (currentType != MovementType.ADJUST && amount == 0)) {
                mv.etMoveQty.error = "Cantidad inválida"
                return@setOnClickListener
            }
            val reason = mv.etMoveReason.text?.toString()?.trim().orEmpty()
            db.recordMovement(product.id, currentType, amount, reason)
            toast("Movimiento registrado")
            dialog.dismiss()
            refreshAll()
        }

        dialog.show()
    }

    private fun refreshAll() {
        refreshCategories()
        refreshDashboard()
        refreshProducts()
        refreshKardex()
        updateSettingsLabels()
    }

    private fun refreshDashboard() {
        val dash = binding.panelDashboard
        val summary = db.getSummary()
        dash.tvHeroSaleValue.text = settings.formatMoney(summary.totalSaleValue)
        dash.tvHeroCostValue.text = settings.formatMoney(summary.totalCostValue)
        dash.tvHeroProfit.text = settings.formatMoney(summary.potentialProfit)

        dash.tvKpiProducts.text = summary.totalProducts.toString()
        dash.tvKpiUnits.text = summary.totalUnits.toString()
        dash.tvKpiLowStock.text = summary.lowStockCount.toString()
        dash.tvKpiOutOfStock.text = summary.outOfStockCount.toString()

        val alerts = db.getLowStockProducts(limit = 6)
        alertAdapter.submitList(alerts)
        dash.tvNoAlerts.visibility = if (alerts.isEmpty()) View.VISIBLE else View.GONE
        dash.rvAlerts.visibility = if (alerts.isEmpty()) View.GONE else View.VISIBLE

        dash.categoryChart.setData(summary.categories, settings.currencySymbol)
    }

    private fun refreshCategories() {
        val categories = db.getAllCategories()

        // Filter chips on Products tab
        val filterGroup = binding.panelProducts.chipGroupCategories
        filterGroup.setOnCheckedStateChangeListener(null)
        filterGroup.removeAllViews()
        val allItems = listOf("Todas") + categories
        if (allItems.none { it.equals(selectedCategory, ignoreCase = true) }) {
            selectedCategory = "Todas"
        }
        allItems.forEach { cat ->
            val chip = Chip(this).apply {
                text = cat
                isCheckable = true
                isChecked = cat.equals(selectedCategory, ignoreCase = true)
            }
            filterGroup.addView(chip)
        }
        filterGroup.setOnCheckedStateChangeListener { group, checkedIds ->
            val checkedChip = checkedIds.firstOrNull()?.let { group.findViewById<Chip>(it) }
            selectedCategory = checkedChip?.text?.toString() ?: "Todas"
            refreshProducts()
        }

        // Manage chips on Settings tab
        val manageGroup = binding.panelSettings.chipGroupManageCategories
        manageGroup.removeAllViews()
        binding.panelSettings.tvNoCategories.visibility = if (categories.isEmpty()) View.VISIBLE else View.GONE
        categories.forEach { cat ->
            val chip = Chip(this).apply {
                text = cat
                isCloseIconVisible = true
                setOnCloseIconClickListener {
                    MaterialAlertDialogBuilder(this@MainActivity)
                        .setTitle("Eliminar categoría")
                        .setMessage("Los productos en «$cat» quedarán sin categoría. ¿Eliminar?")
                        .setPositiveButton("Eliminar") { _, _ ->
                            db.deleteCategory(cat)
                            toast("Categoría eliminada")
                            refreshAll()
                        }
                        .setNegativeButton("Cancelar", null)
                        .show()
                }
            }
            manageGroup.addView(chip)
        }
    }

    private fun refreshProducts() {
        val items = db.queryProducts(
            search = productSearch,
            category = selectedCategory,
            filter = selectedStockFilter,
            sort = selectedSort
        )
        productAdapter.submitList(items)
        binding.panelProducts.tvProductsEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun refreshKardex() {
        val items = db.queryMovements(search = kardexSearch, type = selectedMovementType)
        movementAdapter.submitList(items)
        binding.panelKardex.tvKardexEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun updateSettingsLabels() {
        val st = binding.panelSettings
        val currency = CurrencyOption.ALL.firstOrNull { it.code == settings.currencyCode }
        st.tvCurrentCurrency.text = currency?.label ?: "Soles (S/)"
        st.tvCurrentTheme.text = when (settings.themeMode) {
            AppCompatDelegate.MODE_NIGHT_NO -> "Claro"
            AppCompatDelegate.MODE_NIGHT_YES -> "Oscuro"
            else -> "Automático (sistema)"
        }
        val repo = settings.githubRepo
        if (st.etGithubRepo.text.isNullOrBlank() && repo.isNotBlank()) {
            st.etGithubRepo.setText(repo)
        }
        st.switchAutoUpdates.isChecked = settings.autoCheckUpdates
        st.tvUpdateStatus.text = if (repo.isBlank()) {
            "Versión instalada: v${BuildConfig.VERSION_NAME} · Configura tu usuario/repositorio de GitHub."
        } else {
            "Versión instalada: v${BuildConfig.VERSION_NAME} · Origen: github.com/$repo"
        }
        st.tvAppVersionFooter.text = "StockLite v${BuildConfig.VERSION_NAME} · 100% local y sin anuncios"
    }

    private fun maybeCheckUpdatesSilently() {
        if (!settings.autoCheckUpdates) return
        val repo = settings.githubRepo
        if (repo.isBlank()) return
        val twelveHoursMs = 12L * 60L * 60L * 1000L
        if (System.currentTimeMillis() - settings.lastUpdateCheck < twelveHoursMs) return
        checkForUpdates(silent = true)
    }

    private fun checkForUpdates(silent: Boolean) {
        val repo = settings.githubRepo
        if (repo.isBlank()) return
        val btn = binding.panelSettings.btnCheckUpdates
        if (!silent) {
            btn.isEnabled = false
            btn.text = "Buscando actualizaciones…"
        }

        updateExecutor.execute {
            val result = UpdateManager.checkLatestRelease(repo, BuildConfig.VERSION_NAME)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (!silent) {
                    btn.isEnabled = true
                    btn.text = "Buscar actualizaciones ahora"
                }
                when (result) {
                    is UpdateCheckResult.UpdateAvailable -> {
                        settings.lastUpdateCheck = System.currentTimeMillis()
                        showUpdateAvailableDialog(result.release)
                    }
                    is UpdateCheckResult.UpToDate -> {
                        settings.lastUpdateCheck = System.currentTimeMillis()
                        if (!silent) {
                            toast("Ya tienes la última versión (v${result.currentVersion})")
                        }
                    }
                    is UpdateCheckResult.Error -> {
                        if (!silent) {
                            toast(result.message)
                        }
                    }
                }
            }
        }
    }

    private fun showUpdateAvailableDialog(release: ReleaseInfo) {
        val sizeSuffix = UpdateManager.formatFileSize(release.apkSizeBytes)
            .takeIf { it.isNotEmpty() }
            ?.let { " ($it)" }
            .orEmpty()

        val message = buildString {
            append("Nueva versión disponible: v${release.version}$sizeSuffix\n")
            append("Versión actual: v${BuildConfig.VERSION_NAME}")
            if (release.notes.isNotBlank()) {
                append("\n\nNovedades:\n")
                append(release.notes.take(800))
            }
        }

        val builder = MaterialAlertDialogBuilder(this)
            .setTitle(release.title.ifBlank { "Actualización disponible" })
            .setMessage(message)
            .setNegativeButton("Más tarde", null)

        if (!release.apkDownloadUrl.isNullOrBlank()) {
            builder.setPositiveButton("Descargar e instalar") { _, _ ->
                startUpdateDownload(release)
            }
        } else if (release.htmlUrl.isNotBlank()) {
            builder.setPositiveButton("Abrir en GitHub") { _, _ ->
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)))
                }
            }
        }

        builder.show()
    }

    private fun startUpdateDownload(release: ReleaseInfo) {
        val viewBinding = DialogDownloadUpdateBinding.inflate(layoutInflater)
        val cancelled = AtomicBoolean(false)

        val progressDialog = MaterialAlertDialogBuilder(this)
            .setTitle("Descargando v${release.version}")
            .setView(viewBinding.root)
            .setCancelable(false)
            .setNegativeButton("Cancelar") { _, _ ->
                cancelled.set(true)
            }
            .create()

        progressDialog.show()

        updateExecutor.execute {
            runCatching {
                UpdateManager.downloadApk(
                    context = this,
                    release = release,
                    onProgress = { downloaded, total ->
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            if (total > 0L) {
                                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                viewBinding.progressDownload.isIndeterminate = false
                                viewBinding.progressDownload.setProgressCompat(pct, true)
                                viewBinding.tvDownloadStatus.text = "Descargando actualización ($pct%)…"
                                viewBinding.tvDownloadBytes.text =
                                    "${UpdateManager.formatFileSize(downloaded)} / ${UpdateManager.formatFileSize(total)}"
                            } else {
                                viewBinding.tvDownloadStatus.text = "Descargando actualización…"
                                viewBinding.tvDownloadBytes.text = UpdateManager.formatFileSize(downloaded)
                            }
                        }
                    },
                    isCancelled = { cancelled.get() }
                )
            }.onSuccess { apkFile ->
                runOnUiThread {
                    if (progressDialog.isShowing) progressDialog.dismiss()
                    if (!isFinishing && !isDestroyed && !cancelled.get()) {
                        requestOrLaunchInstall(apkFile)
                    }
                }
            }.onFailure { err ->
                runOnUiThread {
                    if (progressDialog.isShowing) progressDialog.dismiss()
                    if (!cancelled.get()) {
                        toast("Error al descargar: ${err.message ?: "intenta de nuevo"}")
                    } else {
                        toast("Descarga cancelada")
                    }
                }
            }
        }
    }

    private fun requestOrLaunchInstall(apkFile: File) {
        if (UpdateManager.canRequestPackageInstalls(this)) {
            launchApkInstaller(apkFile)
        } else {
            pendingInstallApk = apkFile
            MaterialAlertDialogBuilder(this)
                .setTitle("Permiso para instalar")
                .setMessage("Para actualizar StockLite desde GitHub, habilita «Permitir desde esta fuente» y luego vuelve atrás.")
                .setPositiveButton("Abrir ajustes") { _, _ ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:$packageName")
                        )
                        unknownSourcesLauncher.launch(intent)
                    }
                }
                .setNegativeButton("Cancelar") { _, _ ->
                    pendingInstallApk = null
                }
                .show()
        }
    }

    private fun launchApkInstaller(apkFile: File) {
        runCatching {
            val intent = UpdateManager.createInstallIntent(this, apkFile)
            startActivity(intent)
        }.onFailure {
            toast("No se pudo abrir el instalador: ${it.message}")
        }
    }

    private fun dateStamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        updateExecutor.shutdownNow()
        db.close()
        super.onDestroy()
    }

    private class SimpleTextWatcher(private val onChanged: (String) -> Unit) : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable?) = onChanged(s?.toString().orEmpty())
    }
}

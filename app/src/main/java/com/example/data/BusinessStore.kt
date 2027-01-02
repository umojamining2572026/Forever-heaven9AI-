package com.example.data

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class BusinessCustomer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val phone: String,
    val notes: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class BusinessProfile(
    val businessName: String = "My Business",
    val servicesSummary: String = "",
    val pricingFaq: String = "",
    val workingHours: String = "Mon - Sat: 8:00 AM - 6:00 PM",
    val tone: String = "Friendly and professional",
    val customAwayNote: String = "",
)

data class BusinessProduct(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val price: Double,
    val stock: Int,
    val isService: Boolean = false,
)

data class BusinessOrder(
    val id: String = UUID.randomUUID().toString(),
    val customerName: String,
    val itemSummary: String,
    val amount: Double,
    val status: String = "awaiting_approval", // awaiting_approval | approved | paid | completed
    val requiresOwnerApproval: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class BusinessExpense(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val amount: Double,
    val category: String = "General",
    val createdAtMs: Long = System.currentTimeMillis(),
)

data class BusinessSummary(
    val customerCount: Int,
    val productCount: Int,
    val lowStockCount: Int,
    val orderCount: Int,
    val pendingApprovalCount: Int,
    val approvedSalesTotal: Double,
    val expensesTotal: Double,
    val netBalance: Double,
)

/**
 * Offline-first Autonomous Business Management store for AI Dolphin.
 * Starts clean with zero fabricated records; all totals derive from owner-entered entries.
 * High-impact financial orders default to `awaiting_approval` until the owner approves them.
 */
object BusinessStore {
    private const val PREFS_NAME = "dolphin_business_store"
    private const val KEY_CUSTOMERS = "customers_json"
    private const val KEY_PRODUCTS = "products_json"
    private const val KEY_ORDERS = "orders_json"
    private const val KEY_EXPENSES = "expenses_json"
    private const val KEY_AUTO_RESPOND = "biz_auto_respond"
    private const val KEY_BUSINESS_PROFILE = "biz_profile_json"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAwayAutoRespondEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_RESPOND, true)

    fun setAwayAutoRespondEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_RESPOND, enabled).apply()
    }

    fun isAutoRespondEnabled(context: Context): Boolean = isAwayAutoRespondEnabled(context)
    fun setAutoRespondEnabled(context: Context, enabled: Boolean) = setAwayAutoRespondEnabled(context, enabled)

    fun getBusinessProfile(context: Context): BusinessProfile {
        val raw = prefs(context).getString(KEY_BUSINESS_PROFILE, null) ?: return BusinessProfile()
        return runCatching {
            val o = JSONObject(raw)
            BusinessProfile(
                businessName = o.optString("businessName", "My Business").trim(),
                servicesSummary = o.optString("servicesSummary").trim(),
                pricingFaq = o.optString("pricingFaq").trim(),
                workingHours = o.optString("workingHours", "Mon - Sat: 8:00 AM - 6:00 PM").trim(),
                tone = o.optString("tone", "Friendly and professional").trim(),
                customAwayNote = o.optString("customAwayNote").trim(),
            )
        }.getOrDefault(BusinessProfile())
    }

    fun saveBusinessProfile(context: Context, profile: BusinessProfile) {
        val json = JSONObject().apply {
            put("businessName", profile.businessName)
            put("servicesSummary", profile.servicesSummary)
            put("pricingFaq", profile.pricingFaq)
            put("workingHours", profile.workingHours)
            put("tone", profile.tone)
            put("customAwayNote", profile.customAwayNote)
        }
        prefs(context).edit().putString(KEY_BUSINESS_PROFILE, json.toString()).apply()
    }

    // Customers
    fun getCustomers(context: Context): List<BusinessCustomer> {
        val raw = prefs(context).getString(KEY_CUSTOMERS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    if (name.isBlank()) continue
                    add(
                        BusinessCustomer(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            name = name,
                            phone = o.optString("phone").trim(),
                            notes = o.optString("notes").trim(),
                            createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addCustomer(context: Context, name: String, phone: String, notes: String = ""): List<BusinessCustomer> {
        if (name.isBlank()) return getCustomers(context)
        val list = getCustomers(context).toMutableList()
        list.add(0, BusinessCustomer(name = name.trim().take(80), phone = phone.trim().take(32), notes = notes.trim().take(240)))
        saveCustomers(context, list)
        return list
    }

    fun deleteCustomer(context: Context, id: String): List<BusinessCustomer> {
        val list = getCustomers(context).filterNot { it.id == id }
        saveCustomers(context, list)
        return list
    }

    private fun saveCustomers(context: Context, list: List<BusinessCustomer>) {
        val arr = JSONArray()
        list.take(200).forEach { c ->
            arr.put(
                JSONObject().apply {
                    put("id", c.id)
                    put("name", c.name)
                    put("phone", c.phone)
                    put("notes", c.notes)
                    put("createdAtMs", c.createdAtMs)
                }
            )
        }
        prefs(context).edit().putString(KEY_CUSTOMERS, arr.toString()).apply()
    }

    // Products / Services & Inventory
    fun getProducts(context: Context): List<BusinessProduct> {
        val raw = prefs(context).getString(KEY_PRODUCTS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    if (name.isBlank()) continue
                    add(
                        BusinessProduct(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            name = name,
                            price = o.optDouble("price", 0.0).coerceAtLeast(0.0),
                            stock = o.optInt("stock", 0).coerceAtLeast(0),
                            isService = o.optBoolean("isService", false),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addProduct(context: Context, name: String, price: Double, stock: Int, isService: Boolean): List<BusinessProduct> {
        if (name.isBlank()) return getProducts(context)
        val list = getProducts(context).toMutableList()
        list.add(0, BusinessProduct(name = name.trim().take(80), price = price.coerceAtLeast(0.0), stock = stock.coerceAtLeast(0), isService = isService))
        saveProducts(context, list)
        return list
    }

    fun adjustStock(context: Context, id: String, delta: Int): List<BusinessProduct> {
        val list = getProducts(context).map {
            if (it.id == id && !it.isService) it.copy(stock = (it.stock + delta).coerceAtLeast(0)) else it
        }
        saveProducts(context, list)
        return list
    }

    fun deleteProduct(context: Context, id: String): List<BusinessProduct> {
        val list = getProducts(context).filterNot { it.id == id }
        saveProducts(context, list)
        return list
    }

    private fun saveProducts(context: Context, list: List<BusinessProduct>) {
        val arr = JSONArray()
        list.take(200).forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("price", p.price)
                    put("stock", p.stock)
                    put("isService", p.isService)
                }
            )
        }
        prefs(context).edit().putString(KEY_PRODUCTS, arr.toString()).apply()
    }

    // Orders & Sales Records (Owner Approval Gate)
    fun getOrders(context: Context): List<BusinessOrder> {
        val raw = prefs(context).getString(KEY_ORDERS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        BusinessOrder(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            customerName = o.optString("customerName").trim(),
                            itemSummary = o.optString("itemSummary").trim(),
                            amount = o.optDouble("amount", 0.0).coerceAtLeast(0.0),
                            status = o.optString("status").ifBlank { "awaiting_approval" },
                            requiresOwnerApproval = o.optBoolean("requiresOwnerApproval", true),
                            createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addOrder(
        context: Context,
        customerName: String,
        itemSummary: String,
        amount: Double,
    ): List<BusinessOrder> {
        if (customerName.isBlank() && itemSummary.isBlank()) return getOrders(context)
        val list = getOrders(context).toMutableList()
        list.add(
            0,
            BusinessOrder(
                customerName = customerName.trim().ifBlank { "Umukiriya" }.take(80),
                itemSummary = itemSummary.trim().ifBlank { "Order" }.take(160),
                amount = amount.coerceAtLeast(0.0),
                status = "awaiting_approval",
                requiresOwnerApproval = true,
            )
        )
        saveOrders(context, list)
        return list
    }

    fun updateOrderStatus(context: Context, id: String, status: String): List<BusinessOrder> {
        val allowed = setOf("awaiting_approval", "approved", "paid", "completed")
        val safeStatus = if (status in allowed) status else "awaiting_approval"
        val list = getOrders(context).map {
            if (it.id == id) it.copy(status = safeStatus) else it
        }
        saveOrders(context, list)
        return list
    }

    fun deleteOrder(context: Context, id: String): List<BusinessOrder> {
        val list = getOrders(context).filterNot { it.id == id }
        saveOrders(context, list)
        return list
    }

    private fun saveOrders(context: Context, list: List<BusinessOrder>) {
        val arr = JSONArray()
        list.take(250).forEach { o ->
            arr.put(
                JSONObject().apply {
                    put("id", o.id)
                    put("customerName", o.customerName)
                    put("itemSummary", o.itemSummary)
                    put("amount", o.amount)
                    put("status", o.status)
                    put("requiresOwnerApproval", o.requiresOwnerApproval)
                    put("createdAtMs", o.createdAtMs)
                }
            )
        }
        prefs(context).edit().putString(KEY_ORDERS, arr.toString()).apply()
    }

    // Expenses Tracking
    fun getExpenses(context: Context): List<BusinessExpense> {
        val raw = prefs(context).getString(KEY_EXPENSES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val title = o.optString("title").trim()
                    if (title.isBlank()) continue
                    add(
                        BusinessExpense(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            title = title,
                            amount = o.optDouble("amount", 0.0).coerceAtLeast(0.0),
                            category = o.optString("category").ifBlank { "General" },
                            createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addExpense(context: Context, title: String, amount: Double, category: String = "General"): List<BusinessExpense> {
        if (title.isBlank()) return getExpenses(context)
        val list = getExpenses(context).toMutableList()
        list.add(0, BusinessExpense(title = title.trim().take(100), amount = amount.coerceAtLeast(0.0), category = category.trim().take(40)))
        saveExpenses(context, list)
        return list
    }

    fun deleteExpense(context: Context, id: String): List<BusinessExpense> {
        val list = getExpenses(context).filterNot { it.id == id }
        saveExpenses(context, list)
        return list
    }

    private fun saveExpenses(context: Context, list: List<BusinessExpense>) {
        val arr = JSONArray()
        list.take(250).forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("title", e.title)
                    put("amount", e.amount)
                    put("category", e.category)
                    put("createdAtMs", e.createdAtMs)
                }
            )
        }
        prefs(context).edit().putString(KEY_EXPENSES, arr.toString()).apply()
    }

    fun computeSummary(context: Context): BusinessSummary {
        val customers = getCustomers(context)
        val products = getProducts(context)
        val orders = getOrders(context)
        val expenses = getExpenses(context)
        val approvedTotal = orders
            .filter { it.status in setOf("approved", "paid", "completed") }
            .sumOf { it.amount }
        val expensesTotal = expenses.sumOf { it.amount }
        return BusinessSummary(
            customerCount = customers.size,
            productCount = products.size,
            lowStockCount = products.count { !it.isService && it.stock <= 3 },
            orderCount = orders.size,
            pendingApprovalCount = orders.count { it.status == "awaiting_approval" },
            approvedSalesTotal = approvedTotal,
            expensesTotal = expensesTotal,
            netBalance = approvedTotal - expensesTotal,
        )
    }

    fun computeForecastText(context: Context): String {
        val orders = getOrders(context).filter { it.status in setOf("approved", "paid", "completed") }
        val expenses = getExpenses(context)
        if (orders.size < 2) {
            return "Nta data ihagije yo guhanura inyungu (andika nibura orders 2 zemejwe kugira tubare average nyayo)."
        }
        val total = orders.sumOf { it.amount }
        val avgOrder = total / orders.size
        val lowStock = getProducts(context).filter { !it.isService && it.stock <= 3 }
        val expTotal = expenses.sumOf { it.amount }
        return buildString {
            appendLine("Incama y'ibipimo vy'ukuri (${orders.size} orders zemejwe):")
            appendLine("- Impuzandengo ya order imwe: ${String.format(Locale.US, "%.0f", avgOrder)}")
            appendLine("- Ikigereranyo c'inyungu isigara (Sales - Expenses): ${String.format(Locale.US, "%.0f", total - expTotal)}")
            if (lowStock.isNotEmpty()) {
                appendLine("- Iburira rya stock nke: ${lowStock.joinToString(", ") { "${it.name} (${it.stock})" }}")
            }
            append("- Icitonderwa: Iyi mibare yavuye gusa ku vyo wanditse.")
        }
    }

    fun buildDailyReportText(context: Context): String {
        val s = computeSummary(context)
        val date = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date())
        return "Raporo y'ubucuruzi ($date):\n" +
            "- Abakiriya: ${s.customerCount}\n" +
            "- Ibicuruzwa/Serivisi: ${s.productCount} (stock nke: ${s.lowStockCount})\n" +
            "- Orders zose: ${s.orderCount} (zirindiriye kwemezwa: ${s.pendingApprovalCount})\n" +
            "- Ibigurishijwe vyemejwe: ${String.format(Locale.US, "%.0f", s.approvedSalesTotal)}\n" +
            "- Ivyasohowe (Expenses): ${String.format(Locale.US, "%.0f", s.expensesTotal)}\n" +
            "- Inyungu isigaye: ${String.format(Locale.US, "%.0f", s.netBalance)}"
    }
}

package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.BusinessStore
import com.example.ui.theme.Amber400
import com.example.ui.theme.Cyan400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Obsidian800
import com.example.ui.theme.Obsidian850
import com.example.ui.theme.Rose400
import com.example.ui.theme.Sapphire900
import java.util.Locale

@Composable
fun OwnerBusinessSection(
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    var customers by remember { mutableStateOf(BusinessStore.getCustomers(context)) }
    var products by remember { mutableStateOf(BusinessStore.getProducts(context)) }
    var orders by remember { mutableStateOf(BusinessStore.getOrders(context)) }
    var expenses by remember { mutableStateOf(BusinessStore.getExpenses(context)) }
    var autoRespond by remember { mutableStateOf(BusinessStore.isAutoRespondEnabled(context)) }
    val summary = remember(customers, products, orders, expenses) {
        BusinessStore.computeSummary(context)
    }

    var custName by remember { mutableStateOf("") }
    var custPhone by remember { mutableStateOf("") }
    var prodName by remember { mutableStateOf("") }
    var prodPrice by remember { mutableStateOf("") }
    var prodStock by remember { mutableStateOf("10") }
    var orderCust by remember { mutableStateOf("") }
    var orderItem by remember { mutableStateOf("") }
    var orderAmt by remember { mutableStateOf("") }
    var expTitle by remember { mutableStateOf("") }
    var expAmt by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Daily Business Performance Summary
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Emerald400.copy(alpha = 0.4f), RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Business Dashboard (Live)", style = MaterialTheme.typography.titleSmall, color = Emerald400, fontWeight = FontWeight.Bold)
                Text(
                    "Abakiriya: ${summary.customerCount} · Stock/Serivisi: ${summary.productCount} (nke: ${summary.lowStockCount}) · Orders zirindiriye kwemezwa: ${summary.pendingApprovalCount}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    String.format(
                        Locale.US,
                        "Ibigurishijwe vyemejwe: %.0f · Ivyasohowe: %.0f · Inyungu: %.0f",
                        summary.approvedSalesTotal,
                        summary.expensesTotal,
                        summary.netBalance,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = Cyan400,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val report = BusinessStore.buildDailyReportText(context)
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Business Report", report))
                            onMessage("Raporo yakopiwe!")
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text("Copy Report")
                    }
                    Button(
                        onClick = {
                            val report = BusinessStore.buildDailyReportText(context)
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, report)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(Intent.createChooser(share, "Sangira Raporo")) }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Sapphire900),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = Cyan400)
                        Spacer(Modifier.width(6.dp))
                        Text("Sangira", color = Cyan400)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Auto-respond ku bakiriya (iyo uruhusha ruriho)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = autoRespond,
                        onCheckedChange = {
                            autoRespond = it
                            BusinessStore.setAutoRespondEnabled(context, it)
                        },
                    )
                }
            }
        }

        val forecastText = remember(customers, products, orders, expenses) {
            BusinessStore.computeForecastText(context)
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Obsidian800,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Cyan400.copy(alpha = 0.25f), RoundedCornerShape(14.dp)),
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Analytics & Forecasting (Real Data)", style = MaterialTheme.typography.labelLarge, color = Cyan400, fontWeight = FontWeight.SemiBold)
                Text(forecastText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Orders & Sales with Owner Approval Gate
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.ReceiptLong, contentDescription = null, tint = Amber400)
                    Text("Orders & Owner Approval Gate", style = MaterialTheme.typography.titleSmall)
                }
                OutlinedTextField(value = orderCust, onValueChange = { orderCust = it }, label = { Text("Umukiriya") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = orderItem, onValueChange = { orderItem = it }, label = { Text("Igicuruzwa") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = orderAmt, onValueChange = { orderAmt = it }, label = { Text("Igiciro") }, singleLine = true, modifier = Modifier.weight(0.6f))
                }
                Button(
                    onClick = {
                        orders = BusinessStore.addOrder(context, orderCust, orderItem, orderAmt.toDoubleOrNull() ?: 0.0)
                        orderCust = ""; orderItem = ""; orderAmt = ""
                        onMessage("Order yongeweko (irindiriye kwemezwa na Bosi).")
                    },
                    enabled = orderItem.isNotBlank() || orderCust.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("biz_add_order_button"),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Andika Order")
                }
                orders.take(6).forEach { o ->
                    Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${o.customerName} · ${o.itemSummary}", style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "${String.format(Locale.US, "%.0f", o.amount)} · Status: ${o.status}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (o.status == "awaiting_approval") Amber400 else Emerald400,
                                )
                            }
                            if (o.status == "awaiting_approval") {
                                OutlinedButton(
                                    onClick = {
                                        orders = BusinessStore.updateOrderStatus(context, o.id, "approved")
                                        onMessage("Order yemejwe na Bosi!")
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = "Approve", tint = Emerald400, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Emeza")
                                }
                            }
                            IconButton(onClick = { orders = BusinessStore.deleteOrder(context, o.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Siba", tint = Rose400, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        // Customers
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.PersonAdd, contentDescription = null, tint = Cyan400)
                    Text("Abakiriya (${customers.size})", style = MaterialTheme.typography.titleSmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = custName, onValueChange = { custName = it }, label = { Text("Izina") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = custPhone, onValueChange = { custPhone = it }, label = { Text("Telefone") }, singleLine = true, modifier = Modifier.weight(0.9f))
                }
                OutlinedButton(
                    onClick = {
                        customers = BusinessStore.addCustomer(context, custName, custPhone)
                        custName = ""; custPhone = ""
                    },
                    enabled = custName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Andikisha Umukiriya") }
                customers.take(5).forEach { c ->
                    Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(c.name, style = MaterialTheme.typography.labelLarge)
                                if (c.phone.isNotBlank()) Text(c.phone, style = MaterialTheme.typography.labelSmall, color = Cyan400)
                            }
                            IconButton(onClick = { customers = BusinessStore.deleteCustomer(context, c.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Siba", tint = Rose400, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        // Products & Inventory
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = Emerald400)
                    Text("Ibicuruzwa & Stock (${products.size})", style = MaterialTheme.typography.titleSmall)
                }
                OutlinedTextField(value = prodName, onValueChange = { prodName = it }, label = { Text("Izina ry'igicuruzwa") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = prodPrice, onValueChange = { prodPrice = it }, label = { Text("Igiciro") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = prodStock, onValueChange = { prodStock = it }, label = { Text("Stock") }, singleLine = true, modifier = Modifier.weight(0.7f))
                }
                OutlinedButton(
                    onClick = {
                        products = BusinessStore.addProduct(context, prodName, prodPrice.toDoubleOrNull() ?: 0.0, prodStock.toIntOrNull() ?: 0, false)
                        prodName = ""; prodPrice = ""
                    },
                    enabled = prodName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Ongerako mu bubiko") }
                products.take(5).forEach { p ->
                    Surface(shape = RoundedCornerShape(10.dp), color = Obsidian800, modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.name, style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "Igiciro: ${String.format(Locale.US, "%.0f", p.price)} · Stock: ${p.stock}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (p.stock <= 3) Amber400 else Emerald400,
                                )
                            }
                            OutlinedButton(onClick = { products = BusinessStore.adjustStock(context, p.id, -1) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("-1") }
                            Spacer(Modifier.width(4.dp))
                            OutlinedButton(onClick = { products = BusinessStore.adjustStock(context, p.id, +1) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("+1") }
                        }
                    }
                }
            }
        }

        // Expenses Tracker
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Obsidian850,
            modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ivyasohowe (Expense Tracker)", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = expTitle, onValueChange = { expTitle = it }, label = { Text("Impamvu") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = expAmt, onValueChange = { expAmt = it }, label = { Text("Amafaranga") }, singleLine = true, modifier = Modifier.weight(0.7f))
                }
                OutlinedButton(
                    onClick = {
                        expenses = BusinessStore.addExpense(context, expTitle, expAmt.toDoubleOrNull() ?: 0.0)
                        expTitle = ""; expAmt = ""
                    },
                    enabled = expTitle.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text("Andika Icasohowe") }
                expenses.take(4).forEach { e ->
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("${e.title} · ${String.format(Locale.US, "%.0f", e.amount)}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = { expenses = BusinessStore.deleteExpense(context, e.id) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Siba", tint = Rose400, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

package com.cashtracker.app.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.UUID

data class Customer(val id: String = UUID.randomUUID().toString(), val name: String, val code: String = "") {
    init { require(name.isNotBlank()) }
}

enum class PaymentMethod { CASH, FAWRY, OTHER }

data class Payment(val id: String = UUID.randomUUID().toString(), val amount: BigDecimal, val method: PaymentMethod, val reference: String = "") {
    init { require(amount.signum() > 0); require(amount.stripTrailingZeros().scale() <= 2) }
}

data class Invoice(val id: String = UUID.randomUUID().toString(), val customer: Customer, val number: String, val amount: BigDecimal, val payments: List<Payment> = emptyList(), val notes: String = "") {
    init {
        require(number.isNotBlank())
        require(amount.signum() >= 0 && amount.stripTrailingZeros().scale() <= 2)
        require(payments.map { it.id }.distinct().size == payments.size)
    }
    val paid: BigDecimal get() = payments.fold(BigDecimal.ZERO) { sum, p -> sum + p.amount }
    val remaining: BigDecimal get() = amount - paid
    val statusArabic: String get() = when {
        remaining.signum() == 0 -> "خالص"
        remaining.signum() > 0 -> "باقي " + remaining.setScale(2, RoundingMode.UNNECESSARY).toPlainString()
        else -> "زيادة " + remaining.abs().setScale(2, RoundingMode.UNNECESSARY).toPlainString()
    }
}

data class CollectionSheet(val id: String = UUID.randomUUID().toString(), val number: String, val agentCode: String, val agentName: String, val date: LocalDate, val invoices: List<Invoice> = emptyList()) {
    init { require(invoices.map { it.id }.distinct().size == invoices.size) }
    val total: BigDecimal get() = invoices.fold(BigDecimal.ZERO) { sum, i -> sum + i.amount }
    val paid: BigDecimal get() = invoices.fold(BigDecimal.ZERO) { sum, i -> sum + i.paid }
    val remaining: BigDecimal get() = total - paid
    fun pages(rowsPerPage: Int): List<List<Invoice>> {
        require(rowsPerPage > 0)
        return if (invoices.isEmpty()) listOf(emptyList()) else invoices.chunked(rowsPerPage)
    }
}

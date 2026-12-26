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

/** Company remittance is distinct from a customer's payment, even if both use Fawry. */
data class CompanyRemittance(val id: String = UUID.randomUUID().toString(), val amount: BigDecimal, val date: LocalDate = LocalDate.now()) {
    init {
        require(id.matches(Regex("[a-zA-Z0-9-]{1,80}")))
        require(amount.signum() > 0 && amount.stripTrailingZeros().scale() <= 2)
    }
}
enum class RemittanceStatus { NONE, PARTIAL, COMPLETE, EXCESS, NO_COLLECTION }

data class CollectionSheet(val id: String = UUID.randomUUID().toString(), val number: String, val agentCode: String, val agentName: String, val date: LocalDate, val invoices: List<Invoice> = emptyList(), val remittances: List<CompanyRemittance> = emptyList()) {
    init {
        require(invoices.map { it.id }.distinct().size == invoices.size)
        require(remittances.map { it.id }.distinct().size == remittances.size)
        require(remittances.none { r -> invoices.any { inv -> inv.payments.any { it.id == r.id } } })
    }
    val total: BigDecimal get() = invoices.fold(BigDecimal.ZERO) { sum, i -> sum + i.amount }
    val paid: BigDecimal get() = invoices.fold(BigDecimal.ZERO) { sum, i -> sum + i.paid }
    val remaining: BigDecimal get() = total - paid
    val outstandingCustomers: BigDecimal get() = invoices.fold(BigDecimal.ZERO) { sum, i -> sum + i.remaining.max(BigDecimal.ZERO) }
    val customerCredit: BigDecimal get() = invoices.fold(BigDecimal.ZERO) { sum, i -> sum + i.remaining.negate().max(BigDecimal.ZERO) }
    val remitted: BigDecimal get() = remittances.fold(BigDecimal.ZERO) { sum, r -> sum + r.amount }
    val remittanceBalance: BigDecimal get() = paid - remitted
    val pendingRemittance: BigDecimal get() = remittanceBalance.max(BigDecimal.ZERO)
    val excessRemittance: BigDecimal get() = remittanceBalance.negate().max(BigDecimal.ZERO)
    val remittanceStatus: RemittanceStatus get() = when {
        remittanceBalance.signum() < 0 -> RemittanceStatus.EXCESS
        paid.signum() == 0 -> RemittanceStatus.NO_COLLECTION
        remittanceBalance.signum() == 0 -> RemittanceStatus.COMPLETE
        remitted.signum() == 0 -> RemittanceStatus.NONE
        else -> RemittanceStatus.PARTIAL
    }
    fun addRemittance(entry:CompanyRemittance):CollectionSheet {
        require(entry.amount <= pendingRemittance) { "Remittance exceeds collected balance" }
        return copy(remittances=remittances+entry)
    }
    fun pages(rowsPerPage: Int): List<List<Invoice>> {
        require(rowsPerPage > 0)
        return if (invoices.isEmpty()) listOf(emptyList()) else invoices.chunked(rowsPerPage)
    }
}

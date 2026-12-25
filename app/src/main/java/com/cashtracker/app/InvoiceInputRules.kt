package com.cashtracker.app

/** Convert decimal digits to ASCII without parsing as a number (leading zeros stay). */
internal fun invoiceDigits(value: String): String = buildString {
    value.forEach { ch -> if(Character.isDigit(ch)) { val n=Character.digit(ch,10); if(n in 0..9)append(n) } }
}
internal fun isInvoiceDigits(value: String): Boolean =
    value.isNotEmpty() && value.all { Character.isDigit(it) && Character.digit(it,10) in 0..9 }


internal fun paymentStatusText(total: java.math.BigDecimal, paid: java.math.BigDecimal): String {
    val remaining=total.subtract(paid)
    return when(remaining.signum()){
        0 -> "خالص"
        1 -> "باقي "+remaining.stripTrailingZeros().toPlainString()
        else -> "زيادة سداد "+remaining.abs().stripTrailingZeros().toPlainString()
    }
}
internal fun printedInvoiceNotes(manual:String,total:java.math.BigDecimal,paid:java.math.BigDecimal):String{
    val status=paymentStatusText(total,paid)
    val note=manual.trim()
    return if(note.isBlank()||note==status)status else status+" - "+note
}

/** Numeric collection identities compare consistently across Arabic/Western digit scripts. */
internal fun collectionNumberKey(value:String):String {
    val v=value.trim()
    return if(isInvoiceDigits(v))invoiceDigits(v).toBigInteger().toString() else v.lowercase(java.util.Locale.ROOT)
}
internal fun nextCollectionNumber(numbers:List<String>):String {
    val biggest=numbers.map{it.trim()}.filter{isInvoiceDigits(it)}.map{invoiceDigits(it).toBigInteger()}.maxOrNull() ?: java.math.BigInteger.ZERO
    return biggest.add(java.math.BigInteger.ONE).toString()
}

package dev.sexywallet.data

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class ItemType(val label: String, val plural: String) {
    UPI("UPI", "UPI"),
    CARD("Card", "Cards"),
    BANK("Bank", "Banks"),
    ID("ID", "IDs"),
}

@Serializable
data class WalletItem(
    val id: String = UUID.randomUUID().toString(),
    val type: ItemType,
    val title: String,
    val fields: Map<String, String> = emptyMap(),
    val theme: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
) {
    operator fun get(key: String): String = fields[key].orEmpty()
}

enum class InputKind { TEXT, NUMBER, CARD_NUMBER, EXPIRY, PHONE, EMAIL, UPPER }

data class FieldSpec(
    val key: String,
    val label: String,
    val sensitive: Boolean = false,
    val kind: InputKind = InputKind.TEXT,
    val options: List<String> = emptyList(),
    val multiline: Boolean = false,
    val placeholder: String = "",
)

object Specs {
    val upi = listOf(
        FieldSpec("upi", "UPI ID", placeholder = "name@okhdfcbank", kind = InputKind.EMAIL),
        FieldSpec("name", "Payee name"),
        FieldSpec("bank", "Bank / App", placeholder = "HDFC · GPay"),
        FieldSpec("phone", "Linked mobile", kind = InputKind.PHONE),
        FieldSpec("upiPin", "UPI PIN", sensitive = true, kind = InputKind.NUMBER),
        FieldSpec("note", "Notes", multiline = true),
    )
    val card = listOf(
        FieldSpec("kind", "Card type", options = listOf("Debit", "Credit", "Prepaid", "Forex")),
        FieldSpec("number", "Card number", sensitive = true, kind = InputKind.CARD_NUMBER),
        FieldSpec("holder", "Name on card", kind = InputKind.UPPER),
        FieldSpec("expiry", "Expiry", kind = InputKind.EXPIRY, placeholder = "MM/YY"),
        FieldSpec("cvv", "CVV", sensitive = true, kind = InputKind.NUMBER),
        FieldSpec("pin", "ATM PIN", sensitive = true, kind = InputKind.NUMBER),
        FieldSpec("bank", "Bank or issuer"),
        FieldSpec("note", "Notes", multiline = true),
    )
    val bank = listOf(
        FieldSpec("bank", "Bank name"),
        FieldSpec("holder", "Account holder"),
        FieldSpec("account", "Account number", sensitive = true, kind = InputKind.NUMBER),
        FieldSpec("ifsc", "IFSC", kind = InputKind.UPPER, placeholder = "HDFC0001234"),
        FieldSpec("accType", "Account type", options = listOf("Savings", "Current", "Salary", "NRE", "NRO", "FD")),
        FieldSpec("branch", "Branch"),
        FieldSpec("customerId", "Customer or net banking ID", sensitive = true),
        FieldSpec("note", "Notes", multiline = true),
    )
    val id = listOf(
        FieldSpec(
            "docType", "Document",
            options = listOf("Aadhaar", "PAN", "DigiLocker", "Driving Licence", "Passport", "Voter ID", "ABHA", "Other"),
        ),
        FieldSpec("number", "Number / ID", sensitive = true, kind = InputKind.UPPER),
        FieldSpec("name", "Name on document"),
        FieldSpec("fatherName", "Father's name"),
        FieldSpec("dob", "Date of birth", placeholder = "DD/MM/YYYY"),
        FieldSpec("gender", "Gender"),
        FieldSpec("address", "Address", multiline = true),
        FieldSpec("issued", "Issued on", placeholder = "DD/MM/YYYY"),
        FieldSpec("expiry", "Valid till", placeholder = "DD/MM/YYYY"),
        FieldSpec("extra", "Linked mobile / email"),
        FieldSpec("note", "Notes", multiline = true),
    )

    fun of(type: ItemType) = when (type) {
        ItemType.UPI -> upi
        ItemType.CARD -> card
        ItemType.BANK -> bank
        ItemType.ID -> id
    }

    /** The headline value shown on the face of the card. */
    fun primaryKey(type: ItemType) = when (type) {
        ItemType.UPI -> "upi"
        ItemType.CARD -> "number"
        ItemType.BANK -> "account"
        ItemType.ID -> "number"
    }
}

object CardNetwork {
    fun detect(number: String): String {
        val n = number.filter(Char::isDigit)
        if (n.isEmpty()) return ""
        val p2 = n.take(2).toIntOrNull() ?: 0
        val p4 = n.take(4).toIntOrNull() ?: 0
        val p3 = n.take(3).toIntOrNull() ?: 0
        return when {
            n.startsWith("4") -> "VISA"
            p2 in 51..55 || p4 in 2221..2720 -> "mastercard"
            p2 == 34 || p2 == 37 -> "AMEX"
            n.startsWith("6011") || (p2 == 65 && p3 !in 652..653) -> "DISCOVER"
            p2 == 60 || p2 == 81 || p2 == 82 || p3 == 508 || p3 in 652..653 -> "RuPay"
            p2 == 36 || p2 == 38 || p3 in 300..305 -> "Diners"
            p4 in 3528..3589 -> "JCB"
            else -> ""
        }
    }
}

fun groupDigits(raw: String, size: Int = 4): String =
    raw.filter(Char::isDigit).chunked(size).joinToString(" ")

fun maskTail(raw: String, visible: Int = 4): String {
    val clean = raw.replace(" ", "")
    if (clean.length <= visible) return clean
    return "•••• " + clean.takeLast(visible)
}

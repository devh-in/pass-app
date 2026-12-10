package dev.sexywallet.data

/** Sample wallet shown in demo mode. Never saved, never mixed with real items. */
object Demo {
    val items = listOf(
        WalletItem("demo-c1", ItemType.CARD, "Regalia Gold",
            mapOf("kind" to "Credit", "number" to "5241830012774821", "holder" to "ARJUN MEHTA", "expiry" to "09/29",
                "cvv" to "417", "bank" to "HDFC Bank"), theme = 0, createdAt = 1763700000000),
        WalletItem("demo-c2", ItemType.CARD, "Debit",
            mapOf("kind" to "Debit", "number" to "4718260093113390", "holder" to "ARJUN MEHTA", "expiry" to "03/28",
                "cvv" to "902", "bank" to "SBI"), theme = 2, createdAt = 1763600000000),
        WalletItem("demo-c3", ItemType.CARD, "RuPay Select",
            mapOf("kind" to "Debit", "number" to "6522940011207712", "holder" to "ARJUN MEHTA", "expiry" to "11/30",
                "bank" to "Axis Bank"), theme = 6, createdAt = 1763500000000),
        WalletItem("demo-u1", ItemType.UPI, "Primary UPI",
            mapOf("upi" to "arjun.mehta@okhdfcbank", "name" to "Arjun Mehta", "bank" to "HDFC · GPay", "phone" to "9876543210"),
            theme = 3, createdAt = 1763650000000),
        WalletItem("demo-u2", ItemType.UPI, "PhonePe",
            mapOf("upi" to "9876543210@ybl", "name" to "Arjun Mehta", "bank" to "SBI · PhonePe"), theme = 8, createdAt = 1763550000000),
        WalletItem("demo-b1", ItemType.BANK, "Salary account",
            mapOf("bank" to "HDFC Bank", "holder" to "Arjun Mehta", "account" to "50100248193377", "ifsc" to "HDFC0001234",
                "accType" to "Salary", "branch" to "Koramangala, Bengaluru"), theme = 5, createdAt = 1763450000000),
        WalletItem("demo-i1", ItemType.ID, "Aadhaar",
            mapOf("docType" to "Aadhaar", "number" to "482937164205", "name" to "Arjun Mehta", "dob" to "14/02/1996",
                "gender" to "Male", "address" to "12, 4th Cross, Koramangala, Bengaluru, Karnataka, 560034"),
            theme = 1, createdAt = 1763400000000),
        WalletItem("demo-i2", ItemType.ID, "PAN",
            mapOf("docType" to "PAN", "number" to "BXKPM4821Q", "name" to "ARJUN MEHTA", "dob" to "14/02/1996"),
            theme = 9, createdAt = 1763350000000),
    )
}

/** Aadhaar and payment cards are only ever stored encrypted. */
fun WalletItem.needsEncryption(): Boolean =
    type == ItemType.CARD || (type == ItemType.ID && this["docType"] == "Aadhaar") ||
        (type == ItemType.BANK && this["netPass"].isNotBlank())

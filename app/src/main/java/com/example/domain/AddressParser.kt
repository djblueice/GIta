package com.example.domain

data class ParsedLabelResult(
    val address: String,
    val recipientName: String,
    val candidateLines: List<String>
)

object AddressParser {

    private val streetPrefixRegex = Regex(
        pattern = """\b(via|viale|v\.le|piazza|p\.zza|p\.za|piazzale|corso|c\.so|largo|vicolo|strada|str\.|contrada|localit[àa]|loc\.|traversa|lungomare|lungotevere|lungarno|circonvallazione|salita|discesa|galleria|borgo|frazione|fraz\.|st\.|street|ave|avenue|road|rd\.|blvd|piazzetta)\b""",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    private val capRegex = Regex("""\b\d{5}\b""")
    private val civicNumberRegex = Regex("""\b\d{1,4}(?:/[a-zA-Z0-9]{1,3}|[a-zA-Z])?\b""")
    private val provinceRegex = Regex("""\b[A-Z]{2}\b""")

    private val noiseKeywords = listOf(
        "mittente", "sender", "from:", "tracking", "codice", "barcode", "spedizione",
        "collo", "peso", "weight", "kg", "corriere", "gls", "dhl", "brt", "ups",
        "fedex", "poste", "sda", "amazon", "order", "ordine", "fattura", "bolla",
        "contrassegno", "note:", "tel:", "phone:", "data:", "date:"
    )

    private val recipientHeaderRegex = Regex(
        pattern = """^(destinatario|dest\.?|recipient|to|consegna a|spedire a)\s*:?\s*(.*)$""",
        options = setOf(RegexOption.IGNORE_CASE)
    )

    fun parse(rawText: String): ParsedLabelResult {
        val rawLines = rawText
            .lines()
            .map { it.replace(Regex("""\s+"""), " ").trim() }
            .filter { it.length >= 2 }
            .distinct()

        val cleanedLines = rawLines.filterNot { line ->
            val lower = line.lowercase()
            val digitsOnly = line.count { it.isDigit() }
            val looksLikeTrackingCode = digitsOnly >= 8 && !streetPrefixRegex.containsMatchIn(line)
            val isPureNoise = noiseKeywords.any { kw ->
                lower == kw || lower.startsWith("$kw ") && !capRegex.containsMatchIn(line) && !streetPrefixRegex.containsMatchIn(line)
            }
            looksLikeTrackingCode || isPureNoise
        }

        // Find best street line
        val streetIndex = cleanedLines.indexOfFirst { line ->
            streetPrefixRegex.containsMatchIn(line)
        }.let { idx ->
            if (idx >= 0) idx
            else cleanedLines.indexOfFirst { line ->
                civicNumberRegex.containsMatchIn(line) && line.any { it.isLetter() } && !capRegex.containsMatchIn(line)
            }
        }

        // Find best CAP / City line (typically after street line or anywhere)
        val capIndex = cleanedLines.indexOfFirst { line ->
            capRegex.containsMatchIn(line)
        }

        var recipientName = ""
        val addressParts = mutableListOf<String>()

        if (streetIndex >= 0) {
            val streetLine = cleanedLines[streetIndex]
                .replace(Regex("""^(indirizzo|address|via/piazza)\s*:?\s*""", RegexOption.IGNORE_CASE), "")
                .trim()
            addressParts.add(streetLine)

            // Look immediately above street line for recipient name
            if (streetIndex > 0) {
                val above = cleanedLines[streetIndex - 1]
                val headerMatch = recipientHeaderRegex.find(above)
                recipientName = if (headerMatch != null) {
                    headerMatch.groupValues[2].trim()
                } else if (!capRegex.containsMatchIn(above) && above.length in 3..60) {
                    above
                } else {
                    ""
                }
            }

            if (capIndex > streetIndex) {
                addressParts.add(cleanedLines[capIndex])
            } else if (streetIndex + 1 < cleanedLines.size) {
                val nextLine = cleanedLines[streetIndex + 1]
                if (capRegex.containsMatchIn(nextLine) || provinceRegex.containsMatchIn(nextLine)) {
                    addressParts.add(nextLine)
                }
            }
        } else if (capIndex >= 0) {
            if (capIndex > 0) {
                addressParts.add(cleanedLines[capIndex - 1])
            }
            addressParts.add(cleanedLines[capIndex])
        } else if (cleanedLines.isNotEmpty()) {
            // Fallback: pick up to 2 most plausible address-like lines
            addressParts.addAll(cleanedLines.take(2))
        }

        // Also check explicit "Destinatario: Name" anywhere if recipient still empty
        if (recipientName.isEmpty()) {
            for (line in rawLines) {
                val match = recipientHeaderRegex.find(line)
                if (match != null && match.groupValues[2].isNotBlank()) {
                    recipientName = match.groupValues[2].trim()
                    break
                }
            }
        }

        val combinedAddress = addressParts
            .distinct()
            .joinToString(", ")
            .take(300)

        return ParsedLabelResult(
            address = combinedAddress,
            recipientName = recipientName.take(120),
            candidateLines = cleanedLines.take(12)
        )
    }
}

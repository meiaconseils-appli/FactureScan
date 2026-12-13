package com.meia.facturescan.model

/**
 * Valeur d'un champ extrait ou saisi.
 * status distingue : EXTRAIT (OCR), CORRIGE (modifié par l'utilisateur), ABSENT.
 */
data class FieldValue(
    var value: String = "",
    var status: FieldStatus = FieldStatus.ABSENT,
    var confidence: Float = 0f
)

enum class FieldStatus { EXTRAIT, CORRIGE, ABSENT }

data class Invoice(
    var date: FieldValue = FieldValue(),
    var restaurant: FieldValue = FieldValue(),
    var adresse: FieldValue = FieldValue(),
    var numeroFacture: FieldValue = FieldValue(),
    var montantHT: FieldValue = FieldValue(),
    var tps: FieldValue = FieldValue(),
    var tvq: FieldValue = FieldValue(),
    var totalTTC: FieldValue = FieldValue(),
    var devise: String = "CAD"
) {
    /** Contrôle arithmétique HT + TPS + TVQ = TTC (tolérance en dollars). */
    fun checkTotals(tolerance: Double = 0.02): Boolean {
        val ht = montantHT.value.toDoubleOrNull() ?: return false
        val tps = tps.value.toDoubleOrNull() ?: return false
        val tvq = tvq.value.toDoubleOrNull() ?: return false
        val ttc = totalTTC.value.toDoubleOrNull() ?: return false
        return kotlin.math.abs(ht + tps + tvq - ttc) <= tolerance
    }

    /** Clé de détection de doublons : fournisseur normalisé + numéro de facture. */
    fun duplicateKey(): String =
        normalize(restaurant.value) + "|" + normalize(numeroFacture.value)

    companion object {
        fun normalize(s: String): String =
            s.trim().lowercase()
                .replace(Regex("[\\s'’\\-.,/]+"), "")
    }
}

data class ArchivePlan(
    var cheminDossier: String,   // ex: Factures/2026/12-décembre/L'ÉPICURIEN
    var nomFichier: String,      // ex: 2026-12-12_L'ÉPICURIEN_142463-3_28.74-CAD.pdf
    var cheminRelatif: String    // cheminDossier + "/" + nomFichier
)

data class PendingInvoice(
    val invoice: Invoice,
    val imagePaths: List<String>,
    var archivePlan: ArchivePlan? = null,
    var duplicate: Boolean = false
)

data class OperationResult(
    val invoice: Invoice,
    val success: Boolean,
    val message: String,
    val archivePath: String? = null,
    val excelRow: Int? = null
)

object QuebecTax {
    const val TAUX_TPS = 0.05
    const val TAUX_TVQ = 0.09975
}

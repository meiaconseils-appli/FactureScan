package com.meia.facturescan.model

import java.time.LocalDate

/**
 * Règles de classement (EF-06) :
 *  - arborescence : Factures/AAAA/MM-Mois/Fournisseur/
 *  - nom : AAAA-MM-JJ_Fournisseur_NumeroFacture_Montant-Devise.pdf
 *  - nettoyage des caractères interdits, longueur limitée.
 */
object ArchivePlanner {

    private val MOIS = listOf(
        "janvier", "février", "mars", "avril", "mai", "juin",
        "juillet", "août", "septembre", "octobre", "novembre", "décembre"
    )

    fun sanitize(s: String, maxLen: Int = 50): String =
        s.trim().replace(Regex("""[\\/:*?"<>|&%$#]"""), "-")
            .replace(Regex("""\s+"""), "_")
            .take(maxLen).trimEnd('-', '_')

    fun plan(invoice: Invoice, ext: String = "pdf"): ArchivePlan {
        // Date de facture par défaut ; date du jour si absente (jamais inventée).
        val date = try {
            LocalDate.parse(invoice.date.value.ifBlank { LocalDate.now().toString() })
        } catch (e: Exception) { LocalDate.now() }

        val fournisseur = sanitize(invoice.restaurant.value.ifBlank { "A_CLASSER" }, 40)

        val dossierMois = "%02d-%s".format(date.monthValue, MOIS[date.monthValue - 1])
        val dossier = "Factures/${date.year}/$dossierMois/$fournisseur"

        val num = sanitize(invoice.numeroFacture.value.ifBlank { "SANS-NUMERO" }, 25)
        val montant = invoice.totalTTC.value.ifBlank { "0.00" }
        val nom = "${date}_${fournisseur}_${num}_${montant}-${invoice.devise}.$ext"

        return ArchivePlan(dossier, nom, "$dossier/$nom")
    }
}

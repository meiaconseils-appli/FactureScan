package com.meia.facturescan.ocr

import android.content.Context
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.meia.facturescan.model.FieldStatus
import com.meia.facturescan.model.FieldValue
import com.meia.facturescan.model.Invoice
import kotlinx.coroutines.tasks.await

/**
 * OCR 100 % local via ML Kit (modèle embarqué dans l'APK).
 * Aucune donnée ne quitte le téléphone.
 */
object OcrEngine {

    suspend fun recognize(context: Context, imagePath: String): String {
        val bitmap = BitmapFactory.decodeFile(imagePath)
            ?: throw IllegalStateException("Image illisible : $imagePath")
        val image = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val result = recognizer.process(image).await()
        return result.textBlocks.joinToString("\n") { it.text }
    }
}

/**
 * Extraction heuristique des champs à partir du texte OCR.
 * Aucune valeur n'est inventée : un champ introuvable reste ABSENT.
 */
object FieldExtractor {

    private val MONTANT = Regex("""(\d{1,3}(?:[ \u00A0]\d{3})*|\d+)[.,](\d{2})""")
    private val DATE_ISO = Regex("""\b(20\d{2})-(\d{2})-(\d{2})\b""")
    private val DATE_FR = Regex("""\b(\d{1,2})[/\-.](\d{1,2})[/\-.](20\d{2})\b""")

    fun extract(text: String): Invoice {
        val inv = Invoice()
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val upper = lines.map { it.uppercase() }

        // --- Nom du restaurant : premières lignes non numériques, non mots-clés ---
        val motsCles = listOf("FACTURE", "REÇU", "RECU", "RECEIPT", "INVOICE", "CLIENT", "SERVEUR", "TABLE")
        inv.restaurant = FieldValue(
            lines.firstOrNull { l ->
                l.length in 3..40 && !l.any { it.isDigit() } &&
                    motsCles.none { l.uppercase().contains(it) }
            } ?: "", FieldStatus.EXTRAIT, 0.6f
        )

        // --- Date ---
        DATE_ISO.find(text)?.let { m ->
            inv.date = FieldValue("${m.groupValues[1]}-${m.groupValues[2]}-${m.groupValues[3]}", FieldStatus.EXTRAIT, 0.8f)
        } ?: run {
            DATE_FR.find(text)?.let { m ->
                val (j, mo, a) = Triple(m.groupValues[1], m.groupValues[2], m.groupValues[3])
                inv.date = FieldValue("$a-${mo.padStart(2, '0')}-${j.padStart(2, '0')}", FieldStatus.EXTRAIT, 0.8f)
            }
        }

        // --- Montants par libellé ---
        fun montantApres(predicat: (String) -> Boolean): Double? {
            for ((i, l) in upper.withIndex()) {
                if (predicat(l)) {
                    MONTANT.findAll(l).lastOrNull()?.let { return it.value.parseMontant() }
                    if (i + 1 < upper.size) {
                        upper[i + 1].let { n ->
                            if (MONTANT.containsMatchIn(n) && n.none { it.isLetter() })
                                return MONTANT.findAll(n).last().value.parseMontant()
                        }
                    }
                }
            }
            return null
        }

        val tps = montantApres { it.contains("TPS") || it.contains("GST") || it.contains("TAXE 5") }
        val tvq = montantApres { it.contains("TVQ") || it.contains("QST") || it.contains("TAXE 9") }
        val ttc = montantApres { it.contains("TOTAL") && !it.contains("SOUS-TOTAL") && !it.contains("AVANT") }
        val sousTotal = montantApres { it.contains("SOUS-TOTAL") || it.contains("SUBTOTAL") }

        val ttcVal = ttc ?: MONTANT.findAll(text).mapNotNull { it.value.parseMontant() }.maxOrNull()
        ttcVal?.let { inv.totalTTC = FieldValue(fmt(it), FieldStatus.EXTRAIT, if (ttc != null) 0.8f else 0.4f) }
        tps?.let { inv.tps = FieldValue(fmt(it), FieldStatus.EXTRAIT, 0.7f) }
        tvq?.let { inv.tvq = FieldValue(fmt(it), FieldStatus.EXTRAIT, 0.7f) }
        (sousTotal ?: ttcVal?.let { t -> if (tps != null || tvq != null) t - (tps ?: 0.0) - (tvq ?: 0.0) else null })
            ?.let { inv.montantHT = FieldValue(fmt(it), FieldStatus.EXTRAIT, 0.5f) }

        // --- Numéro de facture / reçu ---
        val numFacture = Regex("""(?i)(?:facture|re[uç]u|invoice|receipt|no\.?|n°|#)\s*[:\s]?\s*([A-Z0-9][A-Z0-9\-/]{2,20})""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1)
        if (numFacture != null) inv.numeroFacture = FieldValue(numFacture, FieldStatus.EXTRAIT, 0.5f)

        // --- Adresse : ligne contenant un code postal ou un type de voie ---
        val adresse = lines.firstOrNull { l ->
            Regex("""[A-Z]\d[A-Z]\s?\d[A-Z]\d""").containsMatchIn(l) ||
                Regex("""(?i)\b(av\.|avenue|rue|boul\.|blvd|street|rd|road)\b""").containsMatchIn(l)
        }
        adresse?.let { inv.adresse = FieldValue(it, FieldStatus.EXTRAIT, 0.6f) }

        return inv
    }

    fun String.parseMontant(): Double? =
        replace(" ", "").replace("\u00A0", "").replace(",", ".").toDoubleOrNull()

    fun fmt(d: Double): String = String.format(java.util.Locale.CANADA_FRENCH, "%.2f", d)
}

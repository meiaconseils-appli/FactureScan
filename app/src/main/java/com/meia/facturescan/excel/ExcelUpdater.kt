package com.meia.facturescan.excel

import com.meia.facturescan.model.Invoice
import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.Row
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * Mise à jour du classeur .xlsx via Apache POI (EF-07) :
 *  - détection de l'en-tête et mapping colonnes/champs
 *  - ajout en première ligne vide, jamais d'écrasement d'une cellule renseignée
 *  - relecture de la ligne après écriture pour confirmer
 *  - détection de doublons fournisseur + numéro de facture
 *
 * Compatible avec le classeur « Factures de restauration » (version avec colonne Devise) :
 * Date | Restaurant | Adresse | N° facture | Montant HT | Devise | TPS | TVQ | Total TTC
 */
object ExcelUpdater {

    /** Champs attendus, dans n'importe quel ordre de colonnes. */
    private val CHAMPS = listOf(
        "date", "restaurant", "adresse", "numeroFacture",
        "montantHT", "devise", "tps", "tvq", "totalTTC"
    )

    /** Normalisation d'un libellé : minuscules, sans espaces ni symboles monétaires. */
    private fun norm(s: String) =
        s.trim().lowercase().replace(Regex("""[\s$()€_]+"""), "")

    /** Associe un libellé d'en-tête à un champ. */
    private fun headerToField(header: String): String? {
        val h = norm(header)
        if (h.isBlank()) return null
        return when {
            h == "date" -> "date"
            h.contains("restaurant") || h.contains("etablissement") || h.contains("fournisseur") -> "restaurant"
            h.contains("adresse") -> "adresse"
            (h.contains("facture") || h.contains("n°") || h.contains("numero")) && h.contains("date").not() -> "numeroFacture"
            h.contains("ht") || h.contains("soustotal") || h.contains("subtotal") -> "montantHT"
            h.contains("devise") || h.contains("currency") || h == "monnaie" -> "devise"
            h.contains("tps") || h.contains("gst") -> "tps"
            h.contains("tvq") || h.contains("qst") -> "tvq"
            h.contains("ttc") || h.contains("total") -> "totalTTC"
            else -> null
        }
    }

    /** Trouve l'index des colonnes à partir de la ligne d'en-tête. */
    fun detectColumns(workbook: XSSFWorkbook, sheetName: String): Map<String, Int> {
        val sheet = workbook.getSheet(sheetName) ?: workbook.getSheetAt(0)
        val header: Row = sheet.getRow(sheet.firstRowNum)
            ?: throw IllegalStateException("Aucun en-tête trouvé dans la feuille $sheetName")
        val map = mutableMapOf<String, Int>()
        for (cell in header.toList()) {
            val text = try { cell.stringCellValue } catch (e: Exception) { continue }
            val field = headerToField(text)
            if (field != null && !map.containsKey(field)) map[field] = cell.columnIndex
        }
        // Champs indispensables
        for (f in listOf("date", "restaurant", "tps", "tvq", "totalTTC")) {
            if (!map.containsKey(f))
                throw IllegalStateException("Colonne introuvable pour le champ : $f. Vérifiez les en-têtes de la feuille.")
        }
        return map
    }

    /** Dernière ligne contenant des données (hors ligne TOTAL). */
    private fun lastDataRow(sheet: org.apache.poi.ss.usermodel.Sheet): Int {
        var last = sheet.firstRowNum
        for (r in sheet.firstRowNum..sheet.lastRowNum) {
            val row = sheet.getRow(r) ?: continue
            val hasData = row.toList().any { c ->
                when (c.cellType) {
                    CellType.STRING -> c.stringCellValue.isNotBlank()
                    CellType.NUMERIC -> true
                    CellType.FORMULA -> true
                    else -> false
                }
            }
            val isTotalRow = row.toList().any { c ->
                c.cellType == CellType.STRING && c.stringCellValue.trim().uppercase().contains("TOTAL")
            }
            if (hasData && !isTotalRow) last = r
        }
        return last
    }

    /** Ajoute une ligne et retourne (classeur mis à jour, numéro de ligne). */
    fun appendInvoice(
        original: ByteArray,
        sheetName: String,
        invoice: Invoice,
        columnMap: Map<String, Int>
    ): Pair<ByteArray, Int> {
        val wb = XSSFWorkbook(ByteArrayInputStream(original))
        try {
            val sheet = wb.getSheet(sheetName) ?: wb.getSheetAt(0)
            val insertRowNum = lastDataRow(sheet) + 1

            // Anti-écrasement : la ligne cible doit être vide
            val existing = sheet.getRow(insertRowNum)
            if (existing != null && existing.toList().any {
                    when (it.cellType) {
                        CellType.STRING -> it.stringCellValue.isNotBlank()
                        CellType.NUMERIC, CellType.FORMULA -> true
                        else -> false
                    }
                }) {
                throw IllegalStateException("La ligne d'insertion $insertRowNum n'est pas vide ; écriture annulée.")
            }

            val row: Row = sheet.createRow(insertRowNum)
            val textes = mapOf(
                "date" to invoice.date.value,
                "restaurant" to invoice.restaurant.value,
                "adresse" to invoice.adresse.value,
                "numeroFacture" to invoice.numeroFacture.value,
                "devise" to invoice.devise
            )
            val nombres = mapOf(
                "montantHT" to (invoice.montantHT.value.toDoubleOrNull() ?: 0.0),
                "tps" to (invoice.tps.value.toDoubleOrNull() ?: 0.0),
                "tvq" to (invoice.tvq.value.toDoubleOrNull() ?: 0.0),
                "totalTTC" to (invoice.totalTTC.value.toDoubleOrNull() ?: 0.0)
            )
            for ((field, colIdx) in columnMap) {
                val cell: Cell = row.getCell(colIdx) ?: row.createCell(colIdx)
                textes[field]?.let { cell.setCellValue(it) }
                nombres[field]?.let { cell.setCellValue(it) }
            }

            // Relecture de contrôle (EF-07) : le restaurant doit être présent
            val colResto = columnMap["restaurant"]
            val check = colResto?.let { sheet.getRow(insertRowNum).getCell(it) }
            if (colResto == null || check == null || check.toString().isBlank())
                throw IllegalStateException("Contrôle post-écriture échoué.")

            val bos = ByteArrayOutputStream()
            wb.write(bos)
            return bos.toByteArray() to insertRowNum + 1
        } finally {
            wb.close()
        }
    }

    /** Recherche de doublon dans les lignes existantes (EF-05). */
    fun findDuplicate(
        original: ByteArray,
        sheetName: String,
        invoice: Invoice
    ): Boolean {
        val wb = XSSFWorkbook(ByteArrayInputStream(original))
        try {
            val sheet = wb.getSheet(sheetName) ?: wb.getSheetAt(0)
            val map = try { detectColumns(wb, sheetName) } catch (e: Exception) { return false }
            val colResto = map["restaurant"] ?: return false
            val colNum = map["numeroFacture"] ?: return false
            for (r in sheet.firstRowNum..sheet.lastRowNum) {
                val row = sheet.getRow(r) ?: continue
                val resto = row.getCell(colResto)?.toString()?.trim() ?: continue
                val num = row.getCell(colNum)?.toString()?.trim() ?: ""
                if (resto.isNotBlank() &&
                    Invoice.normalize(resto) == Invoice.normalize(invoice.restaurant.value) &&
                    Invoice.normalize(num) == Invoice.normalize(invoice.numeroFacture.value)
                ) return true
            }
            return false
        } finally {
            wb.close()
        }
    }
}

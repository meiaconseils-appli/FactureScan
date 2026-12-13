package com.meia.facturescan.drive

import android.content.Context
import com.meia.facturescan.excel.ExcelUpdater
import com.meia.facturescan.model.ArchivePlanner
import com.meia.facturescan.model.Invoice
import com.meia.facturescan.model.OperationResult
import com.meia.facturescan.pdf.PdfCreator
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Orchestrateur de l'étape « Confirmer et enregistrer » (EF-04 à EF-08).
 * Ordre strict :
 *  1. sauvegarde du classeur sur Drive
 *  2. vérification doublons (Excel + archives Drive)
 *  3. génération du PDF local
 *  4. téléversement du PDF
 *  5. mise à jour du classeur (téléchargement, ajout, téléversement)
 * Aucune écriture sans confirmation explicite, aucun faux message de succès.
 */
class InvoiceProcessor(
    private val drive: DriveService,
    private val context: Context,
    private val workbookId: String,
    private val workbookName: String,
    private val sheetName: String
) {

    fun save(invoice: Invoice, imagePaths: List<String>): OperationResult {
        val backupId = drive.backupWorkbook(workbookId, workbookName)

        val original = drive.downloadWorkbook(workbookId)
        if (ExcelUpdater.findDuplicate(original, sheetName, invoice)) {
            return OperationResult(
                invoice, false,
                "Doublon détecté : ce restaurant + ce numéro de facture existent déjà dans le classeur."
            )
        }

        val plan = ArchivePlanner.plan(invoice)
        if (drive.fileExists(plan.cheminDossier, plan.nomFichier)) {
            return OperationResult(
                invoice, false,
                "Un document portant ce nom existe déjà dans les archives Drive : ${plan.cheminRelatif}"
            )
        }

        // PDF local (ou renommage du PDF déjà généré)
        val pdfFinal = if (imagePaths.isEmpty()) {
            null
        } else {
            val pdf = PdfCreator.fromImages(context, imagePaths, File(context.cacheDir, "pdf"))
            val target = File(pdf.parentFile, plan.nomFichier)
            if (!pdf.renameTo(target)) {
                return OperationResult(invoice, false, "Échec : impossible de nommer le PDF. Classeur inchangé.")
            }
            target
        }

        // Archivage Drive
        pdfFinal?.let { f ->
            try {
                drive.uploadPdf(f, plan.cheminDossier)
            } catch (e: Exception) {
                return OperationResult(
                    invoice, false,
                    "Échec d'archivage du PDF : ${e.message}. Rien n'a été inscrit dans Excel."
                )
            }
        }

        // Écriture Excel
        return try {
            val map = ExcelUpdater.detectColumns(
                XSSFWorkbook(ByteArrayInputStream(original)), sheetName
            )
            val (bytes, row) = ExcelUpdater.appendInvoice(original, sheetName, invoice, map)
            drive.updateWorkbook(workbookId, bytes)
            OperationResult(
                invoice, true,
                "Facture archivée et ligne $row ajoutée au classeur. Sauvegarde créée ($backupId).",
                archivePath = if (pdfFinal != null) plan.cheminRelatif else null,
                excelRow = row
            )
        } catch (e: Exception) {
            OperationResult(
                invoice, false,
                "Archivage réussi mais échec d'écriture Excel : ${e.message}. " +
                    "Le classeur est inchangé." +
                    (if (pdfFinal != null) " Le PDF est conservé dans les archives (${plan.cheminRelatif})." else "")
            )
        }
    }
}

package com.meia.facturescan.drive

import android.content.Context
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.DriveScopes
import com.google.api.services.drive.model.File as DriveFile

/**
 * Accès Google Drive REST API :
 *  - portée DRIVE_FILE uniquement (seuls les fichiers créés/sélectionnés par l'app)
 *  - téléversement du PDF archivé
 *  - téléchargement / mise à jour du classeur .xlsx
 *  - création d'une copie de sauvegarde avant chaque écriture (EF-07)
 */
class DriveService(private val drive: Drive) {

    companion object {
        fun build(context: Context, accountName: String): DriveService {
            val credential = GoogleAccountCredential.usingOAuth2(
                context, setOf(DriveScopes.DRIVE_FILE)
            ).setSelectedAccountName(accountName)
            val drive = Drive.Builder(
                GoogleNetHttpTransport.newTrustedTransport(),
                GsonFactory.getDefaultInstance(),
                credential
            ).setApplicationName("FactureScan").build()
            return DriveService(drive)
        }

        const val MIME_FOLDER = "application/vnd.google-apps.folder"
        const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    }

    /** Trouve ou crée un dossier imbriqué sous la racine Drive. */
    fun ensureFolder(path: String): String {
        var parentId: String? = null
        for (segment in path.trim('/').split('/').filter { it.isNotBlank() }) {
            parentId = findOrCreateFolder(segment, parentId)
        }
        return parentId!!
    }

    private fun findOrCreateFolder(name: String, parentId: String?): String {
        drive.files().list().setQ(
            buildString {
                append("mimeType='").append(MIME_FOLDER).append("' and name='")
                append(name.replace("'", "\\'")).append("' and trashed=false")
                if (parentId != null) append(" and '").append(parentId).append("' in parents")
                else append(" and 'root' in parents")
            }
        ).execute().files.firstOrNull()?.let { return it.id }

        val meta = DriveFile().setName(name).setMimeType(MIME_FOLDER)
        parentId?.let { meta.parents = listOf(it) }
        return drive.files().create(meta).execute().id
    }

    /** Liste les classeurs .xlsx du Drive pour l'écran de configuration. */
    fun listWorkbooks(): List<Pair<String, String>> =
        drive.files().list()
            .setQ("mimeType='$MIME_XLSX' and trashed=false")
            .setPageSize(50)
            .setFields("files(id,name)")
            .execute().files.map { it.id!! to it.name }

    /** Télécharge le classeur en octets. */
    fun downloadWorkbook(fileId: String): ByteArray =
        drive.files().get(fileId).executeMediaAsInputStream().use { it.readBytes() }

    /** Copie de sauvegarde horodatée, créée avant toute écriture (EF-07). */
    fun backupWorkbook(fileId: String, name: String): String {
        val folderId = ensureFolder("Factures/_Sauvegardes")
        val stamp = java.time.LocalDateTime.now().toString().replace(":", "-")
        val copy = DriveFile().setName("${stamp}_$name").setParents(listOf(folderId))
        return drive.files().copy(fileId, copy).execute().id
    }

    /** Remplace le contenu du classeur existant par les octets mis à jour. */
    fun updateWorkbook(fileId: String, bytes: ByteArray) {
        val media = com.google.api.client.http.ByteArrayContent(MIME_XLSX, bytes)
        drive.files().update(fileId, null, media).execute()
    }

    /** Téléverse le PDF archivé ; retourne l'ID Drive. */
    fun uploadPdf(file: java.io.File, folderPath: String): String {
        val folderId = ensureFolder(folderPath)
        val meta = DriveFile()
            .setName(file.name)
            .setParents(listOf(folderId))
            .setMimeType("application/pdf")
        val media = com.google.api.client.http.FileContent("application/pdf", file)
        return drive.files().create(meta, media).execute().id!!
    }

    /** Recherche de doublon dans les PDF déjà archivés (nom normalisé identique). */
    fun fileExists(folderPath: String, fileName: String): Boolean =
        drive.files().list().setQ("name='$fileName' and trashed=false")
            .execute().files.isNotEmpty()
}

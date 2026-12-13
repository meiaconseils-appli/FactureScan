package com.meia.facturescan

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.meia.facturescan.data.SettingsStore
import com.meia.facturescan.drive.DriveService
import com.meia.facturescan.drive.InvoiceProcessor
import com.meia.facturescan.excel.ExcelUpdater
import com.meia.facturescan.model.*
import com.meia.facturescan.ocr.FieldExtractor
import com.meia.facturescan.ocr.OcrEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { FactureScanApp() }
    }

    @Composable
    fun FactureScanApp() {
        MaterialTheme {
            val settings = remember { SettingsStore(this) }
            var screen by remember { mutableStateOf(Screen.ACCUEIL) }
            var pending by remember { mutableStateOf<PendingInvoice?>(null) }
            var result by remember { mutableStateOf<OperationResult?>(null) }

            when (screen) {
                Screen.ACCUEIL -> HomeScreen(settings, { screen = Screen.SCAN }, { screen = Screen.CONFIG })
                Screen.SCAN -> ScanScreen(settings, { p -> pending = p; screen = Screen.VALIDATION }, { screen = Screen.ACCUEIL })
                Screen.VALIDATION -> pending?.let { p ->
                    ValidationScreen(p, { screen = Screen.CONFIRMATION }, { screen = Screen.SCAN })
                } ?: {}
                Screen.CONFIRMATION -> pending?.let { p ->
                    ConfirmationScreen(p, settings) { res ->
                        result = res; pending = null; screen = Screen.RESULTAT
                    }
                } ?: {}
                Screen.RESULTAT -> ResultScreen(result) { screen = Screen.ACCUEIL }
                Screen.CONFIG -> ConfigScreen(settings) { screen = Screen.ACCUEIL }
            }
        }
    }

    enum class Screen { ACCUEIL, SCAN, VALIDATION, CONFIRMATION, RESULTAT, CONFIG }

    // ------------------------------------------------ Écran d'accueil
    @Composable
    fun HomeScreen(settings: SettingsStore, onStartScan: () -> Unit, onConfig: () -> Unit) {
        Scaffold(topBar = { TopAppBar({ Text("FactureScan") }) }) { pad ->
            Column(
                Modifier.fillMaxSize().padding(pad).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Répertoire des factures de restaurant", fontSize = 20.sp)
                if (settings.isConfigured()) {
                    Text("Classeur : ${settings.workbookName}\nFeuille : ${settings.sheetName}\nCompte : ${settings.accountName}")
                } else {
                    Text("⚠ Configuration requise avant la première utilisation.", color = MaterialTheme.colorScheme.error)
                }
                Button(onClick = onStartScan, enabled = settings.isConfigured()) { Text("Nouveau scan de facture") }
                OutlinedButton(onClick = onConfig) { Text("Configuration") }
                Text("Journal récent :", fontSize = 16.sp)
                Text(
                    settings.journal().ifBlank { "Aucune opération." },
                    fontSize = 12.sp,
                    modifier = Modifier.verticalScroll(rememberScrollState()).weight(1f)
                )
            }
        }
    }

    // ------------------------------------------------ Écran d'import (EF-02)
    @Composable
    fun ScanScreen(settings: SettingsStore, onExtracted: (PendingInvoice) -> Unit, onBack: () -> Unit) {
        var photoPath by remember { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        val scope = lifecycleScope

        val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            if (ok && photoPath != null) {
                busy = true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            val text = OcrEngine.recognize(this@MainActivity, photoPath!!)
                            val invoice = FieldExtractor.extract(text)
                            val dup = checkDuplicateRemote(settings, invoice)
                            onExtracted(PendingInvoice(invoice, listOf(photoPath!!), ArchivePlanner.plan(invoice), dup))
                        }
                    } catch (e: Exception) {
                        error = "Lecture impossible : ${e.message}. Passez par « Saisir manuellement »."
                    } finally { busy = false }
                }
            }
        }

        val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) {
                busy = true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            val local = copyToLocal(uri)
                            val text = OcrEngine.recognize(this@MainActivity, local)
                            val invoice = FieldExtractor.extract(text)
                            val dup = checkDuplicateRemote(settings, invoice)
                            onExtracted(PendingInvoice(invoice, listOf(local), ArchivePlanner.plan(invoice), dup))
                        }
                    } catch (e: Exception) {
                        error = "Lecture impossible : ${e.message}. Passez par « Saisir manuellement »."
                    } finally { busy = false }
                }
            }
        }

        Scaffold(topBar = { TopAppBar({ Text("Scanner une facture") }) }) { pad ->
            Column(
                Modifier.fillMaxSize().padding(pad).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(onClick = {
                    val dir = File(cacheDir, "scans").apply { mkdirs() }
                    val f = File(dir, "scan_${System.currentTimeMillis()}.jpg")
                    photoPath = f.absolutePath
                    takePicture.launch(
                        FileProvider.getUriForFile(this@MainActivity, "com.meia.facturescan.fileprovider", f)
                    )
                }, enabled = !busy) { Text("Prendre une photo") }

                OutlinedButton(onClick = { pickImage.launch("image/*") }, enabled = !busy) {
                    Text("Choisir dans la galerie")
                }

                if (busy) { LinearProgressIndicator(); Text("Extraction OCR en cours (100 % local)...") }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                OutlinedButton(onClick = {
                    val empty = Invoice()
                    onExtracted(PendingInvoice(empty, emptyList(), ArchivePlanner.plan(empty)))
                }) { Text("Saisir manuellement (sans scan)") }
                OutlinedButton(onClick = onBack) { Text("Retour") }
            }
        }
    }

    private fun copyToLocal(uri: Uri): String {
        val dir = File(cacheDir, "scans").apply { mkdirs() }
        val out = File(dir, "pick_${System.currentTimeMillis()}.jpg")
        contentResolver.openInputStream(uri)!!.use { input ->
            out.outputStream().use { input.copyTo(it) }
        }
        return out.absolutePath
    }

    private fun checkDuplicateRemote(settings: SettingsStore, invoice: Invoice): Boolean =
        try {
            if (!settings.isConfigured()) false
            else {
                val drive = DriveService.build(this, settings.accountName)
                val bytes = drive.downloadWorkbook(settings.workbookId)
                ExcelUpdater.findDuplicate(bytes, settings.sheetName, invoice)
            }
        } catch (e: Exception) { false }

    // ------------------------------------------------ Écran de validation (EF-04)
    @Composable
    fun ValidationScreen(pending: PendingInvoice, onConfirm: () -> Unit, onBack: () -> Unit) {
        val inv = remember { pending.invoice }
        Scaffold(topBar = { TopAppBar({ Text("Vérification des données") }) }) { pad ->
            Column(
                Modifier.fillMaxSize().padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (pending.duplicate) {
                    Text(
                        "⚠ Doublon possible : ce restaurant + numéro de facture existent déjà. Vérifiez avant de continuer.",
                        color = MaterialTheme.colorScheme.error
                    )
                }
                EditableField("Date de la facture (AAAA-MM-JJ)", inv.date)
                EditableField("Restaurant", inv.restaurant)
                EditableField("Adresse", inv.adresse)
                EditableField("N° de facture", inv.numeroFacture)
                EditableField("Montant HT", inv.montantHT, numeric = true)
                EditableField("TPS", inv.tps, numeric = true)
                EditableField("TVQ", inv.tvq, numeric = true)
                EditableField("Total TTC", inv.totalTTC, numeric = true)
                Text("Devise : ${inv.devise} (modifiable dans les paramètres)", fontSize = 12.sp)

                if (inv.checkTotals()) Text("✓ HT + TPS + TVQ = TTC", color = MaterialTheme.colorScheme.primary)
                else Text("⚠ Le total ne correspond pas à HT + TPS + TVQ. Vérifiez les montants.",
                    color = MaterialTheme.colorScheme.error)

                val plan = remember(inv.date.value, inv.restaurant.value, inv.numeroFacture.value, inv.totalTTC.value) {
                    ArchivePlanner.plan(inv)
                }
                Text("Classement proposé :", fontSize = 16.sp)
                Text("${plan.cheminDossier}/\n${plan.nomFichier}", fontSize = 13.sp)

                Button(onClick = { pending.archivePlan = plan; onConfirm() }) {
                    Text("Continuer vers la confirmation")
                }
                OutlinedButton(onClick = onBack) { Text("Retour (corrections conservées)") }
            }
        }
    }

    @Composable
    fun EditableField(label: String, field: FieldValue, numeric: Boolean = false) {
        Column {
            val status = when (field.status) {
                FieldStatus.EXTRAIT -> " (extrait par OCR)"
                FieldStatus.CORRIGE -> " (corrigé)"
                FieldStatus.ABSENT -> " (absent)"
            }
            Text(label + status, fontSize = 13.sp)
            OutlinedTextField(
                value = field.value,
                onValueChange = {
                    field.value = it
                    field.status = FieldStatus.CORRIGE
                    field.confidence = 1f
                },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = if (numeric)
                    KeyboardOptions(keyboardType = KeyboardType.Decimal) else KeyboardOptions.Default
            )
        }
    }

    // ------------------------------------------------ Confirmation finale (EF-06/EF-08)
    @Composable
    fun ConfirmationScreen(pending: PendingInvoice, settings: SettingsStore, onDone: (OperationResult) -> Unit) {
        var busy by remember { mutableStateOf(false) }
        val scope = lifecycleScope
        Scaffold(topBar = { TopAppBar({ Text("Confirmation") }) }) { pad ->
            Column(
                Modifier.fillMaxSize().padding(pad).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Vous allez archiver la facture et l'ajouter au classeur :", fontSize = 16.sp)
                val inv = pending.invoice
                val plan = pending.archivePlan ?: ArchivePlanner.plan(inv)
                Text(
                    "• ${inv.restaurant.value.ifBlank { "(restaurant non saisi)" }} — " +
                        "${inv.totalTTC.value.ifBlank { "?" }} ${inv.devise}\n" +
                        "• Date : ${inv.date.value}\n" +
                        "• Archive : ${if (pending.imagePaths.isEmpty()) "(aucun scan : ligne Excel seulement)" else plan.cheminRelatif}\n" +
                        "• Classeur : ${settings.workbookName} (feuille ${settings.sheetName})"
                )
                if (pending.duplicate) Text(
                    "⚠ Doublon potentiel détecté. Confirmez uniquement s'il s'agit d'une nouvelle facture.",
                    color = MaterialTheme.colorScheme.error
                )
                if (!inv.checkTotals()) Text(
                    "⚠ Le contrôle HT + TPS + TVQ = TTC ne passe pas.",
                    color = MaterialTheme.colorScheme.error
                )
                Button(
                    onClick = {
                        busy = true
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                try {
                                    val drive = DriveService.build(this@MainActivity, settings.accountName)
                                    InvoiceProcessor(
                                        drive, this@MainActivity,
                                        settings.workbookId, settings.workbookName, settings.sheetName
                                    ).save(inv, pending.imagePaths)
                                } catch (e: Exception) {
                                    OperationResult(inv, false, "Erreur : ${e.message}")
                                }
                            }
                            settings.log(
                                if (res.success) "SUCCÈS ${inv.restaurant.value} → ${res.archivePath} (ligne ${res.excelRow})"
                                else "ÉCHEC ${inv.restaurant.value} : ${res.message}"
                            )
                            busy = false
                            onDone(res)
                        }
                    },
                    enabled = !busy
                ) { Text("Confirmer et enregistrer") }
                if (busy) LinearProgressIndicator()
                OutlinedButton(
                    onClick = { onDone(OperationResult(inv, false, "Annulé : rien n'a été enregistré.")) },
                    enabled = !busy
                ) { Text("Annuler (aucune écriture)") }
            }
        }
    }

    // ------------------------------------------------ Résultat
    @Composable
    fun ResultScreen(result: OperationResult?, onHome: () -> Unit) {
        Scaffold(topBar = { TopAppBar({ Text("Résultat") }) }) { pad ->
            Column(
                Modifier.fillMaxSize().padding(pad).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (result == null) Text("Aucune opération.")
                else {
                    Text(if (result.success) "✓ Enregistré" else "✗ Échec", fontSize = 22.sp)
                    Text(result.message)
                    result.archivePath?.let { Text("Archive : $it") }
                    result.excelRow?.let { Text("Ligne Excel : $it") }
                }
                Button(onClick = onHome) { Text("Retour à l'accueil") }
            }
        }
    }

    // ------------------------------------------------ Configuration (EF-01)
    @Composable
    fun ConfigScreen(settings: SettingsStore, onBack: () -> Unit) {
        var busy by remember { mutableStateOf(false) }
        var workbooks by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
        var error by remember { mutableStateOf<String?>(null) }
        val scope = lifecycleScope

        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .build()
        val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            try {
                val account: GoogleSignInAccount = GoogleSignIn.getSignedInAccountFromIntent(res.data)
                    .getResult(ApiException::class.java)
                settings.accountName = account.account?.name ?: account.email ?: ""
                busy = true
                scope.launch {
                    try {
                        workbooks = withContext(Dispatchers.IO) {
                            DriveService.build(this@MainActivity, settings.accountName).listWorkbooks()
                        }
                    } catch (e: Exception) { error = "Accès Drive impossible : ${e.message}" }
                    finally { busy = false }
                }
            } catch (e: Exception) { error = "Connexion Google échouée : ${e.message}" }
        }

        Scaffold(topBar = { TopAppBar({ Text("Configuration") }) }) { pad ->
            Column(
                Modifier.fillMaxSize().padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("1. Connexion Google Drive", fontSize = 16.sp)
                OutlinedButton(onClick = {
                    signIn.launch(GoogleSignIn.getClient(this@MainActivity, gso).signInIntent)
                }) {
                    Text(if (settings.accountName.isBlank()) "Se connecter" else "Connecté : ${settings.accountName}")
                }
                if (busy) LinearProgressIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

                if (workbooks.isNotEmpty()) {
                    Text("2. Choisissez le classeur des factures", fontSize = 16.sp)
                    workbooks.forEach { (id, name) ->
                        OutlinedButton(onClick = {
                            settings.workbookId = id
                            settings.workbookName = name
                        }) { Text(if (settings.workbookId == id) "✓ $name" else name) }
                    }
                }
                Text("3. Feuille cible", fontSize = 16.sp)
                OutlinedTextField(
                    value = settings.sheetName,
                    onValueChange = { settings.sheetName = it },
                    label = { Text("Nom de la feuille (ex : Factures)") }
                )
                Text("Colonnes détectées automatiquement : Date, Restaurant, Adresse, N° facture, Montant HT, Devise, TPS, TVQ, Total TTC.",
                    fontSize = 12.sp)
                OutlinedButton(onClick = { settings.reset(); onBack() }) { Text("Réinitialiser les paramètres") }
                Button(onClick = onBack) { Text("Terminer") }
            }
        }
    }
}

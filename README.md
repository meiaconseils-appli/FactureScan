# FactureScan v1.1

Application Android native (Kotlin + Jetpack Compose) pour répertorier les factures de restaurant :
scan/photo → OCR 100 % local → vérification humaine → archivage PDF dans Google Drive → ajout de la ligne dans votre classeur Excel .xlsx.

## Parcours (conforme au cahier des charges v1.0)

1. **Configuration** : connexion Google Drive, choix du classeur (liste de vos .xlsx), feuille cible. Mémorisé localement.
2. **Import** : photo (caméra) ou image de la galerie. Le fichier source n'est jamais modifié.
3. **Extraction** : OCR ML Kit sur l'appareil (aucune donnée envoyée). Champs : date, restaurant, adresse, n° facture, HT, devise, TPS, TVQ, TTC.
4. **Vérification** : tous les champs modifiables, statut (extrait / corrigé / absent), contrôle HT + TPS + TVQ = TTC, avertissement doublon (restaurant + n° facture).
5. **Classement** : arborescence `Factures/AAAA/MM-Mois/Fournisseur/`, nom `AAAA-MM-JJ_Fournisseur_N°_Montant-Devise.pdf`, visible avant confirmation.
6. **Confirmation** : rien n'est écrit avant l'appui explicite sur « Confirmer et enregistrer ». Annulation = aucune écriture.
7. **Compte rendu** : succès/échec, chemin d'archive, ligne Excel. Journal local (EF-08).

## Classeur cible compatible (v1.1)

Feuille « Factures », en-têtes détectés automatiquement quel que soit l'ordre :
Date | Restaurant | Adresse | N° facture | Montant HT | Devise | TPS | TVQ | Total TTC
Colonne TTC en formule (recalculée par Excel/Sheets à l'ouverture), ligne TOTAL préservée.

## Garanties d'intégrité

- Copie de sauvegarde du classeur créée dans `Factures/_Sauvegardes/` **avant** chaque écriture.
- Détection de doublons dans le classeur et dans les archives Drive ; enregistrement bloqué par défaut.
- Anti-écrasement : la ligne d'insertion doit être vide, aucun fichier PDF homonyme n'est remplacé.
- Relecture de la ligne après écriture pour confirmer les valeurs.
- En cas d'échec Excel après archivage : message clair, le classeur reste inchangé, le PDF est conservé.

## Obtenir l'APK

**Option A (recommandée, sans rien installer) :**
1. Créez un dépôt GitHub et téléversez le contenu de ce dossier.
2. L'onglet **Actions** exécute automatiquement « Build APK ».
3. Téléchargez l'artefact `FactureScan-debug` : il contient `app-debug.apk`.
4. Sur le téléphone : autoriser « installer des apps inconnues », puis installer l'APK.

**Option B :** ouvrir le projet dans Android Studio → Build → Build APK(s).

## Configuration Google (à faire une fois)

L'app utilise la portée Drive `DRIVE_FILE` (accès uniquement aux fichiers qu'elle crée ou que vous sélectionnez) via Google Play Services. Si la connexion demande une validation, créez un projet dans [Google Cloud Console](https://console.cloud.google.com/), activez l'API Drive, configurez l'écran de consentement OAuth (type « externe », mode test) et ajoutez l'empreinte SHA-1 de votre clé de signature debug dans « Identifiants ».

## Limites connues (documentées, conformément au cahier des charges)

- L'OCR local (ML Kit) n'est pas infaillible : photos inclinées ou floues → correction manuelle nécessaire, l'écran de vérification est obligatoire.
- L'extraction est heuristique (règles) : les champs non trouvés restent « absents », jamais inventés.
- Apache POI sur Android est fonctionnel mais récent sur cette plateforme : la première écriture réelle doit être testée sur une **copie** du classeur.
- Multi-devises complexe, avoirs et factures multi-pages : hors MVP.

## Structure du code

```
app/src/main/java/com/meia/facturescan/
├── MainActivity.kt           # Écrans Compose (accueil, scan, validation, confirmation, résultat, config)
├── model/Invoice.kt          # Données, statuts de champs, contrôles totaux, clé de doublon
├── model/ArchivePlanner.kt   # Règles de nommage et d'arborescence
├── ocr/OcrEngine.kt          # ML Kit (local) + extraction heuristique des champs
├── pdf/PdfCreator.kt          # Photo → PDF archivé
├── drive/DriveService.kt     # Drive REST : dossiers, upload, download, sauvegarde
├── drive/InvoiceProcessor.kt # Orchestrateur confirmation → archivage → Excel
├── excel/ExcelUpdater.kt     # POI : mapping colonnes, anti-écrasement, doublons, relecture
└── data/SettingsStore.kt      # Paramètres et journal
```

## Dépendances clés

Kotlin 1.9.24, AGP 8.5.2, Compose Material 3, ML Kit text-recognition 16.0.1,
google-api-services-drive (v3), play-services-auth 21.2.0, Apache POI 5.2.5 (coreLibraryDesugaring requis).

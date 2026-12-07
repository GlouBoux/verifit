package com.example.verifit;

import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.Toast;

import com.example.verifit.model.Exercise;
import com.example.verifit.model.Goal;
import com.example.verifit.model.WorkoutDay;
import com.example.verifit.model.WorkoutSet;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;

/**
 * Backup JSON COMPLET de l'app (FitEngine) et copies automatiques (revue d'architecture du
 * 28/09/2026, point 1.4).
 *
 * Pourquoi : le backup CSV, seule sauvegarde restaurable jusqu'ici, perd une partie des
 * donnees (valeurs prevues, horodatages, chrono de seance, commentaire de seance, ordre
 * des exercices, supersets, objectifs, notes et favoris d'exercice). Ce backup contient
 * TOUT ce que l'app sauvegarde elle-meme : la liste des jours (WorkoutDay, dont Sets),
 * les exercices connus et les objectifs, avec le meme Gson que la sauvegarde interne.
 *
 * Trois usages :
 * - export manuel (Reglages) dans Documents/FitEngine/ ;
 * - restauration (Reglages), apres confirmation, qui REMPLACE toutes les donnees ;
 * - copies automatiques dans Documents/FitEngine/auto/ : une par jour a l'ouverture de
 *   l'app, et une juste avant chaque operation qui remplace ou efface des donnees
 *   (import CSV, restauration, effacement complet, import de seance), et une juste apres
 *   chaque ecriture du moteur validee (snapshotAfter, lot M5b.5). Les
 *   KEEP_AUTO_SNAPSHOTS plus recentes sont gardees, les plus anciennes supprimees.
 *
 * Les fichiers passent par MediaStore (Android 10+), comme les exports existants : ils
 * sont donc visibles dans le selecteur de fichiers et depuis un PC, et restent
 * restaurables meme apres une desinstallation de l'app.
 */
public class BackupManager
{
    private static final String TAG = "BackupManager";

    // Les backups faits avant le renommage portent l'ancien format (AppNames.LEGACY_BACKUP_FORMAT) :
    // parse() les accepte aussi.
    public static final String FORMAT = AppNames.BACKUP_FORMAT;
    // Version 2 (lot M3.2, 17/11/2026) : bloc "moteur" (donnees du moteur, journaux, plans en
    // attente). Une app plus ancienne refuse ainsi un backup v2 au lieu de perdre le moteur
    // sans le dire ; un backup v1 (sans moteur) se restaure toujours.
    public static final int SCHEMA_VERSION = 2;

    private static final String AUTO_PREFIX = AppNames.FILE_PREFIX + "_auto_";

    // Lot S1 (revue securite du 27/10/2026) : copies brutes des donnees internes
    // illisibles, dans un sous-dossier a part (Documents/FitEngine/illisible) : hors de la
    // rotation des copies automatiques, et hors du premier niveau de Documents/FitEngine
    // ou la sync Coaching cherche son export.
    public static final String UNREADABLE_SUBFOLDER = "illisible";
    // 25 depuis le lot M5b.5 (15 avant) : les copies « apres_… » s'ajoutent aux copies
    // « avant_… », et 15 copies d'environ 1,6 Mo ne couvraient plus que quelques jours.
    private static final int KEEP_AUTO_SNAPSHOTS = 25;

    private static final String PREFS_NAME = "shared preferences";
    private static final String PREF_LAST_DAILY_SNAPSHOT = "last_daily_auto_backup_day";

    // Dossiers calcules a l'appel plutot qu'en constantes (lot C, etape C.1, 29/09/2026) :
    // l'initialisation de la classe ne lit ainsi rien d'Android, et toJson()/parse()
    // restent utilisables dans les tests JUnit locaux (android.jar bouchon).
    // Package-prive depuis le lot M0.3 : CrashLog range ses journaux dans un sous-dossier.
    static String backupDir()
    {
        return Environment.DIRECTORY_DOCUMENTS + "/" + AppNames.EXPORT_FOLDER;
    }

    private static String autoDir()
    {
        return Environment.DIRECTORY_DOCUMENTS + "/" + AppNames.EXPORT_FOLDER + "/" + AppNames.AUTO_SUBFOLDER;
    }

    // Contenu du fichier. Les noms de champs SONT le format du fichier : ne pas les
    // renommer sans augmenter SCHEMA_VERSION.
    public static class FullBackup
    {
        String format;
        int schemaVersion;
        String exportedAt;
        ArrayList<WorkoutDay> workoutDays;
        ArrayList<Exercise> knownExercises;
        ArrayList<Goal> goals;
        // Lot M3.2 : texte exact de chaque fichier du moteur (EngineContent.FILES), ou null si
        // l'app n'avait pas de donnees moteur lisibles au moment du backup.
        LinkedHashMap<String, String> moteur;
        // Contenu du moteur valide par parse() (jamais ecrit dans le fichier).
        transient EngineContent engineContent;

        public String getExportedAt() { return exportedAt; }
        public EngineContent getEngineContent() { return engineContent; }
        public int getSchemaVersion() { return schemaVersion; }
        public ArrayList<WorkoutDay> getWorkoutDays() { return workoutDays; }
        public ArrayList<Exercise> getKnownExercises() { return knownExercises; }
        public ArrayList<Goal> getGoals() { return goals; }

        public int countSets()
        {
            int n = 0;
            for (WorkoutDay day : workoutDays)
            {
                n += day.getSets().size();
            }
            return n;
        }
    }

    // ---------------------------------------------------------------- (de)serialisation

    public static String toJson(DataStorage dataStorage)
    {
        return toJson(dataStorage, null);
    }

    // engine : donnees du moteur a inclure, ou null (pas encore importees, ou illisibles).
    public static String toJson(DataStorage dataStorage, EngineContent engine)
    {
        FullBackup backup = new FullBackup();
        backup.format = FORMAT;
        backup.schemaVersion = SCHEMA_VERSION;
        backup.exportedAt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format(new Date());
        backup.workoutDays = dataStorage.getWorkoutDays();
        backup.knownExercises = dataStorage.getKnownExercises();
        backup.goals = dataStorage.getGoals();
        if (engine != null)
        {
            backup.moteur = new LinkedHashMap<String, String>(engine.texts());
        }
        return new Gson().toJson(backup);
    }

    // Donnees du moteur a mettre dans un backup : seulement si elles se chargent
    // correctement (un contenu bloque n'est jamais recopie, il chasserait une bonne copie).
    private static EngineContent engineForBackup(Context context)
    {
        EngineStorage.Loaded loaded = EngineRepository.get(context);
        return loaded.status == EngineStorage.Status.OK ? loaded.content : null;
    }

    // Lit et VALIDE un backup complet, sans toucher aux donnees de l'app. Leve
    // IllegalArgumentException avec un message lisible si le fichier n'est pas un backup
    // complet de l'app (ex. l'export JSON Coaching, un CSV) ou s'il est incomplet.
    public static FullBackup parse(String json)
    {
        // Retour Romain 29/09/2026 : un export CSV choisi par erreur (noms tres proches)
        // donnait "fichier JSON invalide", peu parlant. Un backup commence toujours par
        // "{" : on le dit clairement avant meme d'appeler Gson.
        String trimmed = json == null ? "" : json.trim();
        if (trimmed.startsWith("\uFEFF"))
        {
            trimmed = trimmed.substring(1);
        }
        if (!trimmed.startsWith("{"))
        {
            throw new IllegalArgumentException("ce fichier n'est pas un backup complet FitEngine (ce n'est pas du JSON, probablement un export CSV). Le bon fichier s'appelle " + AppNames.FULL_BACKUP_FILE_PREFIX + "<date>.json");
        }

        FullBackup backup;
        try
        {
            backup = new Gson().fromJson(json, FullBackup.class);
        }
        catch (JsonParseException | IllegalStateException | NumberFormatException e)
        {
            throw new IllegalArgumentException("fichier JSON invalide (" + e.getMessage() + ")");
        }

        if (backup == null || !AppNames.isBackupFormat(backup.format))
        {
            throw new IllegalArgumentException("ce fichier n'est pas un backup complet FitEngine (le bon fichier s'appelle " + AppNames.FULL_BACKUP_FILE_PREFIX + "<date>.json)");
        }
        if (backup.schemaVersion > SCHEMA_VERSION)
        {
            throw new IllegalArgumentException("backup cree par une version plus recente de l'app (format " + backup.schemaVersion + ")");
        }
        if (backup.workoutDays == null || backup.knownExercises == null)
        {
            throw new IllegalArgumentException("backup incomplet (seances ou exercices absents)");
        }
        if (backup.goals == null)
        {
            backup.goals = new ArrayList<Goal>();
        }

        for (int d = 0; d < backup.workoutDays.size(); d++)
        {
            WorkoutDay day = backup.workoutDays.get(d);
            if (day == null || day.getSets() == null)
            {
                throw new IllegalArgumentException("jour n°" + (d + 1) + " illisible");
            }
            for (WorkoutSet set : day.getSets())
            {
                if (set == null || set.getDate() == null || set.getExerciseName() == null
                        || set.getReps() == null || set.getWeight() == null)
                {
                    throw new IllegalArgumentException("série incomplète le " + day.getDate());
                }
                // Lot S2 (revue securite du 27/10/2026) : une valeur NaN ou infinie serait
                // restauree puis ferait echouer toutes les sauvegardes suivantes.
                String valueProblem = SetValueRules.restoreProblem(set.getWeight(), set.getReps());
                if (valueProblem == null)
                {
                    valueProblem = SetValueRules.restoreProblem(set.getPlannedWeight(), set.getPlannedReps());
                }
                if (valueProblem != null)
                {
                    throw new IllegalArgumentException("série du " + day.getDate() + " (" + set.getExerciseName() + ") : " + valueProblem);
                }
            }
        }

        // Lot S2 : filet pour tous les autres nombres du fichier (objectifs, volumes...).
        // Gson lit NaN et l'infini mais refuse de les ecrire : si ce backup ne peut pas
        // etre reecrit, le restaurer bloquerait toutes les sauvegardes.
        try
        {
            new Gson().toJson(backup);
        }
        catch (IllegalArgumentException e)
        {
            throw new IllegalArgumentException("backup inutilisable : il contient une valeur non numérique (NaN ou infini)");
        }

        // Lot M3.2 : les donnees du moteur sont validees comme a l'import (lecture stricte).
        if (backup.moteur != null)
        {
            try
            {
                backup.engineContent = EngineContent.of(backup.moteur);
            }
            catch (IllegalArgumentException e)
            {
                throw new IllegalArgumentException("données du moteur du backup illisibles (" + e.getMessage() + ")");
            }
        }
        return backup;
    }

    // ---------------------------------------------------------------- export manuel

    public static boolean exportToDocuments(Context context, DataStorage dataStorage)
    {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
        {
            Toast.makeText(context, "Backup complet : Android 10 minimum", Toast.LENGTH_LONG).show();
            return false;
        }
        if (dataStorage.hasLoadProblem())
        {
            // Lot S1 : un backup de donnees non chargees serait vide ou partiel.
            Toast.makeText(context, "Backup impossible : les données de l'app sont illisibles. Restaure d'abord un backup.", Toast.LENGTH_LONG).show();
            return false;
        }

        String fileName = AppNames.FULL_BACKUP_FILE_PREFIX + new SimpleDateFormat("yyyy-MM-dd_HH-mm").format(new Date()) + ".json";
        try
        {
            EngineStorage.Loaded engine = EngineRepository.get(context);
            writeDocument(context, backupDir(), fileName, toJson(dataStorage, engineForBackup(context)));
            String engineNote = engine.status == EngineStorage.Status.BLOCKED
                    ? "\nSans les données du moteur : elles sont illisibles (réimporte-les depuis le PC)."
                    : "";
            Toast.makeText(context, "Backup complet enregistré dans " + backupDir() + "/" + fileName + engineNote, Toast.LENGTH_LONG).show();
            return true;
        }
        catch (IOException | RuntimeException e)
        {
            Log.e(TAG, "Export du backup complet impossible", e);
            Toast.makeText(context, "Backup complet impossible : " + e.getMessage(), Toast.LENGTH_LONG).show();
            return false;
        }
    }

    // ---------------------------------------------------------------- restauration

    // Dossier Documents/FitEngine, pour ouvrir le selecteur de fichiers directement dedans
    // (Intent EXTRA_INITIAL_URI, Android 8+). Retour Romain 29/09/2026 : la vue
    // "Documents" du selecteur (categorie, pas le vrai dossier) n'affichait que les
    // exports CSV et masquait les fichiers .json.
    public static Uri documentsFolderUri()
    {
        return android.provider.DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents", "primary:" + backupDir());
    }

    public static FullBackup readFromUri(Context context, Uri uri) throws IOException
    {
        return parse(TextFiles.readAll(uri, context));
    }

    // Remplace toutes les donnees par le backup (deja valide par parse()). Une copie
    // automatique de l'etat actuel est faite juste avant. Renvoie une phrase sur les
    // donnees du moteur, a montrer a l'utilisateur (lot M3.2) : un backup sans moteur
    // (format 1, ou moteur absent ou illisible a l'epoque) laisse celles de l'app en place.
    public static String restore(Context context, DataStorage dataStorage, FullBackup backup)
    {
        snapshot(context, dataStorage, "avant_restauration");
        dataStorage.restoreFullBackup(backup, context);

        EngineContent engine = backup.getEngineContent();
        if (engine == null)
        {
            return "Données du moteur inchangées (absentes de ce backup).";
        }
        try
        {
            String source = "restauration du backup du " + (backup.getExportedAt() == null ? "?" : backup.getExportedAt());
            EngineRepository.replaceAll(context, engine, ImportedPlansStore.now(), source, null);
            return "Données du moteur restaurées (" + engine.count(EngineContent.DATA) + " exercices, "
                    + engine.prRows() + " lignes de PR).";
        }
        catch (IOException | RuntimeException e)
        {
            Log.e(TAG, "Restauration des donnees du moteur impossible", e);
            return "Données du moteur NON restaurées : " + e.getMessage();
        }
    }

    // ---------------------------------------------------------------- copies automatiques

    // Une copie par jour, a la premiere ouverture d'un ecran dans la journee.
    public static void dailySnapshotIfNeeded(Context context, DataStorage dataStorage)
    {
        String today = new SimpleDateFormat("yyyy-MM-dd").format(new Date());
        android.content.SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (today.equals(prefs.getString(PREF_LAST_DAILY_SNAPSHOT, "")))
        {
            return;
        }
        if (snapshot(context, dataStorage, "quotidien"))
        {
            prefs.edit().putString(PREF_LAST_DAILY_SNAPSHOT, today).apply();
        }
    }

    // Copie automatique de l'etat ACTUEL. Ne fait rien (et renvoie false) si les donnees
    // ne sont pas chargees ou sont vides : une copie vide chasserait des copies utiles de
    // la rotation. La mise en JSON se fait tout de suite (etat exact au moment de
    // l'appel, avant l'operation qui va suivre), l'ecriture du fichier en arriere-plan.
    public static boolean snapshot(Context context, DataStorage dataStorage, String reason)
    {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
        {
            Log.w(TAG, "Copie automatique ignoree : Android 10 minimum");
            return false;
        }
        if (!dataStorage.isWorkoutDataLoaded() || dataStorage.getWorkoutDays().isEmpty())
        {
            Log.w(TAG, "Copie automatique ignoree (" + reason + ") : aucune donnee chargee");
            return false;
        }

        final Context appContext = context.getApplicationContext();
        final String json = toJson(dataStorage, engineForBackup(context));
        final String fileName = AUTO_PREFIX + new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date()) + "_" + reason + ".json";

        new Thread(new Runnable()
        {
            @Override
            public void run()
            {
                try
                {
                    writeDocument(appContext, autoDir(), fileName, json);
                    pruneAutoSnapshots(appContext);
                }
                catch (IOException | RuntimeException e)
                {
                    Log.e(TAG, "Copie automatique impossible (" + fileName + ")", e);
                }
            }
        }, AppNames.FILE_PREFIX + "-auto-backup").start();
        return true;
    }

    // Lot M5b.5, point D (07/12/2026) : copie automatique juste APRES une ecriture du moteur
    // reussie (bilan valide, annulation de PR, import du PC). Elle part au PC par Syncthing
    // (Documents/FitEngine/auto), ce qui permet la comparaison de la validation en double sans
    // cable ni adb. A appeler sur le fil principal (la mise en JSON lit le carnet). Rend la phrase
    // a ajouter au message de fin.
    public static String snapshotAfter(Context context, DataStorage dataStorage, String reason)
    {
        return snapshot(context, dataStorage, reason)
                ? "Copie automatique faite après (" + reason + ")."
                : "Copie automatique après écriture impossible (" + reason + ").";
    }

    // Garde les KEEP_AUTO_SNAPSHOTS copies les plus recentes. Le nom commence par la date
    // et l'heure : l'ordre alphabetique inverse est l'ordre chronologique inverse. Seules
    // les copies creees par cette installation de l'app sont visibles et supprimables
    // (regle MediaStore) : celles d'une installation precedente restent en place.
    private static void pruneAutoSnapshots(Context context)
    {
        pruneOldFiles(context, autoDir(), AUTO_PREFIX, KEEP_AUTO_SNAPSHOTS);
    }

    // Garde les `keep` fichiers les plus recents du dossier relatif (ex. "Documents/FitEngine/auto")
    // dont le nom commence par `prefix`, supprime les autres. Meme regle que ci-dessus : le nom
    // commence par la date, donc l'ordre alphabetique inverse est l'ordre chronologique inverse.
    // Extrait de pruneAutoSnapshots au lot M0.3 pour servir aussi au journal de plantage.
    static void pruneOldFiles(Context context, String relativeDir, String prefix, int keep)
    {
        Uri collection = MediaStore.Files.getContentUri("external");
        String[] projection = { MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME };
        String selection = MediaStore.MediaColumns.RELATIVE_PATH + "=? AND " + MediaStore.MediaColumns.DISPLAY_NAME + " LIKE ?";
        String[] args = { relativeDir + "/", prefix + "%" };

        Cursor cursor = context.getContentResolver().query(collection, projection, selection, args, MediaStore.MediaColumns.DISPLAY_NAME + " DESC");
        if (cursor == null)
        {
            return;
        }
        try
        {
            int index = 0;
            int idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID);
            while (cursor.moveToNext())
            {
                index++;
                if (index > keep)
                {
                    context.getContentResolver().delete(ContentUris.withAppendedId(collection, cursor.getLong(idColumn)), null, null);
                }
            }
        }
        finally
        {
            cursor.close();
        }
    }

    // ---------------------------------------------------------------- copie des donnees illisibles

    // Lot S1 (revue securite du 27/10/2026, point C3) : copie brute d'une partie des
    // donnees internes qui n'a pas pu etre lue (part = "seances", "exercices" ou
    // "objectifs"), avant qu'une restauration ne la remplace. Permet un diagnostic ou une
    // reparation a la main depuis le PC. Jamais supprimee automatiquement.
    public static boolean saveUnreadableCopy(Context context, String part, final String raw)
    {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
        {
            return false;
        }
        final Context appContext = context.getApplicationContext();
        final String relativePath = backupDir() + "/" + UNREADABLE_SUBFOLDER;
        final String fileName = AppNames.FILE_PREFIX + "_illisible_" + part + "_"
                + new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date()) + ".json";
        new Thread(new Runnable()
        {
            @Override
            public void run()
            {
                try
                {
                    writeDocument(appContext, relativePath, fileName, raw);
                }
                catch (IOException | RuntimeException e)
                {
                    Log.e(TAG, "Copie des donnees illisibles impossible (" + fileName + ")", e);
                }
            }
        }, AppNames.FILE_PREFIX + "-unreadable-copy").start();
        return true;
    }

    // ---------------------------------------------------------------- ecriture MediaStore

    private static void writeDocument(Context context, String relativePath, String fileName, String content) throws IOException
    {
        writeDocument(context, relativePath, fileName, content, "application/json");
    }

    // Package-prive depuis le lot M0.3 (journal de plantage : text/plain).
    static void writeDocument(Context context, String relativePath, String fileName, String content, String mimeType) throws IOException
    {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath);

        Uri fileUri = context.getContentResolver().insert(MediaStore.Files.getContentUri("external"), values);
        if (fileUri == null)
        {
            throw new IOException("création du fichier refusée par le système");
        }

        OutputStream outputStream = context.getContentResolver().openOutputStream(fileUri);
        if (outputStream == null)
        {
            throw new IOException("écriture du fichier refusée par le système");
        }
        try
        {
            outputStream.write(content.getBytes(StandardCharsets.UTF_8));
        }
        finally
        {
            outputStream.close();
        }
    }
}

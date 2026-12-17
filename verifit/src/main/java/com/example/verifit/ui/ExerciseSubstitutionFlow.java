package com.example.verifit.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.util.Log;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.example.verifit.AppNames;
import com.example.verifit.BackupManager;
import com.example.verifit.CrashLog;
import com.example.verifit.DataStorage;
import com.example.verifit.EngineContent;
import com.example.verifit.EngineEndOfSession;
import com.example.verifit.EngineRepository;
import com.example.verifit.EngineSession;
import com.example.verifit.EngineStorage;
import com.example.verifit.ExerciseSubstitution;
import com.example.verifit.NextPr;
import com.example.verifit.PlannedSetReplacement;
import com.example.verifit.PythonEngine;
import com.example.verifit.model.WorkoutSet;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * Ecran d'un exercice > menu « Remplacer par… » (lot M6a.2, 17/12/2026, voir ExerciseSubstitution).
 *
 * 1. l'exercice doit avoir des series prevues non cochees ce jour-la ; donnees du moteur lues
 *    et plan en attente du jour qui contient l'exercice (sans lui, refus : le moteur ne devine
 *    pas le cycle) ; liste des remplacants calculee par le moteur, hors du thread principal ;
 * 2. choix du remplacant, raison facultative ;
 * 3. calcul (PythonEngine.substitute) hors du thread principal ;
 * 4. confirmation (series retirees, gardees sous l'ancien exercice, series du remplacant ; une
 *    serie non cochee deja modifiee est signalee) ;
 * 5. ecriture : copie automatique avant_remplacement, donnees du moteur relues et comparees,
 *    journal exercise_substitutions.jsonl puis plan en attente, puis le carnet, copie
 *    apres_remplacement. Ensuite l'ecran du remplacant s'ouvre (Done).
 */
public final class ExerciseSubstitutionFlow
{
    private static final String TAG = "SubstitutionFlow";

    private ExerciseSubstitutionFlow() {}

    public static boolean enabled()
    {
        return NextPrFlow.enabled();
    }

    public interface Done
    {
        void onReplaced(String substitute);
    }

    public static void start(final Activity activity, final String exercise, final String date, final Done done)
    {
        final DataStorage ds = MainActivity.dataStorage;
        if (!enabled() || ds == null)
        {
            return;
        }
        if (ds.hasLoadProblem())
        {
            message(activity, "Action impossible", "Les données de l'app sont illisibles. Restaure d'abord un backup.");
            return;
        }
        if (!hasPlannedOpenSet(daySets(ds, date), exercise))
        {
            message(activity, "Rien à remplacer", "Aucune série prévue non cochée pour « " + exercise + " » le " + date
                    + ". Seules les séries d'un plan (générées ou importées) peuvent être remplacées.");
            return;
        }
        final Context appContext = activity.getApplicationContext();
        final AlertDialog progress = new AlertDialog.Builder(activity).setMessage("Recherche des remplaçants…").setCancelable(false).show();
        new Thread(() -> {
            EngineStorage.Loaded data = null;
            String planFile = null;
            ExerciseSubstitution.Candidates candidates = null;
            String title = null;
            String error = null;
            try
            {
                data = EngineRepository.get(appContext);
                if (data.status != EngineStorage.Status.OK)
                {
                    title = "Données du moteur indisponibles";
                    error = data.status == EngineStorage.Status.EMPTY
                            ? "Importe d'abord les données du moteur : Réglages > Moteur > Importer les données du moteur."
                            : data.problem + "\n\nRefais l'import (Réglages > Moteur).";
                }
                else
                {
                    planFile = PlannedSetReplacement.findPlan(data.content.text(EngineContent.PLANS), date, exercise);
                    if (planFile == null)
                    {
                        title = "Pas de plan en attente";
                        error = "Aucun plan en attente du " + date + " ne contient « " + exercise
                                + " ». Sans lui, le moteur ne sait pas quel cycle et quel type de séance calculer : rien n'est fait.";
                    }
                    else
                    {
                        candidates = PythonEngine.substitutes(appContext, data.content,
                                NextPr.planContent(data.content.text(EngineContent.PLANS), planFile), exercise);
                    }
                }
            }
            catch (Exception e)
            {
                Log.e(TAG, "Liste des remplacants impossible", e);
                CrashLog.record("remplacement_liste", e);
                title = "Action impossible";
                error = "Liste des remplaçants : " + e.getMessage();
            }
            final EngineStorage.Loaded loaded = data;
            final String plan = planFile;
            final ExerciseSubstitution.Candidates list = candidates;
            final String errTitle = title;
            final String err = error;
            activity.runOnUiThread(() -> {
                dismiss(activity, progress);
                if (activity.isFinishing())
                {
                    return;
                }
                if (err != null)
                {
                    message(activity, errTitle, err);
                    return;
                }
                if (list.list.isEmpty())
                {
                    message(activity, "Aucun remplaçant", list.scope() + "\n\nAucun exercice possible : déjà dans la séance du jour, "
                            + "sans PR, d'une autre nature (reps ou hold) ou sans nom dans l'app.");
                    return;
                }
                choose(activity, loaded, plan, exercise, date, list, done);
            });
        }, AppNames.FILE_PREFIX + "-remplacement-liste").start();
    }

    private static void choose(final Activity activity, final EngineStorage.Loaded data, final String planFile,
                               final String exercise, final String date, final ExerciseSubstitution.Candidates candidates,
                               final Done done)
    {
        // Deux etapes (essai du 17/12/2026) : avec ~30 exercices, une liste a choix unique suivie
        // de la raison poussait la raison et les boutons hors de l'ecran. Ici la liste seule (un
        // appui choisit), puis une petite fenetre pour la raison.
        String[] labels = new String[candidates.list.size()];
        for (int i = 0; i < labels.length; i++)
        {
            labels[i] = candidates.list.get(i).label();
        }
        new AlertDialog.Builder(activity)
                .setTitle("Remplacer « " + exercise + " » par…")
                .setItems(labels, (dialog, which) -> askReason(activity, data, planFile, exercise, date, candidates,
                        candidates.list.get(which).name, done))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private static void askReason(final Activity activity, final EngineStorage.Loaded data, final String planFile,
                                  final String exercise, final String date, final ExerciseSubstitution.Candidates candidates,
                                  final String substitute, final Done done)
    {
        int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);
        // Titre court (le remplacant), l'exercice remplace dans le texte : un titre « ancien → nouveau »
        // etait tronque avant le nom du remplacant (essai du 17/12/2026).
        TextView scope = new TextView(activity);
        scope.setText("À la place de « " + exercise + " ».\n\n" + candidates.scope());
        box.addView(scope);
        final EditText reason = new EditText(activity);
        reason.setHint("Raison (facultative)");
        reason.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        box.addView(reason);
        new AlertDialog.Builder(activity)
                .setTitle("Remplacer par « " + substitute + " »")
                .setView(box)
                .setPositiveButton("Calculer", (dialog, which) -> compute(activity, data, planFile, exercise, date, substitute,
                        reason.getText().toString().trim(), done))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private static void compute(final Activity activity, final EngineStorage.Loaded data, final String planFile,
                                final String exercise, final String date, final String substitute, final String reason,
                                final Done done)
    {
        final Context appContext = activity.getApplicationContext();
        final Map<String, EngineSession.Assist> assistance = GenerateSessionFlow.assistance(MainActivity.dataStorage);
        final String plan = NextPr.planContent(data.content.text(EngineContent.PLANS), planFile);
        final String timestamp = EngineEndOfSession.timestamp(new Date());
        final AlertDialog progress = new AlertDialog.Builder(activity).setMessage("Calcul en cours…").setCancelable(false).show();
        new Thread(() -> {
            ExerciseSubstitution.Result result = null;
            String error = null;
            try
            {
                result = PythonEngine.substitute(appContext, data.content, assistance, plan, exercise, substitute,
                        reason.isEmpty() ? null : reason, timestamp);
            }
            catch (Exception e)
            {
                Log.e(TAG, "Calcul du remplacement impossible", e);
                CrashLog.record("remplacement_calcul", e);
                error = e.getMessage();
            }
            final ExerciseSubstitution.Result res = result;
            final String err = error;
            activity.runOnUiThread(() -> {
                dismiss(activity, progress);
                if (activity.isFinishing())
                {
                    return;
                }
                if (res == null)
                {
                    message(activity, "Calcul impossible", "Le moteur a échoué : " + err + "\n\nRien n'a été écrit.");
                    return;
                }
                if (res.block == null)
                {
                    message(activity, "Aucune série calculable", "Le moteur ne trouve aucune série pour « " + substitute + " ».\n\n"
                            + String.join("\n", res.warnings) + "\n\nRien n'a été écrit, les séries prévues restent.");
                    return;
                }
                final PlannedSetReplacement.Result r = PlannedSetReplacement.compute(
                        daySets(MainActivity.dataStorage, date), exercise, substitute, res.newSets);
                new AlertDialog.Builder(activity)
                        .setTitle("Remplacer « " + exercise + " » ?")
                        .setMessage(ExerciseSubstitution.describe(r, res) + "\n\nUne copie automatique est faite avant.")
                        .setPositiveButton("Remplacer", (dialog, which) -> write(activity, data, planFile, date, r, res, done))
                        .setNegativeButton("Annuler", null)
                        .show();
            });
        }, AppNames.FILE_PREFIX + "-remplacement-calcul").start();
    }

    private static void write(final Activity activity, final EngineStorage.Loaded input, final String planFile,
                              final String date, final PlannedSetReplacement.Result r, final ExerciseSubstitution.Result res,
                              final Done done)
    {
        final DataStorage ds = MainActivity.dataStorage;
        // Carnet modifie depuis le calcul (serie cochee, supprimee) : rien n'est ecrit.
        List<WorkoutSet> now = daySets(ds, date);
        for (WorkoutSet s : r.removed)
        {
            if (!now.contains(s) || s.isCompleted())
            {
                message(activity, "Rien n'a été écrit", "La séance a changé depuis le calcul. Relance « Remplacer par… ».");
                return;
            }
        }
        if (!BackupManager.snapshot(activity, ds, "avant_remplacement"))
        {
            message(activity, "Rien n'a été écrit", "La copie automatique avant écriture est impossible.");
            return;
        }
        String category = ds.getExerciseCategory(res.substitute);
        final String bodyPart = category == null || category.isEmpty() ? ds.getExerciseCategory(r.exercise) : category;
        final Context appContext = activity.getApplicationContext();
        new Thread(() -> {
            String error = null;
            boolean changed = false;
            try
            {
                EngineStorage.Loaded current = EngineRepository.get(appContext);
                if (current.status != EngineStorage.Status.OK || !current.content.sameTexts(input.content))
                {
                    changed = true;
                }
                else
                {
                    EngineRepository.rewrite(appContext, ExerciseSubstitution.apply(current.content, planFile, r, res), current.state);
                }
            }
            catch (Exception e)
            {
                Log.e(TAG, "Ecriture du remplacement impossible", e);
                CrashLog.record("remplacement_ecriture", e);
                error = e.getMessage();
            }
            final String err = error;
            final boolean again = changed;
            activity.runOnUiThread(() -> {
                if (again)
                {
                    message(activity, "Rien n'a été écrit", "Les données du moteur ont changé depuis le calcul. Relance « Remplacer par… ».");
                    return;
                }
                if (err != null)
                {
                    message(activity, "Écriture impossible", err + "\n\nSi une partie a été écrite, la copie automatique "
                            + "« avant_remplacement » permet de revenir en arrière.");
                    return;
                }
                String text;
                boolean ok = true;
                try
                {
                    ds.applyPlannedSetReplacement(date, r, bodyPart);
                    ds.saveWorkoutData(appContext);
                    text = "« " + r.exercise + " » remplacé par « " + res.substitute + " » (" + r.added.size() + " série(s), "
                            + r.kept + " série(s) cochée(s) gardée(s)), remplacement journalisé, plan en attente mis à jour. "
                            + "Copie automatique faite avant (avant_remplacement).\n"
                            + BackupManager.snapshotAfter(appContext, ds, "apres_remplacement");
                }
                catch (RuntimeException e)
                {
                    Log.e(TAG, "Carnet non mis a jour apres remplacement", e);
                    CrashLog.record("remplacement_carnet", e);
                    ok = false;
                    text = "Journal et plan en attente écrits, mais le carnet n'a pas pu être mis à jour : " + e.getMessage()
                            + "\n\nLa copie automatique « avant_remplacement » permet de revenir en arrière.";
                }
                if (activity.isFinishing())
                {
                    return;
                }
                final boolean replaced = ok;
                new AlertDialog.Builder(activity).setTitle("Exercice remplacé").setMessage(text)
                        .setPositiveButton("OK", (dialog, which) -> {
                            if (replaced && done != null)
                            {
                                done.onReplaced(res.substitute);
                            }
                        })
                        .setCancelable(false)
                        .show();
            });
        }, AppNames.FILE_PREFIX + "-remplacement-ecriture").start();
    }

    private static boolean hasPlannedOpenSet(List<WorkoutSet> sets, String exercise)
    {
        for (WorkoutSet s : sets)
        {
            if (exercise.equals(s.getExerciseName()) && s.hasPlannedValues() && !s.isCompleted())
            {
                return true;
            }
        }
        return false;
    }

    private static List<WorkoutSet> daySets(DataStorage ds, String date)
    {
        int position = ds.getDayPosition(date);
        return position < 0 ? new ArrayList<WorkoutSet>() : new ArrayList<WorkoutSet>(ds.getWorkoutDays().get(position).getSets());
    }

    private static void dismiss(Activity activity, AlertDialog dialog)
    {
        if (!activity.isFinishing() && dialog.isShowing())
        {
            dialog.dismiss();
        }
    }

    private static void message(Activity activity, String title, String text)
    {
        new AlertDialog.Builder(activity).setTitle(title).setMessage(text).setPositiveButton("OK", null).show();
    }
}

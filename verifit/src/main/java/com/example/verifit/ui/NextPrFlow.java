package com.example.verifit.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.util.Log;
import android.widget.EditText;
import android.widget.LinearLayout;

import com.example.verifit.AppNames;
import com.example.verifit.BackupManager;
import com.example.verifit.BuildConfig;
import com.example.verifit.CrashLog;
import com.example.verifit.DataStorage;
import com.example.verifit.EngineContent;
import com.example.verifit.EngineEndOfSession;
import com.example.verifit.EngineRepository;
import com.example.verifit.EngineSession;
import com.example.verifit.EngineStorage;
import com.example.verifit.NextPr;
import com.example.verifit.PlannedSetReplacement;
import com.example.verifit.PythonEngine;
import com.example.verifit.model.WorkoutSet;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * Ecran d'un exercice > menu « Proposer un autre RM » (lot M6a.1, 17/12/2026, voir NextPr).
 *
 * 1. donnees du moteur lues hors du thread principal ; plan en attente du jour qui contient
 *    l'exercice (sans lui, refus : le moteur ne devine pas le cycle) ;
 * 2. choix de la serie de travail prevue non cochee dont le RM est rejete, raison facultative ;
 * 3. calcul (PythonEngine.nextPr) hors du thread principal ;
 * 4. confirmation (series remplacees, gardees, nouvelles ; une serie non cochee deja modifiee
 *    est signalee) ;
 * 5. ecriture : copie automatique avant_next_pr, donnees du moteur relues et comparees, journal
 *    next_pr_rejections.jsonl puis plan en attente, puis le carnet, copie apres_next_pr.
 */
public final class NextPrFlow
{
    private static final String TAG = "NextPrFlow";

    private NextPrFlow() {}

    public static boolean enabled()
    {
        return BuildConfig.ENGINE_IN_SESSION;
    }

    public interface Done
    {
        void onReplaced();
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
        final List<NextPr.Candidate> candidates = NextPr.candidates(daySets(ds, date), exercise);
        if (candidates.isEmpty())
        {
            message(activity, "Aucune série à remplacer", "Aucune série de travail prévue non cochée pour « " + exercise
                    + " » le " + date + ". Seules les séries d'un plan (générées ou importées) peuvent changer de RM.");
            return;
        }
        final Context appContext = activity.getApplicationContext();
        new Thread(() -> {
            EngineStorage.Loaded loaded;
            try
            {
                loaded = EngineRepository.get(appContext);
            }
            catch (RuntimeException e)
            {
                CrashLog.record("next_pr_lecture", e);
                activity.runOnUiThread(() -> message(activity, "Action impossible", "Lecture des données du moteur : " + e.getMessage()));
                return;
            }
            final EngineStorage.Loaded data = loaded;
            activity.runOnUiThread(() -> {
                if (activity.isFinishing())
                {
                    return;
                }
                if (data.status != EngineStorage.Status.OK)
                {
                    message(activity, "Données du moteur indisponibles", data.status == EngineStorage.Status.EMPTY
                            ? "Importe d'abord les données du moteur : Réglages > Moteur > Importer les données du moteur."
                            : data.problem + "\n\nRefais l'import (Réglages > Moteur).");
                    return;
                }
                String planFile;
                try
                {
                    planFile = PlannedSetReplacement.findPlan(data.content.text(EngineContent.PLANS), date, exercise);
                }
                catch (RuntimeException e)
                {
                    CrashLog.record("next_pr_plan", e);
                    message(activity, "Action impossible", "Plans en attente illisibles : " + e.getMessage());
                    return;
                }
                if (planFile == null)
                {
                    message(activity, "Pas de plan en attente", "Aucun plan en attente du " + date + " ne contient « " + exercise
                            + " ». Sans lui, le moteur ne sait pas quel cycle et quel type de séance recalculer : rien n'est fait.");
                    return;
                }
                choose(activity, data, planFile, exercise, date, candidates, done);
            });
        }, AppNames.FILE_PREFIX + "-next-pr-lecture").start();
    }

    private static void choose(final Activity activity, final EngineStorage.Loaded data, final String planFile,
                               final String exercise, final String date, final List<NextPr.Candidate> candidates,
                               final Done done)
    {
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < labels.length; i++)
        {
            labels[i] = candidates.get(i).label();
        }
        final int[] selected = {0};
        final EditText reason = new EditText(activity);
        reason.setHint("Raison (facultative)");
        reason.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        box.setPadding(pad, 0, pad, 0);
        box.addView(reason);
        new AlertDialog.Builder(activity)
                .setTitle("Quel RM rejeter ?")
                .setSingleChoiceItems(labels, 0, (dialog, which) -> selected[0] = which)
                .setView(box)
                .setPositiveButton("Calculer", (dialog, which) -> compute(activity, data, planFile, exercise, date,
                        candidates.get(selected[0]).rm, reason.getText().toString().trim(), done))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private static void compute(final Activity activity, final EngineStorage.Loaded data, final String planFile,
                                final String exercise, final String date, final int rm, final String reason, final Done done)
    {
        final Context appContext = activity.getApplicationContext();
        final Map<String, EngineSession.Assist> assistance = GenerateSessionFlow.assistance(MainActivity.dataStorage);
        final String plan = NextPr.planContent(data.content.text(EngineContent.PLANS), planFile);
        final String timestamp = EngineEndOfSession.timestamp(new Date());
        final AlertDialog progress = new AlertDialog.Builder(activity).setMessage("Calcul en cours…").setCancelable(false).show();
        new Thread(() -> {
            NextPr.Result result = null;
            String error = null;
            try
            {
                result = PythonEngine.nextPr(appContext, data.content, assistance, plan, exercise, rm,
                        reason.isEmpty() ? null : reason, timestamp);
            }
            catch (Exception e)
            {
                Log.e(TAG, "Calcul Next PR impossible", e);
                CrashLog.record("next_pr_calcul", e);
                error = e.getMessage();
            }
            final NextPr.Result res = result;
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
                    message(activity, "Aucune autre proposition", "Le moteur ne trouve aucune série sans les RM "
                            + res.excluded + ".\n\n" + String.join("\n", res.warnings) + "\n\nRien n'a été écrit, les séries prévues restent.");
                    return;
                }
                final PlannedSetReplacement.Result r = PlannedSetReplacement.compute(
                        daySets(MainActivity.dataStorage, date), exercise, null, res.newSets);
                new AlertDialog.Builder(activity)
                        .setTitle("Remplacer les séries de « " + exercise + " » ?")
                        .setMessage(NextPr.describe(r, res) + "\n\nUne copie automatique est faite avant.")
                        .setPositiveButton("Remplacer", (dialog, which) -> write(activity, data, planFile, date, r, res, done))
                        .setNegativeButton("Annuler", null)
                        .show();
            });
        }, AppNames.FILE_PREFIX + "-next-pr-calcul").start();
    }

    private static void write(final Activity activity, final EngineStorage.Loaded input, final String planFile,
                              final String date, final PlannedSetReplacement.Result r, final NextPr.Result res, final Done done)
    {
        final DataStorage ds = MainActivity.dataStorage;
        // Carnet modifie depuis le calcul (serie cochee, supprimee) : rien n'est ecrit.
        List<WorkoutSet> now = daySets(ds, date);
        for (WorkoutSet s : r.removed)
        {
            if (!now.contains(s) || s.isCompleted())
            {
                message(activity, "Rien n'a été écrit", "La séance a changé depuis le calcul. Relance « Proposer un autre RM ».");
                return;
            }
        }
        if (!BackupManager.snapshot(activity, ds, "avant_next_pr"))
        {
            message(activity, "Rien n'a été écrit", "La copie automatique avant écriture est impossible.");
            return;
        }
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
                    EngineRepository.rewrite(appContext, NextPr.apply(current.content, planFile, r, res), current.state);
                }
            }
            catch (Exception e)
            {
                Log.e(TAG, "Ecriture Next PR impossible", e);
                CrashLog.record("next_pr_ecriture", e);
                error = e.getMessage();
            }
            final String err = error;
            final boolean again = changed;
            activity.runOnUiThread(() -> {
                if (again)
                {
                    message(activity, "Rien n'a été écrit", "Les données du moteur ont changé depuis le calcul. Relance « Proposer un autre RM ».");
                    return;
                }
                if (err != null)
                {
                    message(activity, "Écriture impossible", err + "\n\nSi une partie a été écrite, la copie automatique "
                            + "« avant_next_pr » permet de revenir en arrière.");
                    return;
                }
                String text;
                try
                {
                    ds.applyPlannedSetReplacement(date, r, null);
                    ds.saveWorkoutData(appContext);
                    text = "Séries remplacées (" + r.added.size() + " nouvelle(s), " + r.kept + " gardée(s)), rejet journalisé, "
                            + "plan en attente mis à jour. Copie automatique faite avant (avant_next_pr).\n"
                            + BackupManager.snapshotAfter(appContext, ds, "apres_next_pr");
                }
                catch (RuntimeException e)
                {
                    Log.e(TAG, "Carnet non mis a jour apres Next PR", e);
                    CrashLog.record("next_pr_carnet", e);
                    text = "Journal et plan en attente écrits, mais le carnet n'a pas pu être mis à jour : " + e.getMessage()
                            + "\n\nLa copie automatique « avant_next_pr » permet de revenir en arrière.";
                }
                if (done != null)
                {
                    done.onReplaced();
                }
                if (!activity.isFinishing())
                {
                    message(activity, "Autre RM proposé", text);
                }
            });
        }, AppNames.FILE_PREFIX + "-next-pr-ecriture").start();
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

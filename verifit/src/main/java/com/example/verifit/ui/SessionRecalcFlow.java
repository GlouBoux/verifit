package com.example.verifit.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.util.Log;

import com.example.verifit.AppNames;
import com.example.verifit.BackupManager;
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
import com.example.verifit.SessionRecalc;
import com.example.verifit.model.WorkoutSet;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * Ecran d'un exercice > menu « Recalculer avec les séries faites » (lot M6a.5, 17/12/2026, voir
 * SessionRecalc). Declenche a la main (decision de Romain du 17/12/2026 : pas de seuil).
 *
 * 1. au moins une serie cochee et une serie prevue non cochee (ni sautee) de l'exercice ce jour ;
 *    plan en attente du jour qui contient l'exercice (sans lui, refus) ;
 * 2. calcul (PythonEngine.recalc) hors du thread principal ;
 * 3. confirmation (records provisoires, series avant et apres) ;
 * 4. ecriture : copie avant_recalcul, donnees du moteur relues et comparees, plan en attente
 *    (fusion + trace), carnet, copie apres_recalcul.
 */
public final class SessionRecalcFlow
{
    private static final String TAG = "SessionRecalcFlow";

    private SessionRecalcFlow() {}

    public static boolean enabled()
    {
        return NextPrFlow.enabled();
    }

    public static void start(final Activity activity, final String exercise, final String date, final Runnable done)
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
        List<WorkoutSet> day = daySets(ds, date);
        final List<double[]> doneSets = SessionRecalc.doneSets(day, exercise);
        if (doneSets.isEmpty())
        {
            message(activity, "Aucune série faite", "Coche d'abord au moins une série de « " + exercise + " » : "
                    + "le recalcul part des séries déjà faites aujourd'hui.");
            return;
        }
        if (!SessionRecalc.hasOpenPlannedSet(day, exercise))
        {
            message(activity, "Rien à recalculer", "Plus aucune série prévue non cochée pour « " + exercise + " » le " + date + ".");
            return;
        }
        final EngineStorage.Loaded data = EngineRepository.get(activity);
        if (data.status != EngineStorage.Status.OK)
        {
            message(activity, "Données du moteur indisponibles", "Importe ou répare d'abord les données du moteur (Réglages > Moteur).");
            return;
        }
        final String planFile;
        try
        {
            planFile = PlannedSetReplacement.findPlan(data.content.text(EngineContent.PLANS), date, exercise);
        }
        catch (RuntimeException e)
        {
            message(activity, "Action impossible", "Plans en attente illisibles : " + e.getMessage());
            return;
        }
        if (planFile == null)
        {
            message(activity, "Pas de plan en attente", "Aucun plan en attente du " + date + " ne contient « " + exercise
                    + " ». Sans lui, le moteur ne sait pas quel cycle et quel type de séance recalculer : rien n'est fait.");
            return;
        }
        compute(activity, data, planFile, exercise, date, doneSets, done);
    }

    private static void compute(final Activity activity, final EngineStorage.Loaded data, final String planFile,
                                final String exercise, final String date, final List<double[]> doneSets, final Runnable done)
    {
        final Context appContext = activity.getApplicationContext();
        final Map<String, EngineSession.Assist> assistance = GenerateSessionFlow.assistance(MainActivity.dataStorage);
        final String plan = NextPr.planContent(data.content.text(EngineContent.PLANS), planFile);
        final String timestamp = EngineEndOfSession.timestamp(new Date());
        final AlertDialog progress = new AlertDialog.Builder(activity).setMessage("Calcul en cours…").setCancelable(false).show();
        new Thread(() -> {
            SessionRecalc.Result result = null;
            String error = null;
            try
            {
                result = PythonEngine.recalc(appContext, data.content, assistance, plan, exercise,
                        SessionRecalc.doneSetsJson(doneSets), timestamp);
            }
            catch (Exception e)
            {
                Log.e(TAG, "Recalcul impossible", e);
                CrashLog.record("recalcul_calcul", e);
                error = e.getMessage();
            }
            final SessionRecalc.Result res = result;
            final String err = error;
            activity.runOnUiThread(() -> {
                if (!activity.isFinishing() && progress.isShowing())
                {
                    progress.dismiss();
                }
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
                    message(activity, "Aucune série calculable", String.join("\n", res.warnings)
                            + "\n\nRien n'a été écrit, les séries prévues restent.");
                    return;
                }
                final PlannedSetReplacement.Result r = PlannedSetReplacement.compute(
                        daySets(MainActivity.dataStorage, date), exercise, null, res.newSets);
                new AlertDialog.Builder(activity)
                        .setTitle("Recalculer « " + exercise + " » ?")
                        .setMessage(SessionRecalc.describe(r, res) + "\n\nUne copie automatique est faite avant.")
                        .setPositiveButton("Remplacer", (dialog, which) -> write(activity, data, planFile, date, r, res, done))
                        .setNegativeButton("Annuler", null)
                        .show();
            });
        }, AppNames.FILE_PREFIX + "-recalcul-calcul").start();
    }

    private static void write(final Activity activity, final EngineStorage.Loaded input, final String planFile,
                              final String date, final PlannedSetReplacement.Result r, final SessionRecalc.Result res,
                              final Runnable done)
    {
        final DataStorage ds = MainActivity.dataStorage;
        List<WorkoutSet> now = daySets(ds, date);
        for (WorkoutSet s : r.removed)
        {
            if (!now.contains(s) || s.isCompleted())
            {
                message(activity, "Rien n'a été écrit", "La séance a changé depuis le calcul. Relance le recalcul.");
                return;
            }
        }
        if (!BackupManager.snapshot(activity, ds, "avant_recalcul"))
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
                    EngineRepository.rewrite(appContext, SessionRecalc.apply(current.content, planFile, r, res), current.state);
                }
            }
            catch (Exception e)
            {
                Log.e(TAG, "Ecriture du recalcul impossible", e);
                CrashLog.record("recalcul_ecriture", e);
                error = e.getMessage();
            }
            final String err = error;
            final boolean again = changed;
            activity.runOnUiThread(() -> {
                if (again)
                {
                    message(activity, "Rien n'a été écrit", "Les données du moteur ont changé depuis le calcul. Relance le recalcul.");
                    return;
                }
                if (err != null)
                {
                    message(activity, "Écriture impossible", err + "\n\nSi une partie a été écrite, la copie automatique "
                            + "« avant_recalcul » permet de revenir en arrière.");
                    return;
                }
                String text;
                try
                {
                    ds.applyPlannedSetReplacement(date, r, null);
                    ds.saveWorkoutData(appContext);
                    text = "Séries recalculées (" + r.added.size() + " nouvelle(s), " + r.kept + " gardée(s)), plan en attente mis à jour. "
                            + "Le record sera enregistré au bilan.\n" + BackupManager.snapshotAfter(appContext, ds, "apres_recalcul");
                }
                catch (RuntimeException e)
                {
                    Log.e(TAG, "Carnet non mis a jour apres recalcul", e);
                    CrashLog.record("recalcul_carnet", e);
                    text = "Plan en attente écrit, mais le carnet n'a pas pu être mis à jour : " + e.getMessage()
                            + "\n\nLa copie automatique « avant_recalcul » permet de revenir en arrière.";
                }
                if (done != null)
                {
                    done.run();
                }
                if (!activity.isFinishing())
                {
                    message(activity, "Séries recalculées", text);
                }
            });
        }, AppNames.FILE_PREFIX + "-recalcul-ecriture").start();
    }

    private static List<WorkoutSet> daySets(DataStorage ds, String date)
    {
        int position = ds.getDayPosition(date);
        return position < 0 ? new ArrayList<WorkoutSet>() : new ArrayList<WorkoutSet>(ds.getWorkoutDays().get(position).getSets());
    }

    private static void message(Activity activity, String title, String text)
    {
        new AlertDialog.Builder(activity).setTitle(title).setMessage(text).setPositiveButton("OK", null).show();
    }
}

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
import com.example.verifit.EngineRepository;
import com.example.verifit.EngineStorage;
import com.example.verifit.PlannedSetReplacement;
import com.example.verifit.PlannedSetSkip;
import com.example.verifit.model.WorkoutSet;

import java.util.ArrayList;
import java.util.List;

/**
 * Ecran d'un exercice > menu « Sauter une série… » (lot M6a.4, 17/12/2026, voir PlannedSetSkip).
 *
 * 1. series de travail prevues non cochees de l'exercice (sautees comprises) ; plan en attente
 *    du jour qui contient l'exercice (sans lui, refus) ;
 * 2. une serie non sautee : choix de la raison (liste fermee) ; une serie sautee : « Reprendre » ;
 * 3. ecriture : copie avant_saut_serie, donnees du moteur relues et comparees, plan en attente
 *    reecrit (champ "sautee" de la serie de meme rang), carnet (WorkoutSet.skipReason), copie
 *    apres_saut_serie. Rien n'est journalise a ce moment : la raison part dans le journal des
 *    series au bilan de fin de seance.
 */
public final class SkipSetFlow
{
    private static final String TAG = "SkipSetFlow";

    private SkipSetFlow() {}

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
        final List<WorkoutSet> candidates = PlannedSetSkip.candidates(daySets(ds, date), exercise);
        if (candidates.isEmpty())
        {
            message(activity, "Aucune série à sauter", "Aucune série de travail prévue non cochée pour « " + exercise
                    + " » le " + date + ".");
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
                    + " » : le bilan ne saurait pas que la série est sautée. Rien n'est fait.");
            return;
        }
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < labels.length; i++)
        {
            labels[i] = PlannedSetSkip.candidateLabel(candidates.get(i));
        }
        new AlertDialog.Builder(activity)
                .setTitle("Quelle série ?")
                .setItems(labels, (dialog, which) -> {
                    WorkoutSet target = candidates.get(which);
                    if (target.isSkipped())
                    {
                        confirmResume(activity, data, planFile, date, target, done);
                    }
                    else
                    {
                        chooseReason(activity, data, planFile, date, target, done);
                    }
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private static void chooseReason(final Activity activity, final EngineStorage.Loaded data, final String planFile,
                                     final String date, final WorkoutSet target, final Runnable done)
    {
        new AlertDialog.Builder(activity)
                .setTitle("Sauter " + PlannedSetSkip.candidateLabel(target) + " : pourquoi ?")
                .setItems(PlannedSetSkip.REASON_LABELS.toArray(new String[0]), (dialog, which) ->
                        write(activity, data, planFile, date, target, PlannedSetSkip.REASONS.get(which), done))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private static void confirmResume(final Activity activity, final EngineStorage.Loaded data, final String planFile,
                                      final String date, final WorkoutSet target, final Runnable done)
    {
        new AlertDialog.Builder(activity)
                .setTitle("Reprendre cette série ?")
                .setMessage(PlannedSetSkip.candidateLabel(target) + "\n\nElle redevient une série prévue à faire.")
                .setPositiveButton("Reprendre", (dialog, which) -> write(activity, data, planFile, date, target, null, done))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private static void write(final Activity activity, final EngineStorage.Loaded input, final String planFile,
                              final String date, final WorkoutSet target, final String reason, final Runnable done)
    {
        final DataStorage ds = MainActivity.dataStorage;
        final List<WorkoutSet> now = daySets(ds, date);
        if (!now.contains(target) || target.isCompleted())
        {
            message(activity, "Rien n'a été écrit", "La séance a changé entre-temps. Relance « Sauter une série… ».");
            return;
        }
        final String backup = reason == null ? "reprise_serie" : "saut_serie";
        if (!BackupManager.snapshot(activity, ds, "avant_" + backup))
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
                    EngineRepository.rewrite(appContext, PlannedSetSkip.apply(current.content, planFile, now, target, reason),
                            current.state);
                }
            }
            catch (Exception e)
            {
                Log.e(TAG, "Ecriture du saut impossible", e);
                CrashLog.record("saut_serie", e);
                error = e.getMessage();
            }
            final String err = error;
            final boolean again = changed;
            activity.runOnUiThread(() -> {
                if (again)
                {
                    message(activity, "Rien n'a été écrit", "Les données du moteur ont changé entre-temps. Relance l'action.");
                    return;
                }
                if (err != null)
                {
                    message(activity, "Écriture impossible", err + "\n\nRien n'a été changé dans le carnet. "
                            + "La copie « avant_" + backup + " » permet de revenir en arrière si besoin.");
                    return;
                }
                target.setSkipReason(reason);
                ds.saveWorkoutData(appContext);
                String text = (reason == null ? "Série reprise : " : "Série sautée (" + PlannedSetSkip.label(reason) + ") : ")
                        + PlannedSetSkip.setText(target) + ". Plan en attente mis à jour"
                        + (reason == null ? "." : " ; la raison partira dans le journal des séries au bilan.")
                        + "\n" + BackupManager.snapshotAfter(appContext, ds, "apres_" + backup);
                if (done != null)
                {
                    done.run();
                }
                if (!activity.isFinishing())
                {
                    message(activity, reason == null ? "Série reprise" : "Série sautée", text);
                }
            });
        }, AppNames.FILE_PREFIX + "-saut-serie").start();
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

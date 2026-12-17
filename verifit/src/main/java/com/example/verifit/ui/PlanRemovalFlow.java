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
import com.example.verifit.EngineStorage;
import com.example.verifit.PendingPlanRemoval;
import com.example.verifit.PlannedSetReplacement;
import com.example.verifit.model.WorkoutSet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

/**
 * Retrait d'un plan en attente (retour Romain du 10/12/2026, PendingPlanRemoval), sorti de
 * PlanTrackingActivity au lot M6a.3 (17/12/2026) pour etre ouvert de deux endroits :
 * - Suivi des plans > « Retirer un plan en attente… » (tous les plans) ;
 * - onglet Workout > menu « ... » > « Annuler la séance planifiée… » (plans du jour affiche,
 *   seulement avec BuildConfig.ENGINE_IN_SESSION).
 *
 * Motif : erreur de generation (rien journalise) ou seance annulee (categorie + note dans
 * seances_annulees.jsonl, comme --annuler sur le PC). Lot M6a.3 (decision de Romain) : pour les
 * deux motifs, les series prevues non cochees du jour du plan sont aussi retirees du carnet
 * (PendingPlanRemoval.carnetRemovals), la ou ENGINE_IN_SESSION est vrai. Ecriture : copie
 * avant_retrait_plan, donnees du moteur relues et comparees, journal puis plan, carnet,
 * copie apres_retrait_plan.
 */
public final class PlanRemovalFlow
{
    private static final String TAG = "PlanRemovalFlow";

    private PlanRemovalFlow() {}

    // Retire aussi les series prevues non cochees du carnet (lot M6a.3, 🧪 TEST d'abord).
    public static boolean removesCarnetSets()
    {
        return BuildConfig.ENGINE_IN_SESSION;
    }

    // Suivi des plans : choix parmi tous les plans en attente.
    public static void chooseAny(final Activity activity, final Runnable done)
    {
        final EngineStorage.Loaded loaded = loadOrExplain(activity);
        if (loaded == null)
        {
            return;
        }
        final List<PendingPlanRemoval.Entry> entries;
        try
        {
            entries = PendingPlanRemoval.list(loaded.content.text(EngineContent.PLANS));
        }
        catch (RuntimeException e)
        {
            message(activity, "Retrait impossible", "Plans en attente illisibles : " + e.getMessage());
            return;
        }
        if (entries.isEmpty())
        {
            message(activity, "Aucun plan en attente", "Il n'y a rien à retirer.");
            return;
        }
        choose(activity, loaded, entries, entries.size() - 1, "Plan à retirer", done);
    }

    // Onglet Workout : plans en attente de la seance du jour affiche.
    public static void cancelDay(final Activity activity, final String date, final Runnable done)
    {
        final EngineStorage.Loaded loaded = loadOrExplain(activity);
        if (loaded == null)
        {
            return;
        }
        final List<PendingPlanRemoval.Entry> entries;
        try
        {
            entries = PendingPlanRemoval.forDate(loaded.content.text(EngineContent.PLANS), date);
        }
        catch (RuntimeException e)
        {
            message(activity, "Annulation impossible", "Plans en attente illisibles : " + e.getMessage());
            return;
        }
        if (entries.isEmpty())
        {
            message(activity, "Aucune séance planifiée", "Aucun plan en attente pour le " + date
                    + ". Pour retirer un autre plan : Réglages > Moteur > Suivi des plans.");
            return;
        }
        if (entries.size() == 1)
        {
            chooseReason(activity, loaded, entries.get(0), done);
            return;
        }
        choose(activity, loaded, entries, 0, "Séance planifiée à annuler", done);
    }

    private static EngineStorage.Loaded loadOrExplain(Activity activity)
    {
        if (MainActivity.dataStorage == null || MainActivity.dataStorage.hasLoadProblem())
        {
            message(activity, "Retrait impossible", "Les données de l'app sont illisibles. Restaure d'abord un backup.");
            return null;
        }
        EngineStorage.Loaded loaded = EngineRepository.get(activity);
        if (loaded.status != EngineStorage.Status.OK)
        {
            message(activity, "Retrait impossible", "Données du moteur absentes ou bloquées.");
            return null;
        }
        return loaded;
    }

    private static void choose(final Activity activity, final EngineStorage.Loaded loaded,
                               final List<PendingPlanRemoval.Entry> entries, int initial, String title, final Runnable done)
    {
        String[] labels = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++)
        {
            labels[i] = entries.get(i).describe();
        }
        final int[] selected = {initial};
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setSingleChoiceItems(labels, selected[0], (dialog, which) -> selected[0] = which)
                .setPositiveButton("Suivant", (dialog, which) -> chooseReason(activity, loaded, entries.get(selected[0]), done))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private static void chooseReason(final Activity activity, final EngineStorage.Loaded loaded,
                                     final PendingPlanRemoval.Entry entry, final Runnable done)
    {
        String[] reasons = {
                "Erreur de génération (mauvais cycle...) : retiré sans trace",
                "Séance annulée : journalisée comme sur le PC (--annuler)"};
        new AlertDialog.Builder(activity)
                .setTitle("Pourquoi retirer « " + (entry.label.isEmpty() ? entry.fileName : entry.label) + " » ?")
                .setItems(reasons, (dialog, which) -> {
                    if (which == 0)
                    {
                        confirm(activity, loaded, entry, null, "", done);
                    }
                    else
                    {
                        chooseCategory(activity, loaded, entry, done);
                    }
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private static void chooseCategory(final Activity activity, final EngineStorage.Loaded loaded,
                                       final PendingPlanRemoval.Entry entry, final Runnable done)
    {
        final int[] selected = {0};
        final EditText note = new EditText(activity);
        note.setHint("Note (facultative)");
        note.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        box.setPadding(pad, 0, pad, 0);
        box.addView(note);
        new AlertDialog.Builder(activity)
                .setTitle("Séance annulée : catégorie")
                .setSingleChoiceItems(PendingPlanRemoval.CATEGORY_LABELS.toArray(new String[0]), 0,
                        (dialog, which) -> selected[0] = which)
                .setView(box)
                .setPositiveButton("Suivant", (dialog, which) -> confirm(activity, loaded, entry,
                        PendingPlanRemoval.CATEGORIES.get(selected[0]), note.getText().toString().trim(), done))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private static void confirm(final Activity activity, final EngineStorage.Loaded loaded,
                                final PendingPlanRemoval.Entry entry, final String category, final String note,
                                final Runnable done)
    {
        String what = category == null
                ? "Rien ne sera journalisé (erreur de génération)."
                : "Annulation journalisée : " + PendingPlanRemoval.CATEGORY_LABELS.get(PendingPlanRemoval.CATEGORIES.indexOf(category))
                + (note.isEmpty() ? "" : " (« " + note + " »)") + ".";
        final List<PlannedSetReplacement.Result> removals = removesCarnetSets()
                ? PendingPlanRemoval.carnetRemovals(daySets(MainActivity.dataStorage, entry.sessionDate), entry)
                : Collections.<PlannedSetReplacement.Result>emptyList();
        String carnet = removesCarnetSets() && !entry.sessionDate.isEmpty()
                ? PendingPlanRemoval.carnetSummary(removals, entry.sessionDate)
                : "Les séries déjà dans le carnet ne changent pas.";
        new AlertDialog.Builder(activity)
                .setTitle("Retirer ce plan ?")
                .setMessage(entry.describe() + "\n\n" + what + "\n\n" + carnet + "\n\nUne copie automatique est faite avant.")
                .setPositiveButton("Retirer", (dialog, which) -> remove(activity, loaded, entry, category, note, removals, done))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private static void remove(final Activity activity, final EngineStorage.Loaded input, final PendingPlanRemoval.Entry entry,
                               final String category, final String note, final List<PlannedSetReplacement.Result> removals,
                               final Runnable done)
    {
        final DataStorage ds = MainActivity.dataStorage;
        // Carnet modifie depuis la confirmation (serie cochee, supprimee) : rien n'est ecrit.
        List<WorkoutSet> now = daySets(ds, entry.sessionDate);
        for (PlannedSetReplacement.Result r : removals)
        {
            for (WorkoutSet s : r.removed)
            {
                if (!now.contains(s) || s.isCompleted())
                {
                    message(activity, "Retrait non fait", "La séance a changé depuis la confirmation. Rien n'a été écrit : relance le retrait.");
                    return;
                }
            }
        }
        if (!BackupManager.snapshot(activity, ds, "avant_retrait_plan"))
        {
            message(activity, "Retrait non fait", "La copie automatique avant écriture est impossible. Rien n'a été écrit.");
            return;
        }
        final Context appContext = activity.getApplicationContext();
        new Thread(() -> {
            String title;
            String text;
            boolean saved = false;
            try
            {
                EngineStorage.Loaded current = EngineRepository.get(appContext);
                if (current.status != EngineStorage.Status.OK || !current.content.sameTexts(input.content))
                {
                    title = "Retrait non fait";
                    text = "Les données du moteur ont changé entre-temps. Rien n'a été écrit : relance le retrait.";
                }
                else
                {
                    EngineContent next = PendingPlanRemoval.apply(current.content, entry.fileName, category, note,
                            EngineEndOfSession.timestamp(new Date()));
                    EngineRepository.rewrite(appContext, next, current.state);
                    saved = true;
                    title = "Plan retiré";
                    text = "Écrit et relu sur le téléphone : " + entry.fileName + " retiré"
                            + (category == null ? " (rien journalisé)." : ", annulation journalisée.");
                }
            }
            catch (Exception e)
            {
                Log.e(TAG, "Retrait du plan impossible", e);
                CrashLog.record("retrait_plan", e);
                title = "Retrait non fait";
                text = "Écriture impossible : " + e.getMessage() + "\n\nSi une partie a été écrite, la copie automatique "
                        + "« avant_retrait_plan » permet de revenir en arrière.";
            }
            final String shownTitle = title;
            final String writtenText = text;
            final boolean engineWritten = saved;
            activity.runOnUiThread(() -> {
                String shownText = writtenText;
                if (engineWritten)
                {
                    shownText += "\n" + applyCarnet(appContext, ds, entry.sessionDate, removals)
                            + "\nCopie automatique faite avant (avant_retrait_plan).\n"
                            + BackupManager.snapshotAfter(appContext, ds, "apres_retrait_plan");
                }
                if (done != null)
                {
                    done.run();
                }
                if (!activity.isFinishing())
                {
                    message(activity, shownTitle, shownText);
                }
            });
        }, AppNames.FILE_PREFIX + "-retrait-plan").start();
    }

    // Retire du carnet les series prevues non cochees ; texte du resultat.
    private static String applyCarnet(Context context, DataStorage ds, String date, List<PlannedSetReplacement.Result> removals)
    {
        int toRemove = 0;
        for (PlannedSetReplacement.Result r : removals)
        {
            toRemove += r.removed.size();
        }
        if (toRemove == 0)
        {
            return removesCarnetSets() ? "Carnet inchangé (aucune série prévue non cochée)." : "";
        }
        int removed = 0;
        try
        {
            for (PlannedSetReplacement.Result r : removals)
            {
                if (r.removed.isEmpty())
                {
                    continue;
                }
                ds.applyPlannedSetReplacement(date, r, null);
                removed += r.removed.size();
            }
            ds.saveWorkoutData(context);
            return "Carnet : " + removed + " série(s) prévue(s) non cochée(s) retirée(s).";
        }
        catch (RuntimeException e)
        {
            Log.e(TAG, "Carnet non mis a jour apres retrait", e);
            CrashLog.record("retrait_plan_carnet", e);
            ds.saveWorkoutData(context);
            return "Plan retiré, mais le carnet n'a été mis à jour qu'en partie (" + removed + " série(s) retirée(s)) : "
                    + e.getMessage() + ". La copie « avant_retrait_plan » permet de revenir en arrière.";
        }
    }

    private static List<WorkoutSet> daySets(DataStorage ds, String date)
    {
        if (ds == null || date == null || date.isEmpty())
        {
            return new ArrayList<WorkoutSet>();
        }
        int position = ds.getDayPosition(date);
        return position < 0 ? new ArrayList<WorkoutSet>() : new ArrayList<WorkoutSet>(ds.getWorkoutDays().get(position).getSets());
    }

    private static void message(Activity activity, String title, String text)
    {
        new AlertDialog.Builder(activity).setTitle(title).setMessage(text).setPositiveButton("OK", null).show();
    }
}

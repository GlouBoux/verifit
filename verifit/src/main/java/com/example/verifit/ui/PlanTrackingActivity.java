package com.example.verifit.ui;

import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.util.Log;
import android.util.TypedValue;
import android.view.MenuItem;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;

import com.example.verifit.AppNames;
import com.example.verifit.BackupManager;
import com.example.verifit.CrashLog;
import com.example.verifit.DataStorage;
import com.example.verifit.EngineContent;
import com.example.verifit.EngineEndOfSession;
import com.example.verifit.EnginePlanTracking;
import com.example.verifit.EngineRepository;
import com.example.verifit.EngineStorage;
import com.example.verifit.PendingPlanRemoval;
import com.example.verifit.PythonEngine;

import java.util.Date;
import java.util.List;

/**
 * Ecran « Suivi des plans » (lot M5b.4, 21/11/2026) : l'equivalent de l'onglet Suivi_PR du PC,
 * par plan en attente, prevu contre realise, avec les PR enregistres de l'app. Calcul par le
 * moteur (PythonEngine.planTracking) hors du fil principal, texte EnginePlanTracking. Le calcul
 * n'ecrit rien. Ouvert depuis Reglages > Moteur, seulement si EndOfSessionFlow.enabled().
 *
 * Bouton « Retirer un plan en attente » (retour Romain 10/12/2026, PendingPlanRemoval) : seule
 * ecriture de cet ecran. Motif demande : erreur de generation (rien journalise) ou seance
 * annulee (categorie + note dans seances_annulees.jsonl, comme --annuler sur le PC). Copie
 * automatique avant (avant_retrait_plan) et apres (apres_retrait_plan).
 */
public class PlanTrackingActivity extends AppCompatActivity
{
    private static final String TAG = "PlanTrackingActivity";

    private TextView body;

    @Override
    protected void onCreate(Bundle savedInstanceState)
    {
        super.onCreate(savedInstanceState);
        setTitle("Suivi des plans");
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null)
        {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        list.setPadding(pad, pad, pad, pad);
        Button remove = new Button(this);
        remove.setText("Retirer un plan en attente…");
        remove.setOnClickListener(v -> chooseRemoval());
        list.addView(remove);
        body = new TextView(this);
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        body.setTextIsSelectable(true);
        list.addView(body);
        scroll.addView(list);
        setContentView(scroll);
        compute();
    }

    private void compute()
    {
        EngineStorage.Loaded loaded = EngineRepository.get(this);
        if (loaded.status != EngineStorage.Status.OK)
        {
            body.setText(loaded.status == EngineStorage.Status.EMPTY
                    ? "Aucune donnée du moteur dans l'app."
                    : "Données du moteur bloquées :\n" + loaded.problem);
            return;
        }
        DataStorage ds = MainActivity.dataStorage;
        if (ds == null || ds.hasLoadProblem())
        {
            body.setText("Les données de l'app sont illisibles : suivi impossible.");
            return;
        }
        body.setText("Calcul du suivi…");
        final String export = ds.buildCoachingExportJson(EngineEndOfSession.timestamp(new Date()));
        new Thread(() -> {
            String text;
            try
            {
                text = EnginePlanTracking.text(PythonEngine.planTracking(getApplicationContext(), loaded.content, export));
            }
            catch (Exception e)
            {
                Log.e(TAG, "Suivi impossible", e);
                CrashLog.record("suivi_plans", e);
                text = "Suivi impossible : " + e.getMessage();
            }
            final String shown = text;
            runOnUiThread(() -> {
                if (!isFinishing())
                {
                    body.setText(shown);
                }
            });
        }, AppNames.FILE_PREFIX + "-suivi-plans").start();
    }

    // ---------------------------------------------------------------- retrait d'un plan

    private void chooseRemoval()
    {
        final EngineStorage.Loaded loaded = EngineRepository.get(this);
        if (loaded.status != EngineStorage.Status.OK)
        {
            message("Retrait impossible", "Données du moteur absentes ou bloquées.");
            return;
        }
        final List<PendingPlanRemoval.Entry> entries;
        try
        {
            entries = PendingPlanRemoval.list(loaded.content.text(EngineContent.PLANS));
        }
        catch (RuntimeException e)
        {
            message("Retrait impossible", "Plans en attente illisibles : " + e.getMessage());
            return;
        }
        if (entries.isEmpty())
        {
            message("Aucun plan en attente", "Il n'y a rien à retirer.");
            return;
        }
        String[] labels = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++)
        {
            labels[i] = entries.get(i).describe();
        }
        final int[] selected = {entries.size() - 1};
        new AlertDialog.Builder(this)
                .setTitle("Plan à retirer")
                .setSingleChoiceItems(labels, selected[0], (dialog, which) -> selected[0] = which)
                .setPositiveButton("Suivant", (dialog, which) -> chooseReason(loaded, entries.get(selected[0])))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void chooseReason(final EngineStorage.Loaded loaded, final PendingPlanRemoval.Entry entry)
    {
        String[] reasons = {
                "Erreur de génération (mauvais cycle...) : retiré sans trace",
                "Séance annulée : journalisée comme sur le PC (--annuler)"};
        new AlertDialog.Builder(this)
                .setTitle("Pourquoi retirer ce plan ?")
                .setItems(reasons, (dialog, which) -> {
                    if (which == 0)
                    {
                        confirmRemoval(loaded, entry, null, "");
                    }
                    else
                    {
                        chooseCategory(loaded, entry);
                    }
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void chooseCategory(final EngineStorage.Loaded loaded, final PendingPlanRemoval.Entry entry)
    {
        final int[] selected = {0};
        final EditText note = new EditText(this);
        note.setHint("Note (facultative)");
        note.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, 0, pad, 0);
        box.addView(note);
        new AlertDialog.Builder(this)
                .setTitle("Séance annulée : catégorie")
                .setSingleChoiceItems(PendingPlanRemoval.CATEGORY_LABELS.toArray(new String[0]), 0,
                        (dialog, which) -> selected[0] = which)
                .setView(box)
                .setPositiveButton("Suivant", (dialog, which) -> confirmRemoval(loaded, entry,
                        PendingPlanRemoval.CATEGORIES.get(selected[0]), note.getText().toString().trim()))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void confirmRemoval(final EngineStorage.Loaded loaded, final PendingPlanRemoval.Entry entry,
                                final String category, final String note)
    {
        String what = category == null
                ? "Rien ne sera journalisé (erreur de génération)."
                : "Annulation journalisée : " + PendingPlanRemoval.CATEGORY_LABELS.get(PendingPlanRemoval.CATEGORIES.indexOf(category))
                + (note.isEmpty() ? "" : " (« " + note + " »)") + ".";
        new AlertDialog.Builder(this)
                .setTitle("Retirer ce plan ?")
                .setMessage(entry.describe() + "\n\n" + what + "\nLes séries déjà dans le carnet ne changent pas. "
                        + "Une copie automatique est faite avant.")
                .setPositiveButton("Retirer", (dialog, which) -> remove(loaded, entry, category, note))
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void remove(final EngineStorage.Loaded input, final PendingPlanRemoval.Entry entry,
                        final String category, final String note)
    {
        if (!BackupManager.snapshot(this, MainActivity.dataStorage, "avant_retrait_plan"))
        {
            message("Retrait non fait", "La copie automatique avant écriture est impossible. Rien n'a été écrit.");
            return;
        }
        new Thread(() -> {
            String title;
            String text;
            boolean saved = false;
            try
            {
                EngineStorage.Loaded current = EngineRepository.get(getApplicationContext());
                if (current.status != EngineStorage.Status.OK || !current.content.sameTexts(input.content))
                {
                    title = "Retrait non fait";
                    text = "Les données du moteur ont changé entre-temps. Rien n'a été écrit : relance le retrait.";
                }
                else
                {
                    EngineContent next = PendingPlanRemoval.apply(current.content, entry.fileName, category, note,
                            EngineEndOfSession.timestamp(new Date()));
                    EngineRepository.rewrite(getApplicationContext(), next, current.state);
                    saved = true;
                    title = "Plan retiré";
                    text = "Écrit et relu sur le téléphone : " + entry.fileName + " retiré"
                            + (category == null ? " (rien journalisé)." : ", annulation journalisée.")
                            + " Copie automatique faite avant (avant_retrait_plan).";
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
            final boolean copyAfter = saved;
            runOnUiThread(() -> {
                final String shownText = copyAfter
                        ? writtenText + "\n" + BackupManager.snapshotAfter(getApplicationContext(), MainActivity.dataStorage, "apres_retrait_plan")
                        : writtenText;
                if (isFinishing())
                {
                    return;
                }
                message(shownTitle, shownText);
                compute();
            });
        }, AppNames.FILE_PREFIX + "-retrait-plan").start();
    }

    private void message(String title, String text)
    {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("OK", null).show();
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item)
    {
        if (item.getItemId() == android.R.id.home)
        {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}

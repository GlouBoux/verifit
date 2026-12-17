package com.example.verifit.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.DigitsKeyListener;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import com.example.verifit.AppNames;
import com.example.verifit.BackupManager;
import com.example.verifit.CrashLog;
import com.example.verifit.DataStorage;
import com.example.verifit.EngineContent;
import com.example.verifit.EngineEndOfSession;
import com.example.verifit.EnginePrEntry;
import com.example.verifit.EngineRepository;
import com.example.verifit.EngineSettings;
import com.example.verifit.EngineStorage;
import com.example.verifit.PythonEngine;
import com.example.verifit.model.Exercise;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Ecrans de reglage du moteur (lot M6b, 17/12/2026) : Reglages > Moteur > Cycles, Groupes de
 * remplacement, Disques ; menu d'un exercice > Reglages moteur, PR du moteur. Une seule activite,
 * le mode est dans l'Intent. Validation et contenu a ecrire : EngineSettings (et le moteur Python
 * pour les PR). Toute ecriture passe par commit() : copie avant_, donnees relues et comparees,
 * ecriture atomique, copie apres_.
 */
public class EngineSettingsActivity extends AppCompatActivity
{
    private static final String TAG = "EngineSettings";

    public static final String CYCLES = "cycles";
    public static final String GROUPS = "groupes";
    public static final String PLATES = "disques";
    public static final String EXERCISE = "exercice";
    public static final String PR = "pr";

    private static final String EXTRA_MODE = "mode";
    private static final String EXTRA_EXERCISE = "exercice";

    private String mode;
    private String exerciseName;
    private LinearLayout list;
    private EngineStorage.Loaded loaded;
    private boolean busy;

    // Edition en cours : cycle ou groupe ouvert, et brouillon (exercices ou disques).
    private String editing;             // cle du cycle / nom du groupe ; "" : nouveau groupe
    private boolean editingNew;
    private ArrayList<String> draft;    // cycle : exercices dans l'ordre ; groupe : coches ; disques
    private boolean dirty;
    private EditText groupNameField;
    private String groupNameDraft;

    public static Intent intent(Context context, String mode, String exercise)
    {
        return new Intent(context, EngineSettingsActivity.class)
                .putExtra(EXTRA_MODE, mode)
                .putExtra(EXTRA_EXERCISE, exercise);
    }

    @Override
    protected void onCreate(Bundle state)
    {
        super.onCreate(state);
        mode = getIntent().getStringExtra(EXTRA_MODE);
        exerciseName = getIntent().getStringExtra(EXTRA_EXERCISE);
        if (mode == null)
        {
            finish();
            return;
        }
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null)
        {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        list.setPadding(pad, pad, pad, pad);
        scroll.addView(list);
        setContentView(scroll);
        if (state != null)
        {
            editing = state.getString("editing");
            editingNew = state.getBoolean("editingNew");
            draft = state.getStringArrayList("draft");
            dirty = state.getBoolean("dirty");
            groupNameDraft = state.getString("groupName");
        }
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true)
        {
            @Override
            public void handleOnBackPressed()
            {
                leave();
            }
        });
        reload();
    }

    @Override
    protected void onSaveInstanceState(Bundle out)
    {
        super.onSaveInstanceState(out);
        out.putString("editing", editing);
        out.putBoolean("editingNew", editingNew);
        out.putStringArrayList("draft", draft);
        out.putBoolean("dirty", dirty);
        out.putString("groupName", groupNameField != null ? groupNameField.getText().toString() : groupNameDraft);
    }

    // Retour : d'un cycle ou d'un groupe ouvert vers la liste, avec confirmation s'il reste des
    // changements non enregistres.
    private void leave()
    {
        boolean inEditor = editing != null && (CYCLES.equals(mode) || GROUPS.equals(mode));
        if (dirty)
        {
            new AlertDialog.Builder(this)
                    .setMessage("Abandonner les changements non enregistrés ?")
                    .setPositiveButton("Abandonner", (d, w) -> {
                        closeEditor();
                        if (inEditor)
                        {
                            reload();
                        }
                        else
                        {
                            finish();
                        }
                    })
                    .setNegativeButton("Rester", null)
                    .show();
        }
        else if (inEditor)
        {
            closeEditor();
            reload();
        }
        else
        {
            finish();
        }
    }

    private void closeEditor()
    {
        editing = null;
        editingNew = false;
        draft = null;
        dirty = false;
        groupNameField = null;
        groupNameDraft = null;
    }

    private void reload()
    {
        list.removeAllViews();
        loaded = EngineRepository.get(this);
        if (loaded.status != EngineStorage.Status.OK)
        {
            list.addView(text(loaded.status == EngineStorage.Status.EMPTY
                    ? "Aucune donnée du moteur dans l'app. Importe-les d'abord : Réglages > Moteur > Importer les données du moteur."
                    : "Données du moteur bloquées :\n" + loaded.problem));
            return;
        }
        JsonObject data = loaded.content.data();
        switch (mode)
        {
            case CYCLES:
                if (editing == null)
                {
                    showCycles(data);
                }
                else
                {
                    showCycleEditor(data);
                }
                break;
            case GROUPS:
                if (editing == null)
                {
                    showGroups(data);
                }
                else
                {
                    showGroupEditor(data);
                }
                break;
            case PLATES:
                showPlates(data);
                break;
            case EXERCISE:
                showExercise(data);
                break;
            default:
                showPr(data);
        }
    }

    // ---------------------------------------------------------------- cycles

    private void showCycles(JsonObject data)
    {
        setTitle("Cycles");
        for (final String key : data.getAsJsonObject("cycles").keySet())
        {
            final List<String> names = EngineSettings.cycle(data, key);
            list.addView(heading("Cycle " + key + " (" + names.size() + " exercices)"));
            list.addView(text(numbered(names)));
            list.addView(button("Modifier le cycle " + key, v -> {
                editing = key;
                editingNew = false;
                draft = new ArrayList<String>(names);
                reload();
            }));
        }
        View create = button("Créer un cycle", v -> askNewCycle(data));
        ((LinearLayout.LayoutParams) create.getLayoutParams()).topMargin = dp(24);
        list.addView(create);
    }

    private void askNewCycle(JsonObject data)
    {
        final EditText name = field("", "C");
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        new AlertDialog.Builder(this)
                .setTitle("Nom du nouveau cycle")
                .setView(padded(name))
                .setPositiveButton("Continuer", (d, w) -> {
                    try
                    {
                        editing = EngineSettings.newCycleKey(data, name.getText().toString());
                        editingNew = true;
                        draft = new ArrayList<String>();
                        reload();
                    }
                    catch (IllegalArgumentException e)
                    {
                        message("Cycle non créé", e.getMessage());
                    }
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void showCycleEditor(JsonObject data)
    {
        final String key = editing;
        setTitle((editingNew ? "Nouveau cycle " : "Cycle ") + key);
        if (draft.isEmpty())
        {
            list.addView(text("Aucun exercice pour l'instant."));
        }
        for (int i = 0; i < draft.size(); i++)
        {
            final int index = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = text((i + 1) + ". " + draft.get(i));
            row.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            row.addView(small("↑", "Monter " + draft.get(i), i > 0, v -> move(index, index - 1)));
            row.addView(small("↓", "Descendre " + draft.get(i), i < draft.size() - 1, v -> move(index, index + 1)));
            row.addView(small("✕", "Retirer " + draft.get(i), true, v -> {
                draft.remove(index);
                dirty = true;
                reload();
            }));
            list.addView(row);
        }
        List<String> noPr = EngineSettings.withoutPr(data, draft);
        if (!noPr.isEmpty())
        {
            StringBuilder s = new StringBuilder("Sans aucun PR, donc laissé de côté à la génération tant que tu n'as pas saisi "
                    + "un premier PR (menu de l'exercice > PR du moteur) :");
            for (String n : noPr)
            {
                s.append("\n• ").append(n);
            }
            TextView warn = text(s.toString());
            warn.setPadding(0, dp(12), 0, 0);
            list.addView(warn);
        }
        list.addView(button("Ajouter un exercice", v -> pickExercise(data)));
        list.addView(button("Enregistrer", v -> {
            try
            {
                commit(EngineSettings.setCycle(loaded.content, key, draft, now()), "reglage_cycle", this::closeEditor);
            }
            catch (IllegalArgumentException e)
            {
                message("Non enregistré", e.getMessage());
            }
        }));
        if (!editingNew)
        {
            list.addView(button("Supprimer ce cycle", v -> new AlertDialog.Builder(this)
                    .setTitle("Supprimer le cycle " + key + " ?")
                    .setMessage("Les exercices et leurs PR restent. Seule la liste du cycle part. Copie automatique avant.")
                    .setPositiveButton("Supprimer", (d, w) -> {
                        try
                        {
                            commit(EngineSettings.deleteCycle(loaded.content, key, now()), "reglage_cycle", this::closeEditor);
                        }
                        catch (IllegalArgumentException e)
                        {
                            message("Non supprimé", e.getMessage());
                        }
                    })
                    .setNegativeButton("Annuler", null)
                    .show()));
        }
    }

    private void move(int from, int to)
    {
        Collections.swap(draft, from, to);
        dirty = true;
        reload();
    }

    private void pickExercise(JsonObject data)
    {
        TreeSet<String> names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(EngineSettings.exerciseNames(data));
        DataStorage ds = MainActivity.dataStorage;
        if (ds != null)
        {
            for (Exercise e : ds.getKnownExercises())
            {
                JsonObject known = EngineSettings.findExercise(data, e.getName());
                names.add(known == null ? e.getName() : known.get("nom").getAsString());
            }
        }
        names.removeAll(new HashSet<String>(draft));
        final List<String> all = new ArrayList<String>(names);
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(8), pad, 0);
        EditText search = field("", "Rechercher");
        box.addView(search);
        final LinearLayout results = new LinearLayout(this);
        results.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(results);
        box.addView(scroll);
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Ajouter au cycle " + editing)
                .setView(box)
                .setNegativeButton("Annuler", null)
                .create();
        final Runnable fill = () -> {
            results.removeAllViews();
            String q = search.getText().toString().trim().toLowerCase();
            for (final String name : all)
            {
                if (!q.isEmpty() && !name.toLowerCase().contains(q))
                {
                    continue;
                }
                TextView t = text(name);
                t.setPadding(0, dp(12), 0, dp(12));
                t.setOnClickListener(v -> {
                    draft.add(name);
                    dirty = true;
                    dialog.dismiss();
                    reload();
                });
                results.addView(t);
            }
        };
        search.addTextChangedListener(after(fill));
        fill.run();
        dialog.show();
    }

    // ---------------------------------------------------------------- groupes

    private void showGroups(JsonObject data)
    {
        setTitle("Groupes de remplacement");
        Map<String, List<String>> groups = EngineSettings.groups(data);
        if (groups.isEmpty())
        {
            list.addView(text("Aucun groupe. « Remplacer par… » propose alors tous les exercices du moteur du même type."));
        }
        for (final Map.Entry<String, List<String>> g : groups.entrySet())
        {
            list.addView(heading(g.getKey() + " (" + g.getValue().size() + ")"));
            list.addView(text(bulleted(g.getValue())));
            list.addView(button("Modifier « " + g.getKey() + " »", v -> {
                editing = g.getKey();
                editingNew = false;
                draft = new ArrayList<String>(g.getValue());
                groupNameDraft = g.getKey();
                reload();
            }));
        }
        View create = button("Créer un groupe", v -> {
            editing = "";
            editingNew = true;
            draft = new ArrayList<String>();
            groupNameDraft = "";
            reload();
        });
        ((LinearLayout.LayoutParams) create.getLayoutParams()).topMargin = dp(24);
        list.addView(create);
    }

    private void showGroupEditor(JsonObject data)
    {
        final String oldName = editingNew ? null : editing;
        setTitle(editingNew ? "Nouveau groupe" : "Groupe");
        list.addView(label("Nom du groupe"));
        groupNameField = field(groupNameDraft, "Développés épaules");
        groupNameField.addTextChangedListener(after(() -> {
            String value = groupNameField.getText().toString();
            if (!value.equals(groupNameDraft))
            {
                groupNameDraft = value;
                dirty = true;
            }
        }));
        list.addView(groupNameField);
        list.addView(button("Enregistrer", v -> {
            try
            {
                commit(EngineSettings.setGroup(loaded.content, oldName, groupNameField.getText().toString(), draft, now()),
                        "reglage_groupe", this::closeEditor);
            }
            catch (IllegalArgumentException e)
            {
                message("Non enregistré", e.getMessage());
            }
        }));
        if (!editingNew)
        {
            list.addView(button("Supprimer ce groupe", v -> new AlertDialog.Builder(this)
                    .setTitle("Supprimer « " + oldName + " » ?")
                    .setMessage("Les exercices restent, ils ne seront plus dans aucun groupe. Copie automatique avant.")
                    .setPositiveButton("Supprimer", (d, w) -> {
                        try
                        {
                            commit(EngineSettings.setGroup(loaded.content, oldName, oldName, new ArrayList<String>(), now()),
                                    "reglage_groupe", this::closeEditor);
                        }
                        catch (IllegalArgumentException e)
                        {
                            message("Non supprimé", e.getMessage());
                        }
                    })
                    .setNegativeButton("Annuler", null)
                    .show()));
        }
        list.addView(label("Exercices du groupe"));
        List<String> names = EngineSettings.exerciseNames(data);
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        for (final String name : names)
        {
            CheckBox box = new CheckBox(this);
            String current = null;
            JsonElement g = EngineSettings.findExercise(data, name).get("groupe_remplacement");
            if (g != null && !g.isJsonNull() && !g.getAsString().equals(oldName))
            {
                current = g.getAsString();
            }
            box.setText(current == null ? name : name + "\n(dans « " + current + " »)");
            box.setChecked(draft.contains(name));
            box.setPadding(0, dp(6), 0, dp(6));
            box.setOnCheckedChangeListener((b, checked) -> {
                draft.remove(name);
                if (checked)
                {
                    draft.add(name);
                }
                dirty = true;
            });
            list.addView(box);
        }
    }

    // ---------------------------------------------------------------- disques

    private void showPlates(JsonObject data)
    {
        setTitle("Disques");
        if (draft == null)
        {
            draft = new ArrayList<String>();
            for (Double p : EngineSettings.plates(data))
            {
                draft.add(Double.toString(p));
            }
        }
        list.addView(text("Un disque par ligne, pour UN côté de la barre. Deux disques de 2,5 kg par côté = deux lignes."));
        if (draft.isEmpty())
        {
            TextView none = text("Aucun disque : les plans n'indiqueront plus le chargement de la barre.");
            none.setPadding(0, dp(12), 0, 0);
            list.addView(none);
        }
        for (int i = 0; i < draft.size(); i++)
        {
            final int index = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            String shown = EngineSettings.kg(Double.parseDouble(draft.get(i)));
            row.addView(text(shown), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            row.addView(small("✕", "Retirer " + shown, true, v -> {
                draft.remove(index);
                dirty = true;
                reload();
            }));
            list.addView(row);
        }
        list.addView(button("Ajouter un disque", v -> {
            final EditText weight = decimalField("", "kg");
            new AlertDialog.Builder(this)
                    .setTitle("Poids du disque (kg)")
                    .setView(padded(weight))
                    .setPositiveButton("Ajouter", (d, w) -> {
                        try
                        {
                            Double p = EngineSettings.parseKg(weight.getText().toString(), "Disque");
                            EngineSettings.checkPlate(p);
                            draft.add(Double.toString(p));
                            Collections.sort(draft, Comparator.comparingDouble(Double::parseDouble).reversed());
                            dirty = true;
                            reload();
                        }
                        catch (IllegalArgumentException e)
                        {
                            message("Disque non ajouté", e.getMessage());
                        }
                    })
                    .setNegativeButton("Annuler", null)
                    .show();
        }));
        list.addView(button("Enregistrer", v -> {
            List<Double> plates = new ArrayList<Double>();
            for (String p : draft)
            {
                plates.add(Double.valueOf(p));
            }
            try
            {
                commit(EngineSettings.setPlates(loaded.content, plates, now()), "reglage_disques", this::closeEditor);
            }
            catch (IllegalArgumentException e)
            {
                message("Non enregistré", e.getMessage());
            }
        }));
    }

    // ---------------------------------------------------------------- reglages d'un exercice

    private void showExercise(JsonObject data)
    {
        setTitle("Réglages moteur");
        final JsonObject ex = EngineSettings.findExercise(data, exerciseName);
        boolean hasPr = ex != null && ex.getAsJsonArray("pr").size() > 0;
        list.addView(heading(exerciseName));
        if (ex == null)
        {
            list.addView(text("Cet exercice n'est pas encore dans le moteur. Enregistrer l'y ajoute, avec un tableau de PR vide."));
        }

        final SwitchCompat hold = new SwitchCompat(this);
        hold.setText("Mesuré en secondes (exercice tenu)");
        hold.setChecked(ex != null && ex.get("is_hold").getAsBoolean());
        hold.setEnabled(!hasPr);
        hold.setPadding(0, dp(16), 0, dp(4));
        list.addView(hold);
        if (hasPr)
        {
            list.addView(hint("Verrouillé : l'exercice a déjà des PR."));
        }

        list.addView(label("Fenêtre e1RM (reps)"));
        final EditText window = field(value(ex, "e1rm_fenetre_reps"), "par défaut");
        window.setInputType(InputType.TYPE_CLASS_NUMBER);
        list.addView(window);
        list.addView(hint("Le 1RM estimé ne se calcule que sur les PR de ce nombre de reps ou moins. Vide : règle par défaut."));

        list.addView(label("Charge mini (kg)"));
        final EditText min = decimalField(kgValue(ex, "charge_min_kg"), "aucune");
        list.addView(min);
        list.addView(hint("Aucune série ne sera proposée en dessous (machine qui ne descend pas plus bas)."));

        list.addView(label("Groupe de remplacement"));
        final EditText group = field(value(ex, "groupe_remplacement"), "aucun");
        list.addView(group);
        list.addView(hint("« Remplacer par… » ne propose que les exercices du même groupe."));
        final List<String> groups = new ArrayList<String>(EngineSettings.groups(data).keySet());
        if (!groups.isEmpty())
        {
            list.addView(button("Choisir un groupe existant", v -> new AlertDialog.Builder(this)
                    .setTitle("Groupe")
                    .setItems(groups.toArray(new String[0]), (d, which) -> group.setText(groups.get(which)))
                    .setNegativeButton("Annuler", null)
                    .show()));
        }

        list.addView(label("Poids de la barre (kg)"));
        final EditText bar = decimalField(kgValue(ex, "barre_base_kg"), "pas une barre");
        list.addView(bar);
        list.addView(hint("Rempli : le plan indique les disques à mettre de chaque côté. L'assistance se règle dans Edit Exercise."));

        TextWatcher mark = after(() -> dirty = true);
        window.addTextChangedListener(mark);
        min.addTextChangedListener(mark);
        group.addTextChangedListener(mark);
        bar.addTextChangedListener(mark);
        hold.setOnCheckedChangeListener((b, c) -> dirty = true);

        list.addView(button("Enregistrer", v -> {
            try
            {
                EngineSettings.Form form = new EngineSettings.Form(hold.isChecked(),
                        EngineSettings.parseInt(window.getText().toString(), "Fenêtre e1RM"),
                        EngineSettings.parseKg(min.getText().toString(), "Charge mini"),
                        group.getText().toString(),
                        EngineSettings.parseKg(bar.getText().toString(), "Barre"));
                commit(EngineSettings.setExercise(loaded.content, exerciseName, form, now()), "reglage_exercice", () -> dirty = false);
            }
            catch (IllegalArgumentException e)
            {
                message("Non enregistré", e.getMessage());
            }
        }));
    }

    private static String value(JsonObject ex, String field)
    {
        if (ex == null || ex.get(field) == null || ex.get(field).isJsonNull())
        {
            return "";
        }
        return ex.get(field).getAsString();
    }

    private static String kgValue(JsonObject ex, String field)
    {
        if (ex == null || ex.get(field) == null || ex.get(field).isJsonNull())
        {
            return "";
        }
        return EngineSettings.kg(ex.get(field).getAsDouble()).replace(" kg", "");
    }

    // ---------------------------------------------------------------- PR d'un exercice

    private void showPr(JsonObject data)
    {
        setTitle("PR du moteur");
        final JsonObject ex = EngineSettings.findExercise(data, exerciseName);
        list.addView(heading(exerciseName));
        if (ex == null)
        {
            list.addView(text("Cet exercice n'est pas encore dans le moteur. Enregistre d'abord ses réglages (reps ou secondes), "
                    + "puis reviens saisir son premier PR."));
            list.addView(button("Réglages moteur", v -> {
                startActivity(intent(this, EXERCISE, exerciseName));
                finish();
            }));
            return;
        }
        final String nom = ex.get("nom").getAsString();
        final boolean hold = ex.get("is_hold").getAsBoolean();
        list.addView(button("Ajouter un PR", v -> askPr(nom, hold, null, null)));
        JsonArray rows = ex.getAsJsonArray("pr");
        if (rows.size() == 0)
        {
            list.addView(text("Aucun PR pour l'instant."));
        }
        else
        {
            list.addView(hint("Touche une ligne pour la corriger."));
        }
        for (JsonElement element : rows)
        {
            JsonArray row = element.getAsJsonArray();
            final int rm = row.get(0).getAsInt();
            final double kg = row.get(1).getAsDouble();
            TextView t = text(EnginePrEntry.rmLabel(rm, hold) + "     " + EngineSettings.kg(kg));
            t.setPadding(0, dp(14), 0, dp(14));
            t.setOnClickListener(v -> askPr(nom, hold, rm, kg));
            list.addView(t);
        }
    }

    private void askPr(final String nom, final boolean hold, final Integer rm, final Double current)
    {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(8), pad, 0);
        final EditText rmField = field("", hold ? "30" : "5");
        rmField.setInputType(InputType.TYPE_CLASS_NUMBER);
        if (rm == null)
        {
            box.addView(label(hold ? "Secondes" : "Reps"));
            box.addView(rmField);
        }
        box.addView(label("Charge (kg)"));
        final EditText weight = decimalField(current == null ? "" : EngineSettings.kg(current).replace(" kg", ""), "kg");
        box.addView(weight);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(rm == null ? "Ajouter un PR" : EnginePrEntry.rmLabel(rm, hold))
                .setView(box)
                .setPositiveButton("Continuer", (d, w) -> {
                    try
                    {
                        Integer target = rm != null ? rm : EngineSettings.parseInt(rmField.getText().toString(), hold ? "Secondes" : "Reps");
                        Double kg = EngineSettings.parseKg(weight.getText().toString(), "Charge");
                        if (target == null || kg == null)
                        {
                            throw new IllegalArgumentException(target == null ? "Indique le nombre de " + (hold ? "secondes." : "reps.") : "Indique la charge.");
                        }
                        preparePr(nom, hold, target, kg);
                    }
                    catch (IllegalArgumentException e)
                    {
                        message("Non enregistré", e.getMessage());
                    }
                })
                .setNegativeButton("Annuler", null);
        if (rm != null)
        {
            builder.setNeutralButton("Vider", (d, w) -> preparePr(nom, hold, rm, null));
        }
        builder.show();
    }

    // Demande au moteur ce que la saisie changerait, puis l'affiche avant d'ecrire.
    private void preparePr(final String nom, final boolean hold, final int rm, final Double kg)
    {
        final DataStorage ds = MainActivity.dataStorage;
        if (ds == null || ds.hasLoadProblem())
        {
            message("Non enregistré", "Les données de l'app sont illisibles.");
            return;
        }
        if (busy)
        {
            return;
        }
        busy = true;
        final EngineStorage.Loaded input = loaded;
        final String timestamp = now();
        final String export = ds.buildCoachingExportJson(timestamp);
        new Thread(() -> {
            EnginePrEntry result = null;
            String error = null;
            try
            {
                result = PythonEngine.savePr(getApplicationContext(), input.content, export, nom, rm, kg, timestamp);
            }
            catch (Exception e)
            {
                Log.e(TAG, "Saisie refusee ou impossible", e);
                error = String.valueOf(e.getMessage()).replaceFirst("^ValueError: ", "");
            }
            final EnginePrEntry done = result;
            final String failure = error;
            runOnUiThread(() -> {
                busy = false;
                if (isFinishing())
                {
                    return;
                }
                if (done == null)
                {
                    message("Non enregistré", failure + "\n\nRien n'a été modifié.");
                    return;
                }
                AlertDialog dialog = new AlertDialog.Builder(this)
                        .setTitle(kg == null ? "Vider ce PR ?" : "Enregistrer ce PR ?")
                        .setMessage(done.confirmationText(hold))
                        .setPositiveButton(kg == null ? "Vider" : "Enregistrer", (d, w) -> {
                            try
                            {
                                commit(done.apply(input.content), "saisie_pr", null);
                            }
                            catch (IllegalArgumentException e)
                            {
                                message("Non enregistré", e.getMessage());
                            }
                        })
                        .setNegativeButton("Annuler", null)
                        .show();
                Button ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                if (ok != null)
                {
                    ok.setFilterTouchesWhenObscured(true);
                }
            });
        }, AppNames.FILE_PREFIX + "-saisie-pr").start();
    }

    // ---------------------------------------------------------------- ecriture

    private void commit(final EngineContent next, final String reason, final Runnable onSaved)
    {
        final DataStorage ds = MainActivity.dataStorage;
        if (ds == null || ds.hasLoadProblem())
        {
            message("Non enregistré", "Les données de l'app sont illisibles.");
            return;
        }
        if (busy)
        {
            return;
        }
        if (!BackupManager.snapshot(this, ds, "avant_" + reason))
        {
            message("Non enregistré", "La copie automatique avant écriture est impossible. Rien n'a été écrit.");
            return;
        }
        busy = true;
        final EngineStorage.Loaded input = loaded;
        final Context appContext = getApplicationContext();
        new Thread(() -> {
            String error = null;
            try
            {
                EngineStorage.Loaded current = EngineRepository.get(appContext);
                if (current.status != EngineStorage.Status.OK || !current.content.sameTexts(input.content))
                {
                    error = "Les données du moteur ont changé entre-temps. Rien n'a été écrit : recommence.";
                }
                else
                {
                    EngineRepository.rewrite(appContext, next, current.state);
                }
            }
            catch (Exception e)
            {
                Log.e(TAG, "Ecriture impossible", e);
                CrashLog.record(reason, e);
                error = "Écriture impossible : " + e.getMessage() + "\n\nSi une partie a été écrite, la copie automatique « avant_"
                        + reason + " » permet de revenir en arrière.";
            }
            final String failure = error;
            runOnUiThread(() -> {
                busy = false;
                String text = failure;
                if (failure == null)
                {
                    text = "Écrit et relu sur le téléphone.\n" + BackupManager.snapshotAfter(appContext, ds, "apres_" + reason);
                }
                if (isFinishing())
                {
                    return;
                }
                if (failure == null && onSaved != null)
                {
                    onSaved.run();
                }
                reload();
                message(failure == null ? "Enregistré" : "Non enregistré", text);
            });
        }, AppNames.FILE_PREFIX + "-reglage-moteur").start();
    }

    private static String now()
    {
        return EngineEndOfSession.timestamp(new Date());
    }

    // ---------------------------------------------------------------- vues

    private static String numbered(List<String> names)
    {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < names.size(); i++)
        {
            s.append(i == 0 ? "" : "\n").append(i + 1).append(". ").append(names.get(i));
        }
        return s.toString();
    }

    private static String bulleted(List<String> names)
    {
        StringBuilder s = new StringBuilder();
        for (String n : names)
        {
            s.append(s.length() == 0 ? "" : "\n").append("• ").append(n);
        }
        return s.toString();
    }

    private TextView text(String value)
    {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        return t;
    }

    private TextView heading(String value)
    {
        TextView t = text(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        t.setPadding(0, dp(12), 0, dp(6));
        return t;
    }

    private TextView label(String value)
    {
        TextView t = text(value);
        t.setPadding(0, dp(16), 0, 0);
        return t;
    }

    private TextView hint(String value)
    {
        TextView t = text(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setAlpha(0.7f);
        t.setPadding(0, dp(2), 0, dp(4));
        return t;
    }

    private EditText field(String value, String placeholder)
    {
        EditText e = new EditText(this);
        e.setText(value);
        e.setHint(placeholder);
        e.setSingleLine(true);
        return e;
    }

    private EditText decimalField(String value, String placeholder)
    {
        EditText e = field(value, placeholder);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        e.setKeyListener(DigitsKeyListener.getInstance("0123456789,."));
        return e;
    }

    private View padded(View child)
    {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(8), pad, 0);
        box.addView(child, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return box;
    }

    private Button button(String label, View.OnClickListener action)
    {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(action);
        b.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private Button small(String label, String description, boolean enabled, View.OnClickListener action)
    {
        Button b = new Button(this);
        b.setText(label);
        b.setContentDescription(description);
        b.setEnabled(enabled);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setOnClickListener(action);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        b.setPadding(0, 0, 0, 0);
        return b;
    }

    private static TextWatcher after(final Runnable action)
    {
        return new TextWatcher()
        {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s)
            {
                action.run();
            }
        };
    }

    private void message(String title, String text)
    {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("OK", null).show();
    }

    private int dp(int value)
    {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item)
    {
        if (item.getItemId() == android.R.id.home)
        {
            leave();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}

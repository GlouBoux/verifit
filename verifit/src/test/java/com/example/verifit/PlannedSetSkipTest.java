package com.example.verifit;

import static com.example.verifit.TestData.*;
import static org.junit.Assert.*;

import com.example.verifit.model.ImportedSet;
import com.example.verifit.model.WorkoutDay;
import com.example.verifit.model.WorkoutSet;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.Test;

/**
 * Serie prevue sautee (lot M6a.4, 17/12/2026) : PlannedSetSkip, et ce que le saut change pour
 * Next PR, le remplacement et l'annulation. Plan de la fixture next_pr_synthetique.json (Squat
 * 2 echauffements + 3 series de travail, puis Row).
 */
public class PlannedSetSkipTest
{
    private static final String DATE = "2026-12-17";
    private static final String PLAN_FILE = "Seance_Force_CycleA_2026-12-17_17-00-00.json";
    private static final String SQUAT = "Squat";

    private static String planText() throws IOException
    {
        JsonObject f = JsonParser.parseString(EnginePrHistoryTest.resource("moteur/next_pr_synthetique.json")).getAsJsonObject();
        return f.get("plan").getAsString();
    }

    private static WorkoutDay session() throws IOException
    {
        List<WorkoutSet> sets = new ArrayList<WorkoutSet>();
        for (JsonElement e : JsonParser.parseString(planText()).getAsJsonObject().getAsJsonArray("exercises"))
        {
            JsonObject ex = e.getAsJsonObject();
            for (JsonElement s : ex.getAsJsonArray("sets"))
            {
                JsonObject o = s.getAsJsonObject();
                sets.add(DataStorage.plannedSet(DATE, ex.get("name").getAsString(), "Legs", new ImportedSet(
                        o.get("weight").getAsDouble(), o.get("reps").getAsDouble(), o.get("comment").getAsString())));
            }
        }
        return day(sets.toArray(new WorkoutSet[0]));
    }

    private static EngineContent content() throws IOException
    {
        Map<String, String> files = EngineTestData.files();
        JsonObject plan = new JsonObject();
        plan.addProperty("fichier", PLAN_FILE);
        plan.addProperty("contenu", planText());
        JsonArray list = new JsonArray();
        list.add(plan);
        JsonObject plans = new JsonObject();
        plans.addProperty("version", 1);
        plans.add("plans", list);
        files.put(EngineContent.PLANS, new Gson().toJson(plans) + "\n");
        return EngineContent.of(files);
    }

    private static JsonArray squatSets(String plan)
    {
        return JsonParser.parseString(plan).getAsJsonObject().getAsJsonArray("exercises").get(0).getAsJsonObject().getAsJsonArray("sets");
    }

    @Test
    public void raisons_identiquesAuMoteur()
    {
        // Memes valeurs que SKIP_REASONS de moteur/fin_de_seance.py (test_series_sautees.py).
        assertEquals(Arrays.asList("fatigue", "pas_le_jour", "douleur", "objectif_depasse"), PlannedSetSkip.REASONS);
        assertEquals("Objectif déjà dépassé", PlannedSetSkip.label("objectif_depasse"));
    }

    @Test
    public void candidats_seriesDeTravailNonCochees() throws IOException
    {
        WorkoutDay d = session();
        List<WorkoutSet> c = PlannedSetSkip.candidates(d.getSets(), SQUAT);
        assertEquals("échauffements exclus", 3, c.size());
        c.get(0).setSkipReason("fatigue");
        assertEquals("sautée toujours proposée (pour la reprendre)", 3, PlannedSetSkip.candidates(d.getSets(), SQUAT).size());
        assertEquals("100.5 kg × 6 (sautée : Fatigue)", PlannedSetSkip.candidateLabel(c.get(0)));
        assertEquals("plus proposée par Next PR", 2, NextPr.candidates(d.getSets(), SQUAT).size());
    }

    @Test
    public void plan_raisonPoseePuisRetireeSurLaSerieDeMemeRang() throws IOException
    {
        WorkoutDay d = session();
        WorkoutSet s2 = PlannedSetSkip.candidates(d.getSets(), SQUAT).get(1);
        EngineContent after = PlannedSetSkip.apply(content(), PLAN_FILE, d.getSets(), s2, "douleur");
        String plan = NextPr.planContent(after.text(EngineContent.PLANS), PLAN_FILE);
        JsonArray sets = squatSets(plan);
        assertEquals("douleur", sets.get(3).getAsJsonObject().get("sautee").getAsString());
        for (int i : new int[] {0, 1, 2, 4})
        {
            assertFalse(sets.get(i).getAsJsonObject().has("sautee"));
        }
        assertEquals(content().text(EngineContent.DATA), after.text(EngineContent.DATA));

        String back = PlannedSetSkip.planText(plan, d.getSets(), s2, null);
        assertFalse(squatSets(back).get(3).getAsJsonObject().has("sautee"));
    }

    @Test
    public void plan_seriesDUnPlanPrecedentDevantLesSeriesDuPlan_rangDecale() throws IOException
    {
        // Essai du 17/12/2026 : seance annulee apres une serie cochee, puis nouvelle seance
        // generee le meme jour. La serie cochee de l'ancien plan reste devant dans le carnet.
        WorkoutDay d = session();
        WorkoutSet old = DataStorage.plannedSet(DATE, SQUAT, "Legs", new ImportedSet(120.0, 3.0, "S1"));
        old.setCompleted(true);
        List<WorkoutSet> sets = new ArrayList<WorkoutSet>();
        sets.add(old);
        sets.addAll(d.getSets());
        WorkoutSet s2 = PlannedSetSkip.candidates(sets, SQUAT).get(1);
        JsonArray planSets = squatSets(PlannedSetSkip.planText(planText(), sets, s2, "fatigue"));
        assertEquals("fatigue", planSets.get(3).getAsJsonObject().get("sautee").getAsString());
        for (int i : new int[] {0, 1, 2, 4})
        {
            assertFalse(planSets.get(i).getAsJsonObject().has("sautee"));
        }
        try
        {
            PlannedSetSkip.planText(planText(), sets, old, "fatigue");
            fail("série de l'ancien plan");
        }
        catch (IllegalArgumentException expected)
        {
            assertTrue(expected.getMessage().contains("plan précédent"));
        }
    }

    @Test
    public void plan_quiNeCorrespondPlus_refuse() throws IOException
    {
        WorkoutDay d = session();
        WorkoutSet s1 = PlannedSetSkip.candidates(d.getSets(), SQUAT).get(0);
        s1.setPlannedWeight(99.0);
        try
        {
            PlannedSetSkip.planText(planText(), d.getSets(), s1, "fatigue");
            fail("valeurs prévues différentes");
        }
        catch (IllegalArgumentException expected)
        {
            assertTrue(expected.getMessage().contains("ne correspondent plus"));
        }
        try
        {
            PlannedSetSkip.planText(planText(), d.getSets(), PlannedSetSkip.candidates(d.getSets(), SQUAT).get(1), "inconnue");
            fail("raison hors liste");
        }
        catch (IllegalArgumentException expected)
        {
        }
    }

    @Test
    public void serieCocheeOuSautee_isSkipped()
    {
        WorkoutSet s = new WorkoutSet(DATE, SQUAT, "Legs", 5.0, 100.0);
        assertFalse(s.isSkipped());
        s.setSkipReason("fatigue");
        assertTrue(s.isSkipped());
        s.setCompleted(true);
        assertFalse("cochée après coup : faite", s.isSkipped());
        s.setSkipReason("  ");
        assertNull(s.getSkipReason());
    }

    @Test
    public void nextPrEtRemplacement_gardentLaSerieSautee_annulationLaRetire() throws IOException
    {
        WorkoutDay d = session();
        WorkoutSet s1 = PlannedSetSkip.candidates(d.getSets(), SQUAT).get(0);
        s1.setSkipReason("fatigue");
        List<ImportedSet> fresh = Arrays.asList(new ImportedSet(70.0, 3.0, NextPr.WARMUP), new ImportedSet(85.0, 2.0, NextPr.WARMUP),
                new ImportedSet(104.0, 5.0, "S1"), new ImportedSet(95.0, 7.0, "S2"), new ImportedSet(86.0, 9.0, "S3"));
        PlannedSetReplacement.Result nextPr = PlannedSetReplacement.compute(d.getSets(), SQUAT, null, fresh);
        assertEquals(1, nextPr.kept);
        assertFalse(nextPr.removed.contains(s1));

        PlannedSetReplacement.Result sub = PlannedSetReplacement.compute(d.getSets(), SQUAT, "Hack Squat", fresh);
        assertEquals(1, sub.kept);
        assertFalse(sub.removed.contains(s1));

        PlannedSetReplacement.Result cancel = PlannedSetReplacement.compute(d.getSets(), SQUAT, null, new ArrayList<ImportedSet>());
        assertTrue(cancel.removed.contains(s1));
        assertEquals(0, cancel.kept);
    }

    @Test
    public void affichage_bilanEtSuivi()
    {
        JsonObject row = JsonParser.parseString("{\"serie\": \"S2\", \"statut\": \"sautee\", \"sautee\": \"pas_le_jour\", "
                + "\"charge_prevue\": 44.0, \"rm\": 4, \"unite\": \"reps\", \"tentative_reps\": null}").getAsJsonObject();
        assertEquals("S2 \u21b7 44 kg × 4, sautée (Pas le jour)", EngineEndOfSessionView.rowLine(row));
    }
}

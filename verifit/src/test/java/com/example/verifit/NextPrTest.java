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
import java.util.List;
import java.util.Map;

import org.junit.Test;

/**
 * « Proposer un autre RM » (lot M6a.1, 17/12/2026) : NextPr, sur la sortie reelle de
 * moteur_app.next_pr (fixture next_pr_synthetique.json, regeneree par
 * python scripts/test_next_pr_app.py --fixture-app dans le depot Coaching).
 */
public class NextPrTest
{
    private static final String DATE = "2026-12-17";
    private static final String PLAN_FILE = "Seance_Force_CycleA_2026-12-17_17-00-00.json";
    private static final String SQUAT = "Squat";
    private static final String ROW = "Row";

    private static JsonObject fixture() throws IOException
    {
        return JsonParser.parseString(EnginePrHistoryTest.resource("moteur/next_pr_synthetique.json")).getAsJsonObject();
    }

    private static String planText() throws IOException
    {
        return fixture().get("plan").getAsString();
    }

    private static NextPr.Result result() throws IOException
    {
        return NextPr.parse(fixture().get("sortie").toString());
    }

    // Seance du jour importee depuis le plan ; les n premieres series de chaque exercice cochees.
    private static WorkoutDay session(int checkedSquat) throws IOException
    {
        List<WorkoutSet> sets = new ArrayList<WorkoutSet>();
        for (JsonElement e : JsonParser.parseString(planText()).getAsJsonObject().getAsJsonArray("exercises"))
        {
            JsonObject ex = e.getAsJsonObject();
            String name = ex.get("name").getAsString();
            int i = 0;
            for (JsonElement s : ex.getAsJsonArray("sets"))
            {
                JsonObject o = s.getAsJsonObject();
                WorkoutSet w = DataStorage.plannedSet(DATE, name, "Legs", new ImportedSet(o.get("weight").getAsDouble(),
                        o.get("reps").getAsDouble(), o.get("comment").getAsString()));
                w.setCompleted(name.equals(SQUAT) && i < checkedSquat);
                sets.add(w);
                i++;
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
        files.put(EngineContent.NEXT_PR, "{\"timestamp\": \"2026-12-01T10:00:00\"}\n");
        return EngineContent.of(files);
    }

    @Test
    public void lecture_sortieDuMoteur() throws IOException
    {
        NextPr.Result r = result();
        assertEquals(SQUAT, r.exercise);
        assertEquals("A", r.cycle);
        assertEquals("Force", r.type);
        assertEquals(fixture().get("rm_rejete").getAsInt(), (int) r.excluded.get(0));
        assertEquals(5, r.newSets.size());
        assertEquals(NextPr.WARMUP, r.newSets.get(0).getComment());
        assertEquals(103.5, r.newSets.get(2).getWeight(), 0);
        assertEquals(5.0, r.newSets.get(2).getReps(), 0);
        assertTrue(r.journalLine.endsWith("}\n"));
        assertTrue(r.journalLine.contains("\"reason\": \"hors de portée\""));
        assertTrue(r.warnings.isEmpty());
    }

    @Test
    public void lecture_sansBloc_rienAEcrire()
    {
        NextPr.Result r = NextPr.parse("{\"exercice\": \"Squat\", \"cycle\": \"A\", \"type_seance\": \"Force\", "
                + "\"rm_exclus\": [5, 6], \"bloc\": null, \"avertissements\": [\"Squat : aucun RM\"], \"journal\": null, \"calcul_ms\": 1.0}");
        assertNull(r.block);
        assertNull(r.journalLine);
        assertTrue(r.newSets.isEmpty());
        assertEquals(1, r.warnings.size());
        try
        {
            NextPr.apply(EngineTestData.content(), PLAN_FILE, null, r);
            fail("rien à appliquer");
        }
        catch (IllegalArgumentException expected)
        {
        }
    }

    @Test
    public void candidats_seriesDeTravailNonCochees() throws IOException
    {
        List<NextPr.Candidate> c = NextPr.candidates(session(0).getSets(), SQUAT);
        assertEquals("échauffements exclus", 3, c.size());
        assertEquals(6, c.get(0).rm);
        assertEquals("100.5 kg × 6", c.get(0).label());
        assertEquals("S1 cochée : plus proposée", 2, NextPr.candidates(session(3).getSets(), SQUAT).size());
        assertEquals(2, NextPr.candidates(session(0).getSets(), ROW).size());
    }

    @Test
    public void candidat_modifie_signale() throws IOException
    {
        WorkoutDay d = session(0);
        NextPr.candidates(d.getSets(), SQUAT).get(0).set.setWeight(95.0);
        assertEquals("100.5 kg × 6 (modifiée)", NextPr.candidates(d.getSets(), SQUAT).get(0).label());
    }

    @Test
    public void application_carnetEtDonneesDuMoteur() throws IOException
    {
        WorkoutDay d = session(2); // echauffements faits
        DataStorage ds = storage(new String[][] { {SQUAT, "Legs"}, {ROW, "Back"} }, d);
        NextPr.Result res = result();
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), SQUAT, null, res.newSets);
        assertEquals(2, r.kept);
        assertEquals(3, r.removed.size());

        String text = NextPr.describe(r, res);
        assertTrue(text, text.contains("RM exclus aujourd'hui : 6"));
        assertTrue(text, text.contains("100.5 kg × 6"));
        assertTrue(text, text.contains("103.5 kg × 5"));
        assertTrue(text, text.contains("2 série(s) déjà cochée(s)"));
        assertFalse(text, text.contains("modifiée"));

        EngineContent before = content();
        EngineContent after = NextPr.apply(before, PLAN_FILE, r, res);
        assertEquals(before.text(EngineContent.NEXT_PR) + res.journalLine, after.text(EngineContent.NEXT_PR));
        assertEquals(before.text(EngineContent.DATA), after.text(EngineContent.DATA));
        JsonObject plan = JsonParser.parseString(NextPr.planContent(after.text(EngineContent.PLANS), PLAN_FILE)).getAsJsonObject();
        JsonArray squat = plan.getAsJsonArray("exercises").get(0).getAsJsonObject().getAsJsonArray("sets");
        assertEquals(5, squat.size());
        assertEquals("échauffement coché gardé", 70.5, squat.get(0).getAsJsonObject().get("weight").getAsDouble(), 0);
        assertEquals(103.5, squat.get(2).getAsJsonObject().get("weight").getAsDouble(), 0);
        assertEquals(9, squat.get(4).getAsJsonObject().get("reps").getAsInt());
        JsonObject oldPlan = JsonParser.parseString(planText()).getAsJsonObject();
        assertEquals("Row inchangé", oldPlan.getAsJsonArray("exercises").get(1), plan.getAsJsonArray("exercises").get(1));

        ds.applyPlannedSetReplacement(DATE, r, null);
        List<String> squatSets = new ArrayList<String>();
        for (WorkoutSet s : ds.getWorkoutDays().get(ds.getDayPosition(DATE)).getSets())
        {
            if (s.getExerciseName().equals(SQUAT))
            {
                squatSets.add(s.getPlannedWeight() + "x" + s.getPlannedReps().intValue() + (s.isCompleted() ? " fait" : ""));
            }
        }
        assertEquals("[70.5x3 fait, 85.5x2 fait, 103.5x5, 93.5x7, 85.5x9]", squatSets.toString());
    }

    @Test
    public void application_serieModifieeRemplaceeEtSignalee() throws IOException
    {
        WorkoutDay d = session(0);
        d.getSets().get(2).setWeight(95.0); // S1 tapee mais pas cochee
        NextPr.Result res = result();
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), SQUAT, null, res.newSets);
        String text = NextPr.describe(r, res);
        assertTrue(text, text.contains("(modifiée : 95 kg × 6)"));
        assertTrue(text, text.contains("une série non cochée que tu avais modifiée sera remplacée"));
    }

    @Test
    public void planAbsent_refuse() throws IOException
    {
        NextPr.Result res = result();
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(session(0).getSets(), SQUAT, null, res.newSets);
        try
        {
            NextPr.apply(content(), "Seance_Force_CycleA_2026-12-01_10-00-00.json", r, res);
            fail("plan absent");
        }
        catch (IllegalArgumentException expected)
        {
        }
        assertNull(NextPr.planContent(content().text(EngineContent.PLANS), "absent.json"));
    }
}

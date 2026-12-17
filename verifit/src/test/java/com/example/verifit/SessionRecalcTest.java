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
 * « Recalculer avec les séries faites » (lot M6a.5, 17/12/2026) : SessionRecalc, sur la sortie
 * reelle de moteur_app.recalculer (fixture recalcul_synthetique.json, regeneree par
 * python scripts/test_recalcul_app.py --fixture-app dans le depot Coaching). Seance : Squat,
 * echauffements faits, S1 prevue 100,5 × 6 faite a 10 reps.
 */
public class SessionRecalcTest
{
    private static final String DATE = "2026-12-17";
    private static final String PLAN_FILE = "Seance_Force_CycleA_2026-12-17_17-00-00.json";
    private static final String SQUAT = "Squat";

    private static JsonObject fixture() throws IOException
    {
        return JsonParser.parseString(EnginePrHistoryTest.resource("moteur/recalcul_synthetique.json")).getAsJsonObject();
    }

    private static String planText() throws IOException
    {
        return fixture().get("plan").getAsString();
    }

    private static SessionRecalc.Result result() throws IOException
    {
        return SessionRecalc.parse(fixture().get("sortie").toString());
    }

    // Echauffements et S1 du Squat coches, S1 faite a 10 reps.
    private static WorkoutDay session() throws IOException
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
                if (name.equals(SQUAT) && i < 3)
                {
                    w.setCompleted(true);
                    if (i == 2)
                    {
                        w.setReps(10.0);
                    }
                }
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
        return EngineContent.of(files);
    }

    @Test
    public void seriesFaites_envoyeesAuMoteur() throws IOException
    {
        List<double[]> done = SessionRecalc.doneSets(session().getSets(), SQUAT);
        assertEquals(3, done.size());
        assertEquals(10.0, done.get(2)[0], 0);
        assertEquals(fixture().get("series").toString(), SessionRecalc.doneSetsJson(done).replace(".0", ""));
        assertTrue(SessionRecalc.hasOpenPlannedSet(session().getSets(), SQUAT));
    }

    @Test
    public void lecture_sortieDuMoteur() throws IOException
    {
        SessionRecalc.Result r = result();
        assertEquals(SQUAT, r.exercise);
        assertEquals(1, r.records.size());
        assertEquals(10, r.records.get(0).rm);
        assertEquals(100.5, r.records.get(0).weight, 0);
        assertEquals(78.0, r.records.get(0).previous, 0);
        assertEquals(4, r.newSets.size());
        assertEquals(120.0, r.newSets.get(2).getWeight(), 0);
        assertEquals(105.0, r.newSets.get(3).getWeight(), 0);
        assertEquals("2026-12-17T18:30:00", r.trace.get("timestamp").getAsString());
    }

    @Test
    public void application_fusionParPositionEtTrace() throws IOException
    {
        WorkoutDay d = session();
        DataStorage ds = storage(new String[][] { {SQUAT, "Legs"}, {"Row", "Back"} }, d);
        SessionRecalc.Result res = result();
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), SQUAT, null, res.newSets);
        assertEquals("échauffements et S1 faits gardés", 3, r.kept);
        assertEquals(2, r.removed.size());
        assertEquals("S2 remplacée par la nouvelle S2, S3 retirée", 1, r.added.size());

        String text = SessionRecalc.describe(r, res);
        assertTrue(text, text.contains("100.5 kg × 10 (avant : 78 kg)"));
        assertTrue(text, text.contains("105 kg × 7"));
        assertTrue(text, text.contains("3 série(s) cochée(s) ou sautée(s) gardée(s)"));

        EngineContent after = SessionRecalc.apply(content(), PLAN_FILE, r, res);
        JsonObject squat = JsonParser.parseString(NextPr.planContent(after.text(EngineContent.PLANS), PLAN_FILE))
                .getAsJsonObject().getAsJsonArray("exercises").get(0).getAsJsonObject();
        JsonArray sets = squat.getAsJsonArray("sets");
        assertEquals(4, sets.size());
        assertEquals("S1 faite gardée", 100.5, sets.get(2).getAsJsonObject().get("weight").getAsDouble(), 0);
        assertEquals(105.0, sets.get(3).getAsJsonObject().get("weight").getAsDouble(), 0);
        JsonArray traces = squat.getAsJsonArray(SessionRecalc.TRACE_FIELD);
        assertEquals(1, traces.size());
        assertEquals(res.trace, traces.get(0));

        // Un second recalcul ajoute une trace.
        EngineContent twice = SessionRecalc.apply(after, PLAN_FILE,
                PlannedSetReplacement.compute(d.getSets(), SQUAT, null, res.newSets), res);
        assertEquals(2, JsonParser.parseString(NextPr.planContent(twice.text(EngineContent.PLANS), PLAN_FILE)).getAsJsonObject()
                .getAsJsonArray("exercises").get(0).getAsJsonObject().getAsJsonArray(SessionRecalc.TRACE_FIELD).size());

        ds.applyPlannedSetReplacement(DATE, r, null);
        int squatSets = 0;
        for (WorkoutSet s : ds.getWorkoutDays().get(ds.getDayPosition(DATE)).getSets())
        {
            squatSets += s.getExerciseName().equals(SQUAT) ? 1 : 0;
        }
        assertEquals(4, squatSets);
    }

    @Test
    public void sansRecordBattu_confirmationLeDit()
    {
        SessionRecalc.Result res = SessionRecalc.parse("{\"exercice\": \"Squat\", \"cycle\": \"A\", \"type_seance\": \"Force\", "
                + "\"records_battus\": [], \"rm_exclus\": [6], \"bloc\": {\"name\": \"Squat\", \"sets\": [{\"weight\": 80, \"reps\": 8}]}, "
                + "\"avertissements\": [], \"trace\": {\"timestamp\": \"T\", \"series\": []}, \"calcul_ms\": 1}");
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(new ArrayList<WorkoutSet>(), SQUAT, null, res.newSets);
        String text = SessionRecalc.describe(r, res);
        assertTrue(text, text.startsWith("Aucune série d'aujourd'hui ne bat le record"));
        assertTrue(text, text.contains("RM rejetés aujourd'hui, toujours exclus : [6]"));
    }

    @Test
    public void sansBloc_rienAAppliquer() throws IOException
    {
        SessionRecalc.Result res = SessionRecalc.parse("{\"exercice\": \"Squat\", \"cycle\": \"A\", \"type_seance\": \"Force\", "
                + "\"records_battus\": [], \"rm_exclus\": [], \"bloc\": null, \"avertissements\": [\"aucun RM\"], \"trace\": null, \"calcul_ms\": 1}");
        assertNull(res.block);
        assertNull(res.trace);
        try
        {
            SessionRecalc.apply(content(), PLAN_FILE, PlannedSetReplacement.compute(session().getSets(), SQUAT, null, res.newSets), res);
            fail("rien à appliquer");
        }
        catch (IllegalArgumentException expected)
        {
        }
    }
}

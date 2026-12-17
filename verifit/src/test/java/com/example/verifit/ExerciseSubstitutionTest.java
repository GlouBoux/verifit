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
 * « Remplacer par… » (lot M6a.2, 17/12/2026) : ExerciseSubstitution, sur la sortie reelle de
 * moteur_app.remplacants et moteur_app.remplacer (fixture remplacement_synthetique.json,
 * regeneree par python scripts/test_remplacement_app.py --fixture-app dans le depot Coaching).
 */
public class ExerciseSubstitutionTest
{
    private static final String DATE = "2026-12-17";
    private static final String PLAN_FILE = "Seance_Force_CycleA_2026-12-17_17-00-00.json";
    private static final String SQUAT = "Squat";
    private static final String ROW = "Row";
    private static final String HACK = "Hack Squat";

    private static JsonObject fixture() throws IOException
    {
        return JsonParser.parseString(EnginePrHistoryTest.resource("moteur/remplacement_synthetique.json")).getAsJsonObject();
    }

    private static String planText() throws IOException
    {
        return fixture().get("plan").getAsString();
    }

    private static ExerciseSubstitution.Result result() throws IOException
    {
        return ExerciseSubstitution.parse(fixture().get("sortie").toString());
    }

    // Seance du jour importee depuis le plan ; les n premieres series du Squat cochees.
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
        files.put(EngineContent.SUBSTITUTIONS, "{\"timestamp\": \"2026-12-01T10:00:00\"}\n");
        return EngineContent.of(files);
    }

    private static List<String> describe(WorkoutDay d)
    {
        List<String> out = new ArrayList<String>();
        for (WorkoutSet s : d.getSets())
        {
            out.add(s.getExerciseName() + " " + s.getPlannedWeight() + "x" + s.getPlannedReps().intValue() + (s.isCompleted() ? " fait" : ""));
        }
        return out;
    }

    @Test
    public void lecture_listeDesRemplacants() throws IOException
    {
        ExerciseSubstitution.Candidates c = ExerciseSubstitution.parseCandidates(fixture().get("remplacants").toString());
        assertEquals(SQUAT, c.exercise);
        assertNull(c.group);
        assertTrue(c.scope(), c.scope().startsWith("Aucun groupe de remplacement"));
        assertEquals(2, c.list.size());
        assertEquals("Belt Squat (cycle B)", c.list.get(0).label());
        assertEquals("Hack Squat (hors cycle)", c.list.get(1).label());
    }

    @Test
    public void lecture_avecGroupe()
    {
        ExerciseSubstitution.Candidates c = ExerciseSubstitution.parseCandidates("{\"exercice\": \"Squat\", \"groupe\": \"jambes\", "
                + "\"remplacants\": [{\"nom\": \"Hack Squat\", \"groupe\": \"jambes\", \"cycles\": [\"A\", \"B\"]}]}");
        assertEquals("Groupe de remplacement « jambes ».", c.scope());
        assertEquals("Hack Squat (cycle A, B)", c.list.get(0).label());
        assertEquals("jambes", c.list.get(0).group);
    }

    @Test
    public void lecture_sortieDuMoteur() throws IOException
    {
        ExerciseSubstitution.Result r = result();
        assertEquals(SQUAT, r.exercise);
        assertEquals(HACK, r.substitute);
        assertEquals("A", r.cycle);
        assertEquals("Force", r.type);
        assertEquals(4, r.newSets.size());
        assertEquals(NextPr.WARMUP, r.newSets.get(0).getComment());
        assertEquals(131.5, r.newSets.get(2).getWeight(), 0);
        assertEquals(6.0, r.newSets.get(2).getReps(), 0);
        assertTrue(r.journalLine.endsWith("}\n"));
        assertTrue(r.journalLine.contains("\"portee\": \"ponctuel\""));
        assertTrue(r.journalLine.contains("\"reason\": \"machine prise\""));
        assertTrue(r.warnings.isEmpty());
    }

    @Test
    public void lecture_sansBloc_rienAEcrire() throws IOException
    {
        ExerciseSubstitution.Result r = ExerciseSubstitution.parse("{\"exercice\": \"Squat\", \"remplacant\": \"Leg Press\", "
                + "\"cycle\": \"A\", \"type_seance\": \"Force\", \"bloc\": null, \"avertissements\": [\"Leg Press : aucun e1RM\"], "
                + "\"journal\": null, \"calcul_ms\": 1.0}");
        assertNull(r.block);
        assertNull(r.journalLine);
        assertTrue(r.newSets.isEmpty());
        PlannedSetReplacement.Result rep = PlannedSetReplacement.compute(session(0).getSets(), SQUAT, "Leg Press", r.newSets);
        try
        {
            ExerciseSubstitution.apply(content(), PLAN_FILE, rep, r);
            fail("rien à appliquer");
        }
        catch (IllegalArgumentException expected)
        {
        }
    }

    @Test
    public void lecture_blocAuNomDUnAutreExercice_refuse() throws IOException
    {
        JsonObject out = fixture().getAsJsonObject("sortie");
        out.getAsJsonObject("bloc").addProperty("name", "Autre");
        try
        {
            ExerciseSubstitution.parse(out.toString());
            fail("nom différent");
        }
        catch (IllegalArgumentException expected)
        {
        }
    }

    @Test
    public void application_echauffementsCochesGardes_remplacantComplet() throws IOException
    {
        WorkoutDay d = session(2); // echauffements du Squat faits
        DataStorage ds = storage(new String[][] { {SQUAT, "Legs"}, {ROW, "Back"}, {HACK, "Legs"} }, d);
        ExerciseSubstitution.Result res = result();
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), SQUAT, HACK, res.newSets);
        assertEquals(2, r.kept);
        assertEquals(3, r.removed.size());
        assertEquals(4, r.added.size());

        String text = ExerciseSubstitution.describe(r, res);
        assertTrue(text, text.startsWith("« Squat » → « Hack Squat »"));
        assertTrue(text, text.contains("100.5 kg × 6"));
        assertTrue(text, text.contains("92 kg × 3 (échauffement)"));
        assertTrue(text, text.contains("131.5 kg × 6"));
        assertTrue(text, text.contains("2 série(s) déjà cochée(s) gardée(s) sous Squat."));
        assertFalse(text, text.contains("modifiée"));

        EngineContent before = content();
        EngineContent after = ExerciseSubstitution.apply(before, PLAN_FILE, r, res);
        assertEquals(before.text(EngineContent.SUBSTITUTIONS) + res.journalLine, after.text(EngineContent.SUBSTITUTIONS));
        assertEquals(before.text(EngineContent.DATA), after.text(EngineContent.DATA));
        assertEquals(before.text(EngineContent.NEXT_PR), after.text(EngineContent.NEXT_PR));
        JsonArray ex = JsonParser.parseString(NextPr.planContent(after.text(EngineContent.PLANS), PLAN_FILE))
                .getAsJsonObject().getAsJsonArray("exercises");
        assertEquals(3, ex.size());
        assertEquals(SQUAT, ex.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("échauffements cochés gardés", 2, ex.get(0).getAsJsonObject().getAsJsonArray("sets").size());
        assertEquals(HACK, ex.get(1).getAsJsonObject().get("name").getAsString());
        assertEquals(4, ex.get(1).getAsJsonObject().getAsJsonArray("sets").size());
        JsonObject oldPlan = JsonParser.parseString(planText()).getAsJsonObject();
        assertEquals("Row inchangé", oldPlan.getAsJsonArray("exercises").get(1), ex.get(2));

        ds.applyPlannedSetReplacement(DATE, r, "Legs");
        assertEquals(Arrays.asList("Squat 70.5x3 fait", "Squat 85.5x2 fait", "Hack Squat 92.0x3", "Hack Squat 112.0x2",
                "Hack Squat 131.5x6", "Hack Squat 115.5x9", "Row 51.0x3", "Row 62.0x2", "Row 73.0x2", "Row 60.5x5"),
                describe(ds.getWorkoutDays().get(ds.getDayPosition(DATE))));
    }

    @Test
    public void application_rienDeCoche_remplacantPrendLaPlace() throws IOException
    {
        WorkoutDay d = session(0);
        DataStorage ds = storage(new String[][] { {SQUAT, "Legs"}, {ROW, "Back"}, {HACK, "Legs"} }, d);
        ExerciseSubstitution.Result res = result();
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), SQUAT, HACK, res.newSets);
        assertEquals(0, r.kept);
        JsonArray ex = JsonParser.parseString(NextPr.planContent(
                ExerciseSubstitution.apply(content(), PLAN_FILE, r, res).text(EngineContent.PLANS), PLAN_FILE))
                .getAsJsonObject().getAsJsonArray("exercises");
        assertEquals(2, ex.size());
        assertEquals(HACK, ex.get(0).getAsJsonObject().get("name").getAsString());
        ds.applyPlannedSetReplacement(DATE, r, "Legs");
        WorkoutDay day = ds.getWorkoutDays().get(ds.getDayPosition(DATE));
        assertEquals(HACK, day.getSets().get(0).getExerciseName());
        assertEquals(Arrays.asList(HACK, ROW), day.getExerciseOrder());
    }

    @Test
    public void application_serieModifieeSignalee() throws IOException
    {
        WorkoutDay d = session(0);
        d.getSets().get(2).setWeight(95.0); // S1 tapee mais pas cochee
        ExerciseSubstitution.Result res = result();
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), SQUAT, HACK, res.newSets);
        String text = ExerciseSubstitution.describe(r, res);
        assertTrue(text, text.contains("(modifiée : 95 kg × 6)"));
        assertTrue(text, text.contains("une série non cochée que tu avais modifiée sera retirée"));
    }

    @Test
    public void application_autreRemplacantQueLeCalcul_refuse() throws IOException
    {
        ExerciseSubstitution.Result res = result();
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(session(0).getSets(), SQUAT, "Belt Squat", res.newSets);
        try
        {
            ExerciseSubstitution.apply(content(), PLAN_FILE, r, res);
            fail("remplaçant différent");
        }
        catch (IllegalArgumentException expected)
        {
        }
    }

    @Test
    public void planAbsent_refuse() throws IOException
    {
        ExerciseSubstitution.Result res = result();
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(session(0).getSets(), SQUAT, HACK, res.newSets);
        try
        {
            ExerciseSubstitution.apply(content(), "Seance_Force_CycleA_2026-12-01_10-00-00.json", r, res);
            fail("plan absent");
        }
        catch (IllegalArgumentException expected)
        {
        }
    }
}

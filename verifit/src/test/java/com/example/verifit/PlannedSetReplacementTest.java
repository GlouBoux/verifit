package com.example.verifit;

import static com.example.verifit.TestData.*;
import static org.junit.Assert.*;

import com.example.verifit.model.ImportedSet;
import com.example.verifit.model.WorkoutDay;
import com.example.verifit.model.WorkoutSet;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;

/**
 * Remplacement des series prevues non cochees d'un exercice (lot M6a.0, 10/12/2026) :
 * PlannedSetReplacement (calcul et plan en attente) et DataStorage.applyPlannedSetReplacement.
 */
public class PlannedSetReplacementTest
{
    private static final String DATE = "2026-12-11";
    private static final String PELICAN = "Assisted Pelican";
    private static final String ROW = "Row TG";
    private static final String PULL = "Pull Down";

    private static WorkoutSet planned(String exercise, double reps, double weight, String plan, boolean done)
    {
        WorkoutSet s = set(DATE, exercise, "Back", reps, weight);
        s.setPlannedReps(reps);
        s.setPlannedWeight(weight);
        s.setPlanComment(plan);
        s.setCompleted(done);
        return s;
    }

    private static List<ImportedSet> sets(double... repsWeight)
    {
        List<ImportedSet> out = new ArrayList<ImportedSet>();
        for (int i = 0; i < repsWeight.length; i += 2)
        {
            out.add(new ImportedSet(repsWeight[i + 1], repsWeight[i], i < 4 ? "Échauffement" : "S" + (i / 2 - 1) + " nouveau"));
        }
        return out;
    }

    // Seance type : Pelican (2 echauffements faits, S1-S3 a faire), puis Row.
    private static WorkoutDay session()
    {
        return day(
                planned(PELICAN, 6, 30, "Échauffement", true),
                planned(PELICAN, 4, 40, "Échauffement", true),
                planned(PELICAN, 3, 52.5, "S1 ancien", false),
                planned(PELICAN, 5, 47.5, "S2 ancien", false),
                planned(PELICAN, 8, 42.5, "S3 ancien", false),
                planned(ROW, 8, 60, "S1 row", false));
    }

    private static DataStorage storage(WorkoutDay d)
    {
        return TestData.storage(new String[][] { {PELICAN, "Back"}, {ROW, "Back"}, {PULL, "Back"} }, d);
    }

    // Nouveau calcul du moteur : memes echauffements, triplet different.
    private static final List<ImportedSet> NEXT_PR = sets(6, 30, 4, 40, 5, 50, 7, 45, 10, 40);

    private static List<String> describe(WorkoutDay d)
    {
        List<String> out = new ArrayList<String>();
        for (WorkoutSet s : d.getSets())
        {
            out.add(s.getExerciseName() + " " + s.getReps().intValue() + "x" + s.getWeight() + (s.isCompleted() ? " ✓" : ""));
        }
        return out;
    }

    @Test
    public void nextPr_positionsCocheesGardees_restantesRemplacees()
    {
        WorkoutDay d = session();
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), PELICAN, null, NEXT_PR);
        assertEquals(2, r.kept);
        assertEquals(3, r.removed.size());
        assertEquals(3, r.added.size());

        DataStorage ds = storage(d);
        assertEquals(6, ds.applyPlannedSetReplacement(DATE, r, null));
        assertEquals(Arrays.asList(PELICAN + " 6x30.0 ✓", PELICAN + " 4x40.0 ✓", PELICAN + " 5x50.0",
                PELICAN + " 7x45.0", PELICAN + " 10x40.0", ROW + " 8x60.0"), describe(d));
        WorkoutSet s1 = d.getSets().get(2);
        assertEquals("S1 nouveau", s1.getPlanComment());
        assertEquals(Double.valueOf(5), s1.getPlannedReps());
        assertEquals(Double.valueOf(50), s1.getPlannedWeight());
        assertEquals(Arrays.asList(PELICAN, ROW), d.getExerciseOrder());
    }

    @Test
    public void serieCocheeJamaisTouchee_serieAjouteeALaMainNonPlus()
    {
        WorkoutSet doneS1 = planned(PELICAN, 3, 52.5, "S1 ancien", true);
        doneS1.setReps(2.0); // realise different du prevu, coche : garde tel quel
        WorkoutSet typed = planned(PELICAN, 5, 47.5, "S2 ancien", false);
        typed.setReps(4.0); // tape mais pas coche : remplace (decision du 10/12/2026)
        WorkoutSet manual = set(DATE, PELICAN, "Back", 12, 30); // sans prevu
        WorkoutDay d = day(doneS1, typed, manual);

        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), PELICAN, null, sets(0, 0, 0, 0, 7, 45, 10, 40).subList(2, 4));
        assertEquals(1, r.kept);
        assertEquals(Arrays.asList(typed), r.removed);
        assertEquals(1, r.added.size()); // position 0 cochee, position 1 remplacee

        storage(d).applyPlannedSetReplacement(DATE, r, null);
        assertSame(doneS1, d.getSets().get(0));
        assertEquals(Double.valueOf(2), d.getSets().get(0).getReps());
        assertEquals(PELICAN + " 10x40.0", describe(d).get(1));
        assertSame(manual, d.getSets().get(2));
    }

    @Test
    public void moinsDeNouvellesSeries_anciennesEnTropRetirees()
    {
        WorkoutDay d = session();
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), PELICAN, null, sets(6, 30, 4, 40, 5, 50));
        assertEquals(3, r.removed.size());
        assertEquals(1, r.added.size());
        storage(d).applyPlannedSetReplacement(DATE, r, null);
        assertEquals(Arrays.asList(PELICAN + " 6x30.0 ✓", PELICAN + " 4x40.0 ✓", PELICAN + " 5x50.0", ROW + " 8x60.0"), describe(d));
    }

    @Test
    public void remplacant_sansSerieFaite_prendSaPlaceDansLOrdre()
    {
        WorkoutDay d = day(planned(ROW, 8, 60, "S1 row", false), planned(PELICAN, 3, 52.5, "S1 ancien", false));
        d.setExerciseOrder(new ArrayList<String>(Arrays.asList(ROW, PELICAN)));
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), ROW, PULL, sets(0, 0, 0, 0, 10, 55).subList(2, 3));
        storage(d).applyPlannedSetReplacement(DATE, r, "Back");
        assertEquals(Arrays.asList(PULL + " 10x55.0", PELICAN + " 3x52.5"), describe(d));
        assertEquals(Arrays.asList(PULL, PELICAN), d.getExerciseOrder());
    }

    // Lot M6a.2 (17/12/2026) : avant, les 2 echauffements coches du Pelican faisaient sauter les
    // 2 premieres series du remplacant dans le carnet (fusion par position), pas dans le plan.
    @Test
    public void remplacantApresSeriesFaites_toutesSesSeriesEntrent()
    {
        WorkoutDay d = session();
        List<ImportedSet> pull = sets(6, 30, 4, 40, 10, 55);
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), PELICAN, PULL, pull);
        assertEquals(2, r.kept);
        assertEquals(3, r.removed.size());
        assertEquals(3, r.added.size());
        storage(d).applyPlannedSetReplacement(DATE, r, "Back");
        assertEquals(Arrays.asList(PELICAN + " 6x30.0 ✓", PELICAN + " 4x40.0 ✓", PULL + " 6x30.0", PULL + " 4x40.0",
                PULL + " 10x55.0", ROW + " 8x60.0"), describe(d));
        assertEquals(Arrays.asList(PELICAN, PULL, ROW), d.getExerciseOrder());
    }

    @Test
    public void remplacantInconnu_creeAvecSaCategorie()
    {
        WorkoutDay d = day(planned(ROW, 8, 60, "S1 row", false));
        DataStorage ds = storage(d);
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), ROW, "Seated Row", sets(0, 0, 0, 0, 10, 55).subList(2, 3));
        ds.applyPlannedSetReplacement(DATE, r, "Back");
        assertTrue(ds.doesExerciseExist("Seated Row"));
        assertEquals("Back", ds.getExerciseCategory("Seated Row"));
    }

    @Test
    public void annulation_listeVide_jourVideRetire()
    {
        WorkoutDay d = day(planned(ROW, 8, 60, "S1 row", false));
        DataStorage ds = storage(d);
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), ROW, null, new ArrayList<ImportedSet>());
        assertEquals(0, ds.applyPlannedSetReplacement(DATE, r, null));
        assertEquals(0, ds.workoutDays.size());
    }

    @Test
    public void carnetChangeDepuisLeCalcul_refuse()
    {
        WorkoutDay d = session();
        DataStorage ds = storage(d);
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), PELICAN, null, NEXT_PR);
        ds.applyPlannedSetReplacement(DATE, r, null);
        try
        {
            ds.applyPlannedSetReplacement(DATE, r, null);
            fail();
        }
        catch (IllegalStateException expected)
        {
            assertTrue(expected.getMessage().contains("recommence"));
        }
    }

    @Test
    public void reloadApresRemplacement_prevuGarde()
    {
        WorkoutDay d = session();
        DataStorage ds = storage(d);
        ds.applyPlannedSetReplacement(DATE, PlannedSetReplacement.compute(d.getSets(), PELICAN, null, NEXT_PR), null);
        WorkoutDay reloaded = TestData.reload(ds.workoutDays).get(0);
        assertEquals(describe(d), describe(reloaded));
        assertEquals("S3 nouveau", reloaded.getSets().get(4).getPlanComment());
    }

    // ---------------------------------------------------------------- plan en attente

    private static final String PLAN = "{\"date\": \"" + DATE + "\", \"comment\": \"Cycle A - Force\", \"exercises\": ["
            + "{\"name\": \"" + PELICAN + "\", \"bodyPart\": \"Back\", \"sets\": ["
            + "{\"weight\": 30, \"reps\": 6, \"comment\": \"Échauffement\"},"
            + "{\"weight\": 40, \"reps\": 4, \"comment\": \"Échauffement\"},"
            + "{\"weight\": 52.5, \"reps\": 3, \"comment\": \"S1 ancien\"},"
            + "{\"weight\": 47.5, \"reps\": 5, \"comment\": \"S2 ancien\"},"
            + "{\"weight\": 42.5, \"reps\": 8, \"comment\": \"S3 ancien\"}]},"
            + "{\"name\": \"" + ROW + "\", \"sets\": [{\"weight\": 60, \"reps\": 8, \"comment\": \"S1 row\"}]}]}";

    private static JsonObject block(String name, List<ImportedSet> sets)
    {
        JsonObject b = new JsonObject();
        b.addProperty("name", name);
        b.addProperty("bodyPart", "Back");
        JsonArray a = new JsonArray();
        for (ImportedSet s : sets)
        {
            JsonObject o = new JsonObject();
            o.addProperty("weight", s.getWeight());
            o.addProperty("reps", s.getReps());
            o.addProperty("comment", s.getComment());
            a.add(o);
        }
        b.add("sets", a);
        return b;
    }

    private static JsonArray exercises(String planText)
    {
        return JsonParser.parseString(planText).getAsJsonObject().getAsJsonArray("exercises");
    }

    private static String comments(JsonObject exercise)
    {
        StringBuilder s = new StringBuilder();
        for (com.google.gson.JsonElement e : exercise.getAsJsonArray("sets"))
        {
            s.append(s.length() == 0 ? "" : " | ").append(e.getAsJsonObject().get("comment").getAsString());
        }
        return s.toString();
    }

    @Test
    public void plan_memeFusionQueLeCarnet()
    {
        WorkoutDay d = session();
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), PELICAN, null, NEXT_PR);
        JsonArray ex = exercises(PlannedSetReplacement.planText(PLAN, r, block(PELICAN, NEXT_PR)));
        assertEquals(2, ex.size());
        assertEquals("Échauffement | Échauffement | S1 nouveau | S2 nouveau | S3 nouveau", comments(ex.get(0).getAsJsonObject()));
        assertEquals("Back", ex.get(0).getAsJsonObject().get("bodyPart").getAsString());
        assertEquals("S1 row", comments(ex.get(1).getAsJsonObject()));
    }

    @Test
    public void plan_remplacantApresSeriesFaites_deuxBlocs()
    {
        WorkoutDay d = session();
        List<ImportedSet> pull = sets(6, 30, 4, 40, 10, 55);
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), PELICAN, PULL, pull);
        JsonArray ex = exercises(PlannedSetReplacement.planText(PLAN, r, block("autre nom", pull)));
        assertEquals(3, ex.size());
        assertEquals(PELICAN, ex.get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("Échauffement | Échauffement", comments(ex.get(0).getAsJsonObject()));
        assertEquals(PULL, ex.get(1).getAsJsonObject().get("name").getAsString());
        assertEquals("Échauffement | Échauffement | S1 nouveau", comments(ex.get(1).getAsJsonObject()));
        assertEquals(ROW, ex.get(2).getAsJsonObject().get("name").getAsString());
    }

    @Test
    public void plan_annulation_exerciceRetireDuPlan()
    {
        WorkoutDay d = day(planned(ROW, 8, 60, "S1 row", false));
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), ROW, null, new ArrayList<ImportedSet>());
        JsonArray ex = exercises(PlannedSetReplacement.planText(PLAN, r, null));
        assertEquals(1, ex.size());
        assertEquals(PELICAN, ex.get(0).getAsJsonObject().get("name").getAsString());
    }

    @Test
    public void plan_exerciceAbsent_refuse()
    {
        WorkoutDay d = day(planned(PULL, 8, 60, "S1", false));
        PlannedSetReplacement.Result r = PlannedSetReplacement.compute(d.getSets(), PULL, null, new ArrayList<ImportedSet>());
        try
        {
            PlannedSetReplacement.planText(PLAN, r, null);
            fail();
        }
        catch (IllegalArgumentException expected)
        {
            assertTrue(expected.getMessage().contains(PULL));
        }
    }

    private static String plans(String... nameAndContent)
    {
        JsonObject root = new JsonObject();
        root.addProperty("version", 1);
        JsonArray a = new JsonArray();
        for (int i = 0; i < nameAndContent.length; i += 2)
        {
            JsonObject p = new JsonObject();
            p.addProperty("fichier", nameAndContent[i]);
            p.addProperty("contenu", nameAndContent[i + 1]);
            a.add(p);
        }
        root.add("plans", a);
        return root.toString();
    }

    @Test
    public void findPlan_dateEtExercice_plusRecent()
    {
        String other = PLAN.replace(DATE, "2026-12-04");
        String plans = plans("Seance_Force_CycleA_2026-12-10_09-00-00.json", PLAN,
                "Seance_Force_CycleA_2026-12-10_10-00-00.json", PLAN,
                "Seance_Force_CycleB_2026-12-11_10-00-00.json", other,
                "Seance_Volume_CycleA_2026-12-11_08-00-00.json", "illisible {");
        assertEquals("Seance_Force_CycleA_2026-12-10_10-00-00.json", PlannedSetReplacement.findPlan(plans, DATE, PELICAN));
        assertNull(PlannedSetReplacement.findPlan(plans, DATE, PULL));
        assertNull(PlannedSetReplacement.findPlan(plans, "2026-12-12", PELICAN));
    }

    @Test
    public void withPlanContent_remplaceSeulementCePlan()
    {
        String plans = plans("A.json", PLAN, "B.json", PLAN);
        String out = PlannedSetReplacement.withPlanContent(plans, "B.json", "{\"date\": \"x\"}\r\n");
        JsonArray a = JsonParser.parseString(out).getAsJsonObject().getAsJsonArray("plans");
        assertEquals(PLAN, a.get(0).getAsJsonObject().get("contenu").getAsString());
        assertEquals("{\"date\": \"x\"}\n", a.get(1).getAsJsonObject().get("contenu").getAsString());
        assertTrue(out.endsWith("}\n"));
    }
}

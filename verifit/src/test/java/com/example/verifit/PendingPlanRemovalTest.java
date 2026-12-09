package com.example.verifit;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;

import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Retrait d'un plan en attente de l'app (PendingPlanRemoval, retour Romain 10/12/2026 : seance
 * generee sur le mauvais cycle).
 */
public class PendingPlanRemovalTest
{
    private static final String WRONG = "Seance_Volume_CycleA_2026-12-10_00-20-00.json";
    private static final String KEPT = "Seance_Force_CycleB_2026-12-04_01-43-00.json";

    // Ligne attendue : sortie reelle de json.dumps(event, ensure_ascii=False) en Python
    // (meme evenement que generate_workout.cancel_pending_session).
    private static final String PYTHON_LINE = "{\"timestamp\": \"2026-12-10T00:45:12\", "
            + "\"plan\": \"Seance_Volume_CycleA_2026-12-10_00-20-00\", \"categorie\": \"imprevu\", "
            + "\"note\": \"salle fermée\", \"exercises\": [{\"name\": \"Assisted Pelican\", "
            + "\"sets\": [{\"weight\": 52.5, \"reps\": 3, \"comment\": \"S1 Ancrage\"}]}]}\n";

    private static EngineContent content()
    {
        Map<String, String> files = EngineTestData.files();
        files.put(EngineContent.PLANS, EngineTestData.plans(KEPT, WRONG));
        return EngineContent.of(files);
    }

    @Test
    public void liste_libelleDateEtNombreDExercices()
    {
        List<PendingPlanRemoval.Entry> entries = PendingPlanRemoval.list(EngineTestData.plans(KEPT, WRONG));
        assertEquals(2, entries.size());
        PendingPlanRemoval.Entry e = entries.get(1);
        assertEquals(WRONG, e.fileName);
        assertEquals("Cycle A Force", e.label);
        assertEquals("2026-11-19", e.sessionDate);
        assertEquals(1, e.exercises);
        assertEquals("Cycle A Force · séance du 2026-11-19 · 1 exercice(s)\n" + WRONG, e.describe());
    }

    @Test
    public void liste_contenuIllisible_nomSeulement()
    {
        String plans = "{\"version\": 1, \"plans\": [{\"fichier\": \"" + WRONG + "\", \"contenu\": \"pas du json {\"}]}\n";
        PendingPlanRemoval.Entry e = PendingPlanRemoval.list(plans).get(0);
        assertEquals("", e.label);
        assertEquals(WRONG + " · 0 exercice(s)\n" + WRONG, e.describe());
    }

    @Test
    public void erreurDeGeneration_retireSansRienJournaliser()
    {
        EngineContent before = content();
        EngineContent after = PendingPlanRemoval.apply(before, WRONG, null, "", "2026-12-10T00:45:12");

        assertEquals(1, after.count(EngineContent.PLANS));
        JsonArray list = JsonParser.parseString(after.text(EngineContent.PLANS)).getAsJsonObject().getAsJsonArray("plans");
        assertEquals(KEPT, list.get(0).getAsJsonObject().get("fichier").getAsString());
        assertEquals(EngineTestData.PLAN_CONTENT, list.get(0).getAsJsonObject().get("contenu").getAsString());
        // Journaux et donnees inchanges.
        for (String name : EngineContent.FILES)
        {
            if (!EngineContent.PLANS.equals(name))
            {
                assertEquals(name, before.text(name), after.text(name));
            }
        }
    }

    @Test
    public void seanceAnnulee_ligneIdentiqueAuPcPuisRetrait()
    {
        EngineContent after = PendingPlanRemoval.apply(content(), WRONG, "imprevu", "salle fermée", "2026-12-10T00:45:12");

        assertEquals(EngineTestData.CANCELLED + PYTHON_LINE, after.text(EngineContent.CANCELLED));
        assertEquals(2, after.count(EngineContent.CANCELLED));
        assertEquals(1, after.count(EngineContent.PLANS));
    }

    @Test
    public void seanceAnnulee_journalVideOuSansSautFinal()
    {
        Map<String, String> files = EngineTestData.files();
        files.put(EngineContent.PLANS, EngineTestData.plans(WRONG));
        files.put(EngineContent.CANCELLED, "");
        EngineContent after = PendingPlanRemoval.apply(EngineContent.of(files), WRONG, "imprevu", "salle fermée",
                "2026-12-10T00:45:12");
        assertEquals(PYTHON_LINE, after.text(EngineContent.CANCELLED));
        assertEquals(0, after.count(EngineContent.PLANS));

        String line = PendingPlanRemoval.cancellationLine(EngineTestData.plans(WRONG), WRONG, "autre", null, "t");
        assertTrue(line.contains("\"note\": \"\""));
    }

    @Test
    public void planAbsentOuCategorieInconnue_refuses()
    {
        try
        {
            PendingPlanRemoval.without(EngineTestData.plans(KEPT), WRONG);
            fail();
        }
        catch (IllegalArgumentException expected)
        {
            assertTrue(expected.getMessage().contains(WRONG));
        }
        try
        {
            PendingPlanRemoval.cancellationLine(EngineTestData.plans(WRONG), WRONG, "erreur", "", "t");
            fail();
        }
        catch (IllegalArgumentException expected)
        {
            assertTrue(expected.getMessage().contains("erreur"));
        }
    }

    @Test
    public void categories_identiquesAuPc()
    {
        // CANCEL_CATEGORIES de generate_workout.py.
        assertEquals("[maladie, fatigue, imprevu, autre]", PendingPlanRemoval.CATEGORIES.toString());
        assertEquals(PendingPlanRemoval.CATEGORIES.size(), PendingPlanRemoval.CATEGORY_LABELS.size());
    }
}

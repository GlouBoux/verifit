package com.example.verifit;

import static org.junit.Assert.*;

import java.io.IOException;

import org.junit.Test;

// Lot M5b.2 : texte de l'ecran de bilan, sur la sortie reelle du moteur (fixture).
public class EngineEndOfSessionViewTest
{
    @Test
    public void poidsEtDates()
    {
        assertEquals("60 kg", EngineEndOfSessionView.kg(60.0));
        assertEquals("52,5 kg", EngineEndOfSessionView.kg(52.5));
        assertEquals("52,25 kg", EngineEndOfSessionView.kg(52.25));
        assertEquals("20/11", EngineEndOfSessionView.shortDate("2026-11-20", "2026"));
        assertEquals("03/01/2025", EngineEndOfSessionView.shortDate("2025-01-03", "2026"));
        assertEquals("Force, cycle A (plan du 19/11)", EngineEndOfSessionView.planTitle("Seance_Force_CycleA_2026-11-19_10-00-00"));
        assertEquals("autre_nom", EngineEndOfSessionView.planTitle("autre_nom"));
    }

    @Test
    public void bilan_prObjectifsHorsPlanEtValider() throws IOException
    {
        EngineEndOfSession.Result r = EngineEndOfSession.parse(EngineEndOfSessionTest.fixture());
        String text = EngineEndOfSessionView.text(r, "2026-11-20T19:30:00");
        assertEquals("Bilan de fin de séance", EngineEndOfSessionView.title(r));
        // Format proche de la sync du PC, colonnes alignees en chasse fixe (16/12/2026).
        assertTrue(EngineEndOfSessionView.text(r, "2027-01-02T10:00:00").contains("  d'après 90 × 8 le 20/11/2026\n"));
        assertTrue(text, text.contains("NOUVEAUX PR (8 RM, 1 exercice)"));
        assertTrue(text, text.contains("  RM 15 : vide → 60 kg\n"));
        assertTrue(text, text.contains("  RM  8 : 85   → 90 kg\n"));
        assertTrue(text, text.contains("  RM  7 : vide → 90 kg\n"));
        assertTrue(text, text.contains("  RM  9 : vide → 78 kg *\n"));
        // La serie qui justifie n'est ecrite qu'une fois, meme si elle porte plusieurs RM (cascade).
        assertTrue(text, text.contains("  d'après 90 × 8 le 20/11\n"));
        assertEquals(text, text.indexOf("d'après 90 × 8"), text.lastIndexOf("d'après 90 × 8"));
        assertTrue(text, text.contains("  * case vide remplie par les RM au-dessus\n"));
        assertTrue(text, text.contains("FORCE, CYCLE A (PLAN DU 19/11)\nObjectifs atteints : 1/2\n"));
        assertTrue(text, text.contains("Objectifs atteints : 1/2\n\nSquat\n  S1 ✓ 90 kg × 8\n  S2 ✗ 80 kg × 10, tenu 7\n"));
        assertTrue(text, text.contains("\n\nHors plan\n  + Squat 60 kg × 15, record\n"));
        // Ligne vide avant chaque exercice (10/12/2026).
        assertTrue(text, text.contains("1 exercice)\n\nSquat\n"));
        assertTrue(text, text.contains("  8 PR écrits (historique des PR)\n"));
        assertTrue(text, text.contains("  3 ligne(s) au journal des séries\n"));
        assertTrue(text, text.endsWith("Rien n'est écrit si tu fermes."));
        // Aucune ligne trop longue pour l'ecran d'un telephone en chasse fixe.
        for (String line : text.split("\n"))
        {
            assertTrue(line, line.length() <= 42);
        }
    }

    @Test
    public void ligneDeSuivi_filetEchecSansPrEtPasTente()
    {
        com.google.gson.JsonObject row = com.google.gson.JsonParser.parseString(
                "{\"exercice\": \"Shoulder Press Mid\", \"serie\": \"S1\", \"unite\": \"reps\", \"rm\": 7,"
                + " \"charge_prevue\": 31.0, \"statut\": \"battu\", \"battu_par_filet\": true, \"tentative_reps\": 6}").getAsJsonObject();
        assertEquals("S1 ✓ 31 kg × 7, filet (tenu 6)", EngineEndOfSessionView.rowLine(row));
        row.addProperty("statut", "aucune_donnee");
        row.addProperty("battu_par_filet", false);
        row.addProperty("tentative_reps", 12);
        row.addProperty("rm", 15);
        row.addProperty("charge_prevue", 16.0);
        assertEquals("S1 ✗ 16 kg × 15, tenu 12", EngineEndOfSessionView.rowLine(row));
        row.add("tentative_reps", com.google.gson.JsonNull.INSTANCE);
        assertEquals("S1 · 16 kg × 15, pas tenté (aucun PR)", EngineEndOfSessionView.rowLine(row));
        row.addProperty("statut", "attente");
        assertEquals("S1 · 16 kg × 15, pas tenté", EngineEndOfSessionView.rowLine(row));
    }

    @Test
    public void bilan_dejaValide()
    {
        String raw = "{\"version\": 1, \"pr\": [], \"rapport\": {\"sans_changement\": [], \"sans_serie\": [], \"sans_tableau\": []},"
                + " \"donnees_apres\": null, \"journal_only\": true, \"plans\": [], \"remplaces\": [], \"plans_a_retirer\": [],"
                + " \"journal\": [], \"lignes_deja_ecrites\": 5, \"historique_pr\": [], \"resume\": {\"status\": \"no_plan\"},"
                + " \"calcul_ms\": 3.0}";
        EngineEndOfSession.Result r = EngineEndOfSession.parse(raw);
        assertEquals("Bilan : rien de nouveau", EngineEndOfSessionView.title(r));
        String text = EngineEndOfSessionView.text(r, "2026-11-21T15:00:00");
        assertTrue(text, text.contains("Aucun nouveau PR."));
        assertTrue(text, text.contains("Aucun plan en attente"));
        assertTrue(text, text.endsWith("ce bilan a déjà été validé."));
    }
}

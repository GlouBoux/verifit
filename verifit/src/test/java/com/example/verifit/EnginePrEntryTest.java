package com.example.verifit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Before;
import org.junit.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Contrat avec moteur_app.saisir_pr (lot M6b) : la fixture est la vraie reponse de Python a une
 * saisie avec cascade et a son annulation (scripts/test_saisie_pr_app.py --fixture-app).
 */
public class EnginePrEntryTest
{
    private JsonObject fixture;

    @Before
    public void load() throws Exception
    {
        InputStream in = EnginePrEntryTest.class.getClassLoader().getResourceAsStream("moteur/saisie_pr_synthetique.json");
        try (Reader r = new InputStreamReader(in, StandardCharsets.UTF_8))
        {
            fixture = JsonParser.parseReader(r).getAsJsonObject();
        }
    }

    private EngineContent before()
    {
        LinkedHashMap<String, String> files = new LinkedHashMap<String, String>();
        for (String name : EngineContent.FILES)
        {
            files.put(name, "");
        }
        files.put(EngineContent.DATA, fixture.get("donnees").toString());
        files.put(EngineContent.PLANS, "{\"version\":1,\"plans\":[]}");
        return EngineContent.of(files);
    }

    private EnginePrEntry entry()
    {
        return EnginePrEntry.parse(fixture.get("saisie").toString());
    }

    @Test
    public void litLaReponseDuMoteur()
    {
        EnginePrEntry e = entry();
        assertEquals("Row", e.exercise);
        assertEquals(5, e.changes.size());
        assertEquals(5, e.changes.get(0).rm);
        assertEquals(85.0, e.changes.get(0).after, 0);
    }

    @Test
    public void laConfirmationListeLaCascade()
    {
        String text = entry().confirmationText(false);
        assertTrue(text, text.contains("RM 5 : vide → 85 kg"));
        assertTrue(text, text.contains("RM 3 : 80 kg → 85 kg"));
        assertTrue(text, text.contains("RM 1 : vide → 85 kg"));
        assertFalse(text, text.contains("RM 8"));
    }

    @Test
    public void exerciceTenuEnSecondes()
    {
        assertTrue(entry().confirmationText(true).contains("5 s : vide → 85 kg"));
    }

    @Test
    public void appliqueDonneesEtTrace()
    {
        EngineContent after = entry().apply(before());
        assertEquals(6, after.prRows());
        assertEquals(5, after.count(EngineContent.PR_HISTORY));
    }

    @Test(expected = IllegalArgumentException.class)
    public void refuseUneAutreVersion()
    {
        JsonObject o = fixture.getAsJsonObject("saisie").deepCopy();
        o.addProperty("version", 99);
        EnginePrEntry.parse(o.toString());
    }

    @Test(expected = IllegalArgumentException.class)
    public void refuseUneTraceIncomplete()
    {
        JsonObject o = fixture.getAsJsonObject("saisie").deepCopy();
        o.getAsJsonArray("historique_pr").remove(0);
        EnginePrEntry.parse(o.toString());
    }

    @Test
    public void uneSaisieEstAnnulableDansLHistorique()
    {
        List<EnginePrHistory.Group> groups = EnginePrHistory.groups(entry().apply(before()).text(EngineContent.PR_HISTORY));
        assertEquals(1, groups.size());
        assertEquals("manuel", groups.get(0).origin);
        assertTrue(groups.get(0).cancellable());
        assertTrue(EnginePrHistory.text(groups.get(0)).contains("Saisie à la main du 17/12/2026 16:00"));
    }

    @Test
    public void apresAnnulationLHistoriqueLeDit()
    {
        EngineContent saved = entry().apply(before());
        EnginePrHistory.Cancellation c = EnginePrHistory.parseCancellation(fixture.get("annulation").toString());
        EngineContent undone = EnginePrHistory.apply(saved, c);
        assertEquals(2, undone.prRows());
        List<EnginePrHistory.Group> groups = EnginePrHistory.groups(undone.text(EngineContent.PR_HISTORY));
        assertEquals(2, groups.size());
        assertTrue(EnginePrHistory.text(groups.get(0)).contains("(saisie du 17/12/2026 16:00)"));
        assertFalse(groups.get(1).cancellable());
    }

    @Test
    public void leTexteDAnnulationNeParlePasDeBilan()
    {
        EnginePrHistory.Cancellation c = EnginePrHistory.parseCancellation(fixture.get("annulation").toString());
        String text = EnginePrHistory.cancellationText(c, true);
        assertTrue(text, text.contains("Row, saisie du 17/12/2026 16:00"));
        assertFalse(text, text.contains("journal"));
        assertFalse(text, text.contains("bilan"));
    }
}

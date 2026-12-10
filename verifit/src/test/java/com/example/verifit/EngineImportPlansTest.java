package com.example.verifit;

import static org.junit.Assert.*;

import java.util.List;

import org.junit.Test;

// Lot M6a.0 (incident du 10/12/2026) : l'import des donnees du moteur previent avant de
// retirer des plans en attente de l'app, et peut les garder.
public class EngineImportPlansTest
{
    private static final String PC_PLAN = "Seance_Force_CycleA_2026-11-16_13-28-46.json"; // celui de EngineTestData
    private static final String APP_NEWER = "Seance_Force_CycleA_2026-12-10_01-04-18.json";
    private static final String APP_OLDER = "Seance_Force_CycleA_2026-11-01_10-00-00.json";
    private static final String APP_OTHER = "Seance_Volume_CycleB_2026-12-09_18-00-00.json";

    private static EngineImport imp()
    {
        return EngineImport.parse(EngineImportTest.text(EngineImportTest.bundle()));
    }

    @Test
    public void memesPlans_rienASignaler()
    {
        assertTrue(imp().droppedPlans(EngineTestData.plans(PC_PLAN)).isEmpty());
        assertTrue(imp().droppedPlans(null).isEmpty());
        assertTrue(imp().droppedPlans("illisible {").isEmpty());
        assertEquals("", EngineImport.droppedSummary(imp().droppedPlans(EngineTestData.plans(PC_PLAN))));
    }

    @Test
    public void planDeLApp_plusRecentQueCeluiDuPc_gardable()
    {
        List<EngineImport.DroppedPlan> dropped = imp().droppedPlans(EngineTestData.plans(PC_PLAN, APP_NEWER, APP_OLDER, APP_OTHER));
        assertEquals(3, dropped.size());

        EngineImport.DroppedPlan newer = dropped.get(0);
        assertEquals(APP_NEWER, newer.fileName);
        assertEquals("Cycle A Force · séance du 2026-11-19", newer.label);
        assertEquals(PC_PLAN, newer.replacedBy);
        assertTrue(newer.keepable);

        assertFalse(dropped.get(1).keepable); // plus ancien que celui du PC : il serait remplace de toute facon
        assertNull(dropped.get(2).replacedBy);
        assertTrue(dropped.get(2).keepable);

        String summary = EngineImport.droppedSummary(dropped);
        assertTrue(summary, summary.contains("ATTENTION"));
        assertTrue(summary, summary.contains("plus récent que celui du PC"));
        assertTrue(summary, summary.contains("remplacé par un plan plus récent du PC"));
        assertTrue(summary, summary.contains("« Garder »"));
        assertTrue(EngineImport.anyKeepable(dropped));
    }

    @Test
    public void garderLesPlans_remplaceLePlanDuPcDuMemeTypeEtCycle_totauxSuivent()
    {
        EngineImport original = imp();
        EngineImport kept = original.withAppPlans(EngineTestData.plans(APP_NEWER, APP_OLDER, APP_OTHER));
        List<PendingPlanRemoval.Entry> plans = PendingPlanRemoval.list(kept.content.text(EngineContent.PLANS));
        assertEquals(2, plans.size());
        assertEquals(APP_NEWER, plans.get(0).fileName);
        assertEquals(APP_OTHER, plans.get(1).fileName);
        assertEquals(Integer.valueOf(2), kept.totals.get(EngineContent.PLANS));
        // La relecture du contenu ecrit passe le controle.
        assertNull(kept.verify(kept.contentKeeping("")));
        // Le reste de l'import ne change pas.
        assertEquals(original.content.text(EngineContent.DATA), kept.content.text(EngineContent.DATA));
        assertEquals(original.content.text(EngineContent.HISTORY), kept.content.text(EngineContent.HISTORY));
    }

    @Test
    public void rienDeGardable_importInchange()
    {
        EngineImport original = imp();
        assertSame(original, original.withAppPlans(EngineTestData.plans(PC_PLAN, APP_OLDER)));
        assertFalse(EngineImport.anyKeepable(original.droppedPlans(EngineTestData.plans(APP_OLDER))));
    }
}

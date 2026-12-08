package dk.fklub.fabricopenid.tags;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TagSyncTest {
    @Test
    void mapsGroupsToPrefixedTags() {
        TagSync.Plan plan = TagSync.plan(List.of("fklub:old", "unrelated"), List.of("TREO", "F-Kult"), "fklub:");

        assertEquals(Set.of("fklub:treo", "fklub:f-kult"), plan.add());
        assertEquals(Set.of("fklub:old"), plan.remove());
    }

    @Test
    void keepsTagsAlreadyPresentAndUnrelatedOnes() {
        TagSync.Plan plan = TagSync.plan(List.of("fklub:treo", "staff"), List.of("TREO"), "fklub:");

        assertTrue(plan.add().isEmpty());
        assertTrue(plan.remove().isEmpty());
    }

    @Test
    void sanitizesGroupNamesAndSkipsUnusableOnes() {
        TagSync.Plan plan = TagSync.plan(List.of(), List.of("F Klub!", "!!!"), "fklub:");

        assertEquals(Set.of("fklub:f-klub"), plan.add());
    }
}

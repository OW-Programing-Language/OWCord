package org.owcord.runtime;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ChristmasConfigTest {
    private static final String VALID = """
        year: 2026
        timezone: Europe/Paris
        default-rewards:
          - name: Common
            chance: 90
          - name: Rare
            chance: 10
        days:
          24:
            - name: Santa
              chance: 100
        """;

    @Test void exactProbabilityBoundariesAndDailyOverride() {
        var c = ChristmasConfig.parse(VALID);
        assertEquals("christmas-2026", c.campaign());
        assertEquals("2026-12-01", c.start());
        assertEquals("2026-12-24", c.end());
        assertEquals("Common", ChristmasConfig.choose(c.pool(1), 0));
        assertEquals("Common", ChristmasConfig.choose(c.pool(1), 89));
        assertEquals("Rare", ChristmasConfig.choose(c.pool(1), 90));
        assertEquals("Rare", ChristmasConfig.choose(c.pool(1), 99));
        assertEquals("Santa", ChristmasConfig.choose(c.pool(24), 99));
        assertThrows(IllegalArgumentException.class, () -> c.pool(25));
    }

    @Test void invalidConfigurationFailsClosed() {
        assertThrows(IllegalArgumentException.class,
            () -> ChristmasConfig.parse(VALID.replace("chance: 90", "chance: 89")));
        assertThrows(IllegalArgumentException.class,
            () -> ChristmasConfig.parse(VALID.replace("  24:", "  25:")));
        assertThrows(IllegalArgumentException.class,
            () -> ChristmasConfig.parse(VALID.replace("name: Rare", "name: Common")));
        assertThrows(IllegalArgumentException.class,
            () -> ChristmasConfig.parse(VALID + "unknown: true\n"));
        assertThrows(RuntimeException.class,
            () -> ChristmasConfig.parse(VALID + "year: 2027\n"));
    }
}

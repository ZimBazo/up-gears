package dev.upgears.arena.client.ui;

import com.lowdragmc.lowdraglib2.gui.ui.style.StyleRule;
import com.lowdragmc.lowdraglib2.gui.ui.style.Stylesheet;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Parses the shipped loadout stylesheet with LDLib2's own parser.
 *
 * <p>A property name LDLib2 does not know is silently dropped, which in game looks like "the panel is
 * unstyled" with no error anywhere. Parsing the real file here turns that into a failing test.</p>
 */
class LoadoutStylesheetTest {
    private static final String PATH = "/assets/upgearsarena/lss/loadout.lss";

    @Test
    void stylesheetParsesEveryRuleAndProperty() throws IOException {
        String raw = read();
        Stylesheet sheet = Stylesheet.parse(raw);

        assertFalse(sheet.rules.isEmpty(), "stylesheet parsed to zero rules");
        assertEquals(countRules(raw), sheet.rules.size(),
                "every selector block must produce exactly one rule");

        for (StyleRule rule : sheet.rules) {
            assertFalse(rule.properties.isEmpty(),
                    "rule produced no known property, so its declarations were all dropped: " + rule.matcher);
        }
    }

    @Test
    void stylesheetUsesTheExpectedProperties() throws IOException {
        Stylesheet sheet = Stylesheet.parse(read());
        Set<String> names = new HashSet<>();
        for (StyleRule rule : sheet.rules) {
            rule.properties.keySet().forEach(property -> names.add(property.name));
        }
        // The palette and the layout values the panel relies on.
        for (String expected : List.of("background", "padding-all", "gap-all", "height", "text-color",
                "font-size", "base-background", "hover-background", "pressed-background")) {
            assertTrue(names.contains(expected), "missing parsed property: " + expected);
        }
        assertTrue(names.contains("background"), "panel and backdrop need a background");
    }

    @Test
    void cardStateRulesComeAfterTheBaseCardRule() throws IOException {
        Stylesheet sheet = Stylesheet.parse(read());
        int base = indexOf(sheet, "arena-card");
        assertTrue(base >= 0, "missing .arena-card rule");
        // Hover, cursor and picked backgrounds must win over the plain card background, which in this
        // stylesheet engine means they have to come later.
        for (String stateClass : List.of("arena-card-hover", "arena-card-cursor", "arena-card-picked")) {
            int index = indexOf(sheet, stateClass);
            assertTrue(index > base, stateClass + " must be declared after .arena-card");
        }
    }

    private static int indexOf(Stylesheet sheet, String className) {
        String selector = "." + className;
        for (int index = 0; index < sheet.rules.size(); index++) {
            if (String.valueOf(sheet.rules.get(index).matcher).contains(selector)) return index;
        }
        return -1;
    }

    private static int countRules(String raw) {
        int count = 0;
        for (String line : raw.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.endsWith("{") && !trimmed.startsWith("//")) count++;
        }
        return count;
    }

    private static String read() throws IOException {
        try (InputStream stream = LoadoutStylesheetTest.class.getResourceAsStream(PATH)) {
            if (stream == null) throw new IOException("stylesheet not on the classpath: " + PATH);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}

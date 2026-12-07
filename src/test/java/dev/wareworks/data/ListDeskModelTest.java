package dev.wareworks.data;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The List Desk's hand-made block model (issue #59, spec §5.1): Create textures only, and every element inside the
 * one block cell it stands in. The texel and UV rules every block model obeys are swept by
 * {@code CraneModelLayoutTest#everyBlockModelIsCutFromTexelsThatAreReallyThere}.
 * <p>
 * The test classpath has no JSON library, and the model reader of the render tests is package-private there, so the
 * few values asked for here are read with patterns: the texture map's string values and every {@code from}/{@code to}
 * triple.
 */
class ListDeskModelTest {
    private static final Path MODEL = Path.of("src/main/resources/assets/wareworks/models/block/list_desk/block.json");
    private static final double CELL = 16.0;
    private static final Pattern TEXTURES = Pattern.compile("\"textures\"\\s*:\\s*\\{([^}]*)}");
    private static final Pattern TEXTURE_ENTRY = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"([^\"]*)\"");
    private static final Pattern CORNER = Pattern.compile("\"(from|to)\"\\s*:\\s*\\[([^\\]]*)]");

    @Test
    void onlyCreateTextures() throws IOException {
        Matcher block = TEXTURES.matcher(model());
        assertTrue(block.find(), "the model has a texture map");
        Matcher entry = TEXTURE_ENTRY.matcher(block.group(1));
        List<String> values = new ArrayList<>();
        while (entry.find())
            values.add(entry.group(2));
        assertFalse(values.isEmpty(), "the texture map names textures");
        for (String value : values)
            assertTrue(value.startsWith("create:") || value.startsWith("#"),
                    "the desk is drawn with Create's textures only: " + value);
    }

    @Test
    void everyElementStaysInsideTheCell() throws IOException {
        Matcher corner = CORNER.matcher(model());
        int corners = 0;
        while (corner.find()) {
            String[] values = corner.group(2).split(",");
            assertTrue(values.length == 3, "a corner has three coordinates: " + corner.group());
            for (String value : values) {
                double coordinate = Double.parseDouble(value.trim());
                assertTrue(coordinate >= 0.0 && coordinate <= CELL,
                        "the desk stays inside its own block: " + corner.group());
            }
            corners++;
        }
        assertTrue(corners >= 2 && corners % 2 == 0, "every element has a from and a to: " + corners);
    }

    private static String model() throws IOException {
        assertTrue(Files.isRegularFile(MODEL), "missing model " + MODEL);
        return Files.readString(MODEL, StandardCharsets.UTF_8);
    }
}

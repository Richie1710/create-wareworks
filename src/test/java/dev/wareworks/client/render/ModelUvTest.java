package dev.wareworks.client.render;

import static dev.wareworks.client.render.ModelJson.array;
import static dev.wareworks.client.render.ModelJson.number;
import static dev.wareworks.client.render.ModelJson.object;
import static dev.wareworks.client.render.ModelJson.read;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Every face of every hand-made model maps a real texture area onto itself (issue #76).
 * <p>
 * A face with a height (or width) whose UV rectangle has none stretches a single texel row across the whole face. At
 * a distance the mipmaps then sample the neighbouring sprites of the block atlas, which is how the stacker crane's
 * item showed smeared stripes and Minecraft's purple and black missing texture in a player's hand. The model loader
 * accepts such a face without a word, and at the size of an inventory slot it is barely visible, so only this test
 * catches it.
 */
class ModelUvTest {
    private static final Path MODELS = Path.of("src/main/resources/assets/wareworks/models");
    private static final double EPSILON = 1.0E-6;

    @Test
    void noFaceStretchesASingleTexelRow() throws IOException {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(MODELS)) {
            files = walk.filter(path -> path.toString().endsWith(".json")).sorted().toList();
        }
        assertFalse(files.isEmpty(), "no models found under " + MODELS);
        List<String> collapsed = new ArrayList<>();
        int faces = 0;
        for (Path file : files) {
            Map<String, Object> model = read(file);
            if (!model.containsKey("elements"))
                continue;
            for (Object element : array(model.get("elements"))) {
                Map<String, Object> fields = object(element);
                double[] size = new double[3];
                for (int axis = 0; axis < 3; axis++)
                    size[axis] = number(array(fields.get("to")).get(axis)) - number(array(fields.get("from")).get(axis));
                for (Map.Entry<String, Object> face : object(fields.get("faces")).entrySet()) {
                    Map<String, Object> faceFields = object(face.getValue());
                    if (!faceFields.containsKey("uv"))
                        continue; // the loader derives the UVs from the element: never collapsed
                    faces++;
                    List<Object> uv = array(faceFields.get("uv"));
                    double uvWidth = Math.abs(number(uv.get(2)) - number(uv.get(0)));
                    double uvHeight = Math.abs(number(uv.get(3)) - number(uv.get(1)));
                    double[] extent = faceExtent(face.getKey(), size);
                    if (faceFields.containsKey("rotation")) {
                        double rotation = number(faceFields.get("rotation"));
                        if (rotation == 90.0 || rotation == 270.0)
                            extent = new double[] {extent[1], extent[0]};
                    }
                    if (extent[0] > EPSILON && uvWidth < EPSILON || extent[1] > EPSILON && uvHeight < EPSILON)
                        collapsed.add(MODELS.relativize(file) + " " + fields.get("name") + "." + face.getKey() + " uv "
                                + uv + " on a face of " + extent[0] + " x " + extent[1]);
                }
            }
        }
        assertTrue(faces > 0, "no faces with UVs found");
        assertTrue(collapsed.isEmpty(), "faces whose UV has no width or height:\n" + String.join("\n", collapsed));
    }

    /** The face's width and height in model pixels, in the order its UV rectangle maps them. */
    private static double[] faceExtent(String face, double[] size) {
        return switch (face) {
            case "north", "south" -> new double[] {size[0], size[1]};
            case "east", "west" -> new double[] {size[2], size[1]};
            case "up", "down" -> new double[] {size[0], size[2]};
            default -> throw new IllegalArgumentException("unknown face " + face);
        };
    }
}

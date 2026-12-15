package com.ew.ew.client;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HudEditorWidthTest {

    @Test
    void widthStepsForwardAreCleanOrderedAndWrapAt210() {
        assertArrayEquals(new int[]{110, 120, 130, 140, 150, 160, 170, 180, 182, 190, 200, 210},
                HudEditor.WIDTH_STEPS);
        List<Integer> visited = new ArrayList<>();
        int width = 182;
        for (int i = 0; i < HudEditor.WIDTH_STEPS.length; i++) {
            width = HudEditor.nextWidth(width);
            visited.add(width);
            assertFalse(width == 192 || width == 202, "width step must never create 192/202");
        }
        assertEquals(List.of(190, 200, 210, 110, 120, 130, 140, 150, 160, 170, 180, 182), visited);
        assertEquals(110, HudEditor.nextWidth(210));
        assertEquals(120, HudEditor.nextWidth(110));
        assertEquals(200, HudEditor.nextWidth(192), "legacy off-grid value goes to next strict step");
    }

    @Test
    void widthStepsReverseAreStrictAndWrapAt110() {
        List<Integer> visited = new ArrayList<>();
        int width = 182;
        for (int i = 0; i < HudEditor.WIDTH_STEPS.length; i++) {
            width = HudEditor.prevWidth(width);
            visited.add(width);
            assertTrue(width >= 110 && width <= 210 && width != 192 && width != 202,
                    "reverse steps stay on the clean table");
        }
        assertEquals(List.of(180, 170, 160, 150, 140, 130, 120, 110, 210, 200, 190, 182), visited);
        assertEquals(210, HudEditor.prevWidth(110));
        assertEquals(200, HudEditor.prevWidth(210));
        assertEquals(190, HudEditor.prevWidth(192), "legacy off-grid value goes to previous strict step");
    }
}

package dev.kxki.keyapp.ui;

import static org.junit.Assert.assertTrue;

import static dev.kxki.keyapp.keyboard.GlassPaletteTest.contrast;

import org.junit.BeforeClass;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

/** The rich black screens stay readable (WCAG AA). */
public final class ScreenColorsTest {
    private static final double TEXT = 4.5;
    private static final double CONTROL = 3.0;
    private static final Map<String, Integer> COLORS = new HashMap<>();

    @BeforeClass public static void readColors() throws Exception {
        NodeList colors = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File("src/main/res/values/colors.xml")).getElementsByTagName("color");
        for (int i = 0; i < colors.getLength(); i++) {
            Element color = (Element) colors.item(i);
            COLORS.put(color.getAttribute("name"),
                    Integer.parseUnsignedInt(color.getTextContent().substring(1), 16));
        }
    }

    @Test public void textIsReadableOnEverySurface() {
        for (String surface : new String[] {"ink", "surface", "surface_high"}) {
            check("text", surface, TEXT);
            check("text_quiet", surface, TEXT);
        }
        check("danger", "surface", TEXT);
        check("action_text", "action", TEXT);
        check("ink", "text", TEXT); // the chosen one of several options
    }

    @Test public void controlsAreVisibleWhenTheyAreOff() {
        check("control_edge", "surface", CONTROL);
        check("control_edge", "ink", CONTROL);
        check("text_quiet", "surface_high", CONTROL); // thumb of a switch
    }

    private static void check(String front, String back, double minimum) {
        double contrast = contrast(COLORS.get(front), COLORS.get(back));
        assertTrue(front + " on " + back + ": " + contrast, contrast >= minimum);
    }
}

package io.github.autopsyobd;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Describes how a captured screen is built, so we can tell readable text from custom-drawn pictures. */
public final class ScreenStructure {
    static final String[] DRAWN = {"WebView", "SurfaceView", "GLSurfaceView", "TextureView", "Canvas", "Unity", "Flutter", "XWalk", "GameView"};

    private ScreenStructure() {
    }

    public static boolean readable(int textNodes) {
        return textNodes >= 8;
    }

    public static String summary(Map<String, Integer> classes, int nodes, int textNodes, int labelOnly, int codes) {
        StringBuilder b = new StringBuilder();
        b.append("elements: ").append(nodes).append(", with text: ").append(textNodes).append(", icon/label only: ").append(labelOnly)
            .append(", trouble codes recognized: ").append(codes).append('\n');
        List<String> drawn = new ArrayList<>();
        for (Map.Entry<String, Integer> e : classes.entrySet()) {
            for (String d : DRAWN) {
                if (e.getKey().contains(d)) {
                    drawn.add(e.getKey().substring(e.getKey().lastIndexOf('.') + 1) + " x" + e.getValue());
                    break;
                }
            }
        }
        b.append("custom-drawn views: ").append(drawn.isEmpty() ? "none" : drawn.toString()).append('\n');
        List<Map.Entry<String, Integer>> top = new ArrayList<>(classes.entrySet());
        Collections.sort(top, new Comparator<Map.Entry<String, Integer>>() {
            public int compare(Map.Entry<String, Integer> x, Map.Entry<String, Integer> y) {
                return y.getValue() - x.getValue();
            }
        });
        b.append("most common: ");
        for (int i = 0; i < Math.min(5, top.size()); i++) {
            String k = top.get(i).getKey();
            b.append(i == 0 ? "" : ", ").append(k.substring(k.lastIndexOf('.') + 1)).append(" x").append(top.get(i).getValue());
        }
        b.append('\n');
        b.append(readable(textNodes) ? "verdict: this screen's text is readable\n"
            : "verdict: little readable text, so this screen is probably drawn as a picture or canvas\n");
        return b.toString();
    }
}

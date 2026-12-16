package io.github.autopsyobd;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Turns pieces of text found on a screen into readable rows, using their positions. */
public final class ScreenText {
    public static final class Item {
        final String text;
        final int top;
        final int bottom;
        final int left;

        public Item(String text, int top, int bottom, int left) {
            this.text = text;
            this.top = top;
            this.bottom = bottom;
            this.left = left;
        }
    }

    private ScreenText() {
    }

    /** Groups items that share a row (by vertical position), left to right, joined with " | ". */
    public static List<String> lines(List<Item> items) {
        List<Item> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Item i : items) {
            String t = i.text == null ? "" : i.text.replaceAll("\\s+", " ").trim();
            if (t.isEmpty()) continue;
            if (!seen.add(t + "@" + i.top + "," + i.left)) continue;
            list.add(new Item(t, i.top, i.bottom, i.left));
        }
        Collections.sort(list, new Comparator<Item>() {
            public int compare(Item a, Item b) {
                return a.top != b.top ? (a.top < b.top ? -1 : 1) : (a.left < b.left ? -1 : a.left > b.left ? 1 : 0);
            }
        });
        List<List<Item>> rows = new ArrayList<>();
        List<Item> row = null;
        int lo = 0, hi = 0;
        for (Item i : list) {
            int center = (i.top + i.bottom) / 2;
            if (row != null && center >= lo && center <= hi) {
                row.add(i);
            } else {
                row = new ArrayList<>();
                row.add(i);
                rows.add(row);
                lo = i.top;
                hi = i.bottom;
            }
        }
        List<String> out = new ArrayList<>();
        for (List<Item> r : rows) {
            Collections.sort(r, new Comparator<Item>() {
                public int compare(Item a, Item b) {
                    return a.left < b.left ? -1 : a.left > b.left ? 1 : 0;
                }
            });
            StringBuilder b = new StringBuilder();
            for (Item i : r) b.append(b.length() == 0 ? "" : " | ").append(i.text);
            out.add(b.toString());
        }
        return out;
    }

    public static String join(List<String> lines) {
        StringBuilder b = new StringBuilder();
        for (String l : lines) b.append(l).append('\n');
        return b.toString().trim();
    }
}

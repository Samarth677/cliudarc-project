package com.cloudarc.core.parse;

import java.util.Arrays;
import java.util.List;

/**
 * Page text split into lines, and lines split into cells. The PDF reader writes a tab wherever it sees a wide
 * horizontal gap, so "Bill to    Invoice no." arrives as two cells instead of one misleading phrase.
 */
public record TextLayout(List<List<String>> lines) {
    public static TextLayout of(String text) {
        return new TextLayout(text.lines().map(l -> Arrays.stream(l.split("\t| {3,}"))
                .map(c -> c.replaceAll("[\\s\\u00a0]+", " ").trim()).filter(c -> !c.isEmpty()).toList())
                .filter(l -> !l.isEmpty()).toList());
    }

    public String cell(int line, int column) {
        return line < lines.size() && column < lines.get(line).size() ? lines.get(line).get(column) : null;
    }
}

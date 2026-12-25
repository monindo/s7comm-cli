package com.monindo.protocol.s7comm.cli.output;

import java.util.ArrayList;
import java.util.List;

/**
 * Text in columns, for a person. Each cell is escaped with {@link Text#escape(String)}, so that text from a device
 * cannot control the terminal. Columns are left-aligned and separated by two spaces. Not thread-safe.
 */
public final class Table {

    private final List<String> header;
    private final List<List<String>> rows = new ArrayList<>();

    /**
     * Makes a table.
     *
     * @param header the column names
     */
    public Table(String... header) {
        this.header = List.of(header);
    }

    /**
     * Adds a row. A missing cell is empty; {@code null} is empty.
     *
     * @param cells the cells, in the order of the header
     * @return this table
     */
    public Table row(Object... cells) {
        List<String> r = new ArrayList<>(header.size());
        for (int i = 0; i < header.size(); i++) {
            Object c = i < cells.length ? cells[i] : null;
            r.add(Text.escape(c == null ? "" : c.toString()));
        }
        rows.add(r);
        return this;
    }

    /** The number of rows. */
    public int size() {
        return rows.size();
    }

    /** The table as text, one line for each row after the header, each line with a line separator. */
    public String render() {
        int[] width = new int[header.size()];
        for (int i = 0; i < header.size(); i++) {
            width[i] = header.get(i).length();
        }
        for (List<String> r : rows) {
            for (int i = 0; i < r.size(); i++) {
                width[i] = Math.max(width[i], r.get(i).codePointCount(0, r.get(i).length()));
            }
        }
        StringBuilder sb = new StringBuilder();
        line(sb, header, width);
        for (List<String> r : rows) {
            line(sb, r, width);
        }
        return sb.toString();
    }

    private static void line(StringBuilder sb, List<String> cells, int[] width) {
        StringBuilder l = new StringBuilder();
        for (int i = 0; i < cells.size(); i++) {
            String c = cells.get(i);
            l.append(c);
            if (i < cells.size() - 1) {
                l.append(" ".repeat(width[i] - c.codePointCount(0, c.length()) + 2));
            }
        }
        sb.append(l.toString().stripTrailing()).append(System.lineSeparator());
    }
}

package com.monindo.protocol.s7comm.cli.serve;

import com.monindo.protocol.s7comm.S7Area;
import com.monindo.protocol.s7comm.S7Type;
import com.monindo.protocol.s7comm.server.plus.SymbolMemory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The memory of a simulated CPU from a list of variables. Not thread-safe. */
public final class SymbolTree {

    private static final Pattern PART = Pattern.compile("(?:\"([^\"]+)\"|([^\".\\[\\]]+))(\\.|$)");

    /** A structure has members, and a variable has an entry. */
    private static final class Node {

        private final Map<String, Node> members = new LinkedHashMap<>();
        private Place.Variable leaf;
    }

    private final Node root = new Node();
    private final Consumer<String> note;

    /**
     * An empty memory.
     *
     * @param note takes the name of each variable that the memory cannot have
     */
    public SymbolTree(Consumer<String> note) {
        this.note = note;
    }

    /** The parts of a name, or an empty list for an element of an array of structures. */
    static List<String> parts(String name) {
        List<String> parts = new ArrayList<>();
        Matcher m = PART.matcher(name);
        int at = 0;
        while (at < name.length()) {
            if (!m.find(at) || m.start() != at) {
                return List.of();
            }
            parts.add(m.group(1) != null ? m.group(1) : m.group(2));
            at = m.end();
        }
        return name.endsWith(".") ? List.of() : parts;
    }

    private boolean put(Place.Variable e) {
        List<String> parts = parts(e.name());
        Node n = root;
        for (String p : parts) {
            if (n.leaf != null) {
                return false;
            }
            n = n.members.computeIfAbsent(p, k -> new Node());
        }
        if (parts.isEmpty() || n.leaf != null || !n.members.isEmpty()) {
            return false;
        }
        n.leaf = e;
        return true;
    }

    /**
     * Builds the memory. The first data block gets the number 1. An array starts at the index 0.
     *
     * @param variables the variables
     * @throws IllegalArgumentException if a type or a length is not possible
     */
    public SymbolMemory memory(List<Place.Variable> variables) {
        for (Place.Variable e : variables) {
            if (!put(e)) {
                note.accept(e.name());
            }
        }
        SymbolMemory.Builder b = SymbolMemory.builder();
        Map<String, Node> tags = new LinkedHashMap<>();
        int number = 0;
        for (Map.Entry<String, Node> e : root.members.entrySet()) {
            if (e.getValue().leaf != null) {
                tags.put(e.getKey(), e.getValue());
            } else {
                b.dataBlock(++number, e.getKey(), m -> add(m, e.getValue().members));
            }
        }
        if (!tags.isEmpty()) {
            b.tags(S7Area.MARKERS, m -> add(m, tags));
        }
        return b.build();
    }

    private static void add(SymbolMemory.Members m, Map<String, Node> nodes) {
        nodes.forEach((name, n) -> {
            if (n.leaf == null) {
                m.structure(name, inner -> add(inner, n.members));
                return;
            }
            S7Type type = n.leaf.type();
            int count = n.leaf.count();
            boolean text = type == S7Type.STRING || type == S7Type.WSTRING;
            if (text && count > 1) {
                m.texts(name, type, n.leaf.length(), 0, count - 1);
            } else if (text) {
                m.text(name, type, n.leaf.length());
            } else if (count > 1) {
                m.array(name, type, 0, count - 1);
            } else {
                m.variable(name, type);
            }
        });
    }
}

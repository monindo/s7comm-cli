package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.output.Table;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The differences between two snapshots. */
final class Comparison {

    private final Table table = new Table("CHANGE", "NAME", "BEFORE", "AFTER");
    private final List<Object> changes = new ArrayList<>();
    private int failed;

    Comparison(Snapshot a, Snapshot b) {
        a.identity().forEach((k, v) -> {
            if (!Objects.equals(v, b.identity().get(k))) {
                add("identity", k, v, b.identity().get(k));
            }
        });
        Map<String, Snapshot.Entry> after = new LinkedHashMap<>();
        b.values().forEach(v -> after.put(v.what(), v));
        for (Snapshot.Entry v : a.values()) {
            Snapshot.Entry w = after.remove(v.what());
            if (w == null) {
                add("removed", v.label(), v.value(), null);
            } else if (v.error() != null || w.error() != null) {
                failed++;
                add("not read", v.label(), v.error() != null ? v.error() : v.value(),
                        w.error() != null ? w.error() : w.value());
            } else if (!v.typed().equals(w.typed())) {
                compare(v.label(), v.value(), w.value());
            }
        }
        after.values().forEach(w -> add("added", w.label(), null, w.value()));
    }

    Table table() {
        return table;
    }

    List<Object> changes() {
        return changes;
    }

    /** How many values one of the snapshots does not have. */
    int failed() {
        return failed;
    }

    /** One line for each element of an array that is another one. */
    private void compare(String name, Object before, Object after) {
        if (before instanceof List<?> x && after instanceof List<?> y && x.size() == y.size()) {
            for (int i = 0; i < x.size(); i++) {
                if (!String.valueOf(x.get(i)).equals(String.valueOf(y.get(i)))) {
                    add("value", name + " #" + i, x.get(i), y.get(i));
                }
            }
        } else {
            add("value", name, before, after);
        }
    }

    private void add(String change, String name, Object before, Object after) {
        table.row(change, name, before, after);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("change", change);
        m.put("name", name);
        m.put("before", before);
        m.put("after", after);
        changes.add(m);
    }
}

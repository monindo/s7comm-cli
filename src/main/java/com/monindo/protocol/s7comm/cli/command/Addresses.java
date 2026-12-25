package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.S7Exception;
import com.monindo.protocol.s7comm.S7ItemException;
import com.monindo.protocol.s7comm.cli.ValueText;
import com.monindo.protocol.s7comm.client.ReadResult;
import java.util.LinkedHashMap;
import java.util.Map;

/** Results of reads as rows. */
final class Addresses {

    private Addresses() {
    }

    static String error(ReadResult r) {
        S7Exception e = r.failure().orElseThrow();
        return e instanceof S7ItemException i ? i.returnCode().toString() : String.valueOf(e.getMessage());
    }

    /** The name of an address in the site profile, or {@code null}. */
    static String name(Target target, String given) {
        return target.addresses().containsKey(given) ? given : null;
    }

    static Map<String, Object> json(String name, ReadResult r) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (name != null) {
            m.put("name", name);
        }
        m.put("address", r.address().toString());
        m.put("type", r.address().type().toString());
        if (r.isSuccess()) {
            m.put("value", ValueText.json(r.address(), r.value()));
        } else {
            m.put("error", error(r));
        }
        return m;
    }

    static String text(ReadResult r) {
        return r.isSuccess() ? ValueText.text(r.address(), r.value()) : "error: " + error(r);
    }
}

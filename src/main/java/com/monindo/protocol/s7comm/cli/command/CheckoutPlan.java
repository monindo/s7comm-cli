package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.config.Fields;
import com.monindo.protocol.s7comm.cli.config.Limits;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.cli.output.Text;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A plan of {@code s7 checkout}.
 *
 * @param title the title of the reports
 * @param steps the steps, in their order
 */
record CheckoutPlan(String title, List<Step> steps) {

    static final String SCHEMA = "s7comm-checkout/1";

    /**
     * One step.
     *
     * @param name    its name in the reports
     * @param cpu     the CPU, by its name in the site profile or by its address
     * @param byName  whether the step uses names of variables, over S7comm-plus
     * @param write   what it writes first
     * @param value   the words of the value that it writes
     * @param restore whether it writes the value before back at the end
     * @param read    what it reads then
     * @param equals  the words of the expected value
     * @param min     the smallest expected number
     * @param max     the largest expected number
     * @param within  how long it waits for the expected value
     */
    record Step(String name, String cpu, boolean byName, Optional<String> write, List<String> value, boolean restore,
            Optional<String> read, Optional<List<String>> equals, Optional<Double> min, Optional<Double> max,
            Duration within) {

        private static Step of(Fields f) {
            Step s = new Step(f.need("name"), f.need("cpu"), f.flag("byName", false), f.text("write"),
                    f.words("value").orElse(List.of()), f.flag("restore", true), f.text("read"), f.words("equals"),
                    f.number("min"), f.number("max"),
                    f.duration("within", Duration.ZERO, Limits.CHECKOUT_WAIT).orElse(Duration.ZERO));
            f.end();
            if (s.write.isEmpty() && s.read.isEmpty()) {
                throw f.error("a step needs read or write");
            }
            if (s.write.isPresent() == s.value.isEmpty()) {
                throw f.error("write and value go together");
            }
            if (s.equals.isPresent() && (s.min.isPresent() || s.max.isPresent())) {
                throw f.error("equals goes without min and max");
            }
            if (s.read.isPresent() && !s.conditional()) {
                throw f.error("read needs equals, min or max");
            }
            return s;
        }

        boolean conditional() {
            return equals.isPresent() || min.isPresent() || max.isPresent();
        }
    }

    static CheckoutPlan load(Path file) {
        String at = Text.oneLine(file.toString());
        try {
            Fields f = new Fields("", JsonReader.readObject(SecureFiles.read(file, Limits.MAX_CONFIG_BYTES)));
            f.schema(SCHEMA);
            String title = f.text("title").orElse("checkout " + file.getFileName());
            List<Step> steps = new ArrayList<>();
            Set<String> names = new HashSet<>();
            for (Fields s : f.objects("steps")) {
                Step step = Step.of(s);
                if (!names.add(step.name())) {
                    throw s.error("two steps have the name " + step.name());
                }
                steps.add(step);
            }
            f.end();
            if (steps.isEmpty() || steps.size() > Limits.CHECKOUT_STEPS) {
                throw new IllegalArgumentException("steps must hold 1 to " + Limits.CHECKOUT_STEPS + " steps");
            }
            return new CheckoutPlan(title, List.copyOf(steps));
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, at + " cannot be read: " + SecureFiles.reason(e));
        } catch (JsonException | IllegalArgumentException e) {
            throw new CliException(ExitCode.USAGE, at + ": " + Text.oneLine(e.getMessage()));
        }
    }
}

package com.monindo.protocol.s7comm.cli.serve;

import com.monindo.protocol.s7comm.S7Address;
import com.monindo.protocol.s7comm.S7Type;
import java.util.regex.Pattern;

/** Where a value is in the simulated CPU: an address of S7comm, or a variable of S7comm-plus. */
public sealed interface Place {

    /** The type of the value. */
    S7Type type();

    /** The number of elements. */
    int count();

    /**
     * An address.
     *
     * @param address the address with its type
     */
    record Address(S7Address address) implements Place {

        @Override
        public S7Type type() {
            return address.type();
        }

        @Override
        public int count() {
            return address.count();
        }

        @Override
        public String toString() {
            return address.toString();
        }
    }

    /**
     * A variable.
     *
     * @param name   its name, for example {@code Tank.level}
     * @param type   the type
     * @param length the longest text, or 0 for another type
     * @param count  the number of elements
     */
    record Variable(String name, S7Type type, int length, int count) implements Place {

        private static final int TEXT = 80;
        private static final Pattern NUMBER = Pattern.compile("[0-9]{1,5}\\]");

        /** A variable from its name and a type such as {@code INT[3]} or {@code STRING[20]}. */
        static Variable of(String name, String type) {
            if (SymbolTree.parts(name).isEmpty()) {
                throw new IllegalArgumentException("not the name of a variable: " + name + ". An array is one value, without an index");
            }
            String[] words = type.split("\\[", -1);
            S7Type t;
            int[] numbers = new int[words.length - 1];
            try {
                t = S7Type.valueOf(words[0]);
                for (int i = 1; i < words.length; i++) {
                    if (!NUMBER.matcher(words[i]).matches()) {
                        throw new IllegalArgumentException("not a number: " + words[i]);
                    }
                    numbers[i - 1] = Integer.parseInt(words[i].substring(0, words[i].length() - 1));
                }
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("not a type: " + type, e);
            }
            boolean text = t == S7Type.STRING || t == S7Type.WSTRING;
            if (numbers.length > (text ? 2 : 1)) {
                throw new IllegalArgumentException("only a text has a length and a number of elements: " + type);
            }
            int length = !text ? 0 : numbers.length == 0 ? TEXT : numbers[0];
            int count = numbers.length == (text ? 2 : 1) ? numbers[numbers.length - 1] : 1;
            if (count < 1) {
                throw new IllegalArgumentException("an array needs one element or more: " + type);
            }
            return new Variable(name, t, length, count);
        }

        @Override
        public String toString() {
            return name + ":" + type + (length > 0 ? "[" + length + "]" : "") + (count > 1 ? "[" + count + "]" : "");
        }
    }
}

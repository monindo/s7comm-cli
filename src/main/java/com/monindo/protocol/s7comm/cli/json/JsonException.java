package com.monindo.protocol.s7comm.cli.json;

/** JSON text that {@link JsonReader} refuses: not valid, or over a bound. The message holds no text of the input. */
public final class JsonException extends Exception {

    private static final long serialVersionUID = 1L;

    private final int offset;

    /**
     * Makes the failure.
     *
     * @param reason what is wrong, without text of the input
     * @param offset the character offset in the input where the reader stopped, 0 or more
     */
    public JsonException(String reason, int offset) {
        super(reason + " at character " + offset);
        this.offset = offset;
    }

    /** The character offset in the input where the reader stopped. */
    public int offset() {
        return offset;
    }
}

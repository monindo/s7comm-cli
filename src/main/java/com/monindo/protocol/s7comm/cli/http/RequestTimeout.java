package com.monindo.protocol.s7comm.cli.http;

/**
 * The longest time that a client of the HTTP servers of the command may take to send one request. They have
 * few threads: without this bound, some clients that stop in the middle of a request block every other one.
 * The time of the answer has no bound, because a command of the page can run for minutes.
 */
public final class RequestTimeout {

    /** The time for one request, headers and body, in seconds. */
    public static final int SECONDS = 10;

    /** The setting of the JDK. The JDK reads it once, when the first HTTP server is made. */
    static final String PROPERTY = "sun.net.httpserver.maxReqTime";

    private RequestTimeout() {
    }

    /** Sets the bound, unless the user gave another one with {@code -D}. Call it before each server is made. */
    public static void apply() {
        if (System.getProperty(PROPERTY) == null) {
            System.setProperty(PROPERTY, Integer.toString(SECONDS));
        }
    }
}

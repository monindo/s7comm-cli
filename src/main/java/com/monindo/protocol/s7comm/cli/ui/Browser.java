package com.monindo.protocol.s7comm.cli.ui;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Opens the page in the default browser. Other users of the computer can list the arguments of a process, and the address of
 * the page holds the key of the session: the program gets only the name of a private file, which leads to the page.
 */
public final class Browser {

    /** The name of the file. It is fixed, so no argument of the program varies. */
    static final String FILE = "open.html";

    private Browser() {
    }

    /**
     * The program for an operating system. No shell runs.
     *
     * @param os the name of the operating system, as {@code os.name} gives it
     * @param directory the directory of {@value #FILE}
     */
    static ProcessBuilder program(String os, Path directory) {
        String name = os.toLowerCase(Locale.ROOT);
        ProcessBuilder program;
        if (name.startsWith("mac")) {
            program = new ProcessBuilder("/usr/bin/open", FILE);
        } else if (name.startsWith("windows")) {
            program = new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", FILE);
        } else {
            program = new ProcessBuilder("xdg-open", FILE);
        }
        // A browser that starts here can run for days: it does not get the password of a CPU.
        program.environment().remove("S7_PASSWORD");
        return program.directory(directory.toFile()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
    }

    /**
     * Opens {@value #FILE} of a directory. It does not wait for the browser.
     *
     * @param directory the directory
     * @return whether the program started
     */
    public static boolean open(Path directory) {
        try {
            program(System.getProperty("os.name", ""), directory).start().getOutputStream().close();
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}

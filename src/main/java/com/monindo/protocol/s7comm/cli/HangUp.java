package com.monindo.protocol.s7comm.cli;

import java.lang.reflect.Proxy;

/**
 * SIGHUP, for the reload of {@code serve}: the one class that uses {@code sun.misc.Signal} of the module
 * {@code jdk.unsupported}. The JDK has no supported API for it; {@code --watch-config} is the supported way to
 * reload. The class is reached by reflection: the compiler warns about each direct use of it, and that warning cannot
 * be suppressed.
 */
public final class HangUp {

    private HangUp() {
    }

    /**
     * Runs an action at each SIGHUP, on a thread of the JDK.
     *
     * @param action the action; it must return soon
     * @return {@code true} when the handler is installed; {@code false} where the system has no SIGHUP (Windows) or
     *         the JDK has no {@code sun.misc.Signal}
     */
    public static boolean handle(Runnable action) {
        try {
            Class<?> signal = Class.forName("sun.misc.Signal");
            Class<?> handler = Class.forName("sun.misc.SignalHandler");
            Object hup = signal.getConstructor(String.class).newInstance("HUP");
            Object proxy = Proxy.newProxyInstance(HangUp.class.getClassLoader(), new Class<?>[] {handler},
                    (self, method, args) -> switch (method.getName()) {
                        case "handle" -> {
                            action.run();
                            yield null;
                        }
                        case "hashCode" -> System.identityHashCode(self);
                        case "equals" -> args != null && args.length == 1 && self == args[0];
                        case "toString" -> "s7 serve: reload on SIGHUP";
                        default -> null;
                    });
            signal.getMethod("handle", signal, handler).invoke(null, hup, proxy);
            return true;
        } catch (ReflectiveOperationException | IllegalArgumentException | LinkageError e) {
            return false;
        }
    }
}

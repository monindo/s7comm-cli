/** The {@code s7} command. The module exports no package. The command classes are open to picocli only. */
module com.monindo.protocol.s7comm.cli {
    requires com.monindo.protocol.s7comm.client;
    requires com.monindo.protocol.s7comm.server;
    requires info.picocli;
    requires java.logging;
    requires java.net.http;
    requires jdk.httpserver;
    requires jdk.unsupported;

    opens com.monindo.protocol.s7comm.cli to info.picocli;
    opens com.monindo.protocol.s7comm.cli.command to info.picocli;
}

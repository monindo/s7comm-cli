package com.monindo.protocol.s7comm.cli;

import com.monindo.protocol.s7comm.cli.command.AuditCommand;
import com.monindo.protocol.s7comm.cli.command.BlocksCommand;
import com.monindo.protocol.s7comm.cli.command.CheckoutCommand;
import com.monindo.protocol.s7comm.cli.command.ClockCommand;
import com.monindo.protocol.s7comm.cli.command.CpuCommand;
import com.monindo.protocol.s7comm.cli.command.DescribeCommand;
import com.monindo.protocol.s7comm.cli.command.DiffCommand;
import com.monindo.protocol.s7comm.cli.command.DoctorCommand;
import com.monindo.protocol.s7comm.cli.command.InfoCommand;
import com.monindo.protocol.s7comm.cli.command.McpCommand;
import com.monindo.protocol.s7comm.cli.command.PlusCommands;
import com.monindo.protocol.s7comm.cli.command.ProbeCommand;
import com.monindo.protocol.s7comm.cli.command.ProbeWriteCommand;
import com.monindo.protocol.s7comm.cli.command.ReadCommand;
import com.monindo.protocol.s7comm.cli.command.ServeCommand;
import com.monindo.protocol.s7comm.cli.command.SimCommand;
import com.monindo.protocol.s7comm.cli.command.SiteCommands;
import com.monindo.protocol.s7comm.cli.command.SkillsCommands;
import com.monindo.protocol.s7comm.cli.command.SlotsCommand;
import com.monindo.protocol.s7comm.cli.command.SnapshotCommand;
import com.monindo.protocol.s7comm.cli.command.SurveyCommand;
import com.monindo.protocol.s7comm.cli.command.UiCommand;
import com.monindo.protocol.s7comm.cli.command.UndoCommand;
import com.monindo.protocol.s7comm.cli.command.UploadCommand;
import com.monindo.protocol.s7comm.cli.command.VersionCommand;
import com.monindo.protocol.s7comm.cli.command.WatchCommand;
import com.monindo.protocol.s7comm.cli.command.WriteCommand;
import com.monindo.protocol.s7comm.cli.output.Text;
import com.monindo.protocol.s7comm.cli.ui.Browser;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import picocli.CommandLine;

/** The entry point of the {@code s7} command. */
public final class Main {

    private Main() {
    }

    /** Runs one command and exits with its exit code. This is the only call of {@code System.exit}. */
    public static void main(String[] args) {
        java.io.Console terminal = System.console();
        PrintWriter out = writer(System.out);
        PrintWriter err = writer(System.err);
        int code = run(Console.of(out, err, terminal != null, question -> {
            String answer = terminal == null ? null : terminal.readLine("%s [y/N] ", question);
            return answer == null ? Optional.empty()
                    : Optional.of(answer.strip().toLowerCase(Locale.ROOT).matches("y|yes"));
        }, () -> System.in, System.getenv()).withBrowser(Browser::open), out, err, args);
        out.flush();
        err.flush();
        System.exit(code);
    }

    private static PrintWriter writer(PrintStream stream) {
        return new PrintWriter(new OutputStreamWriter(stream, stream.charset()), true);
    }

    /**
     * Runs one command, and returns its exit code.
     *
     * @param console where the run writes, asks and finds its settings
     * @param out     the same standard output, for the texts of help
     * @param err     the same standard error, for the mistakes of the command line
     * @param args    the arguments of the command line
     */
    public static int run(Console console, PrintWriter out, PrintWriter err, String... args) {
        return run(console, out, err, cause -> { }, args);
    }

    /**
     * Runs one command, tells why it failed, and returns its exit code.
     *
     * @param console where the run writes, asks and finds its settings
     * @param out     the same standard output, for the texts of help
     * @param err     the same standard error, for the mistakes of the command line
     * @param failed  takes the failure that ends the command, after its message is written
     * @param args    the arguments of the command line
     */
    public static int run(Console console, PrintWriter out, PrintWriter err, Consumer<Throwable> failed, String... args) {
        CommandLine root = new CommandLine(new RootCommand());
        for (Object c : new Object[] {new ProbeCommand(console), new ProbeWriteCommand(console),
            new SlotsCommand(console), new InfoCommand(console), new ReadCommand(console),
            new WriteCommand(console), new WatchCommand(console), new ClockCommand(console), new BlocksCommand(console),
            new UploadCommand(console), new CpuCommand(console), new SnapshotCommand(console),
            new DiffCommand(console), new UndoCommand(console), new AuditCommand(console),
            new SurveyCommand(console), new CheckoutCommand(console), new SimCommand(console), new ServeCommand(console),
            new UiCommand(console), new McpCommand(console), new DoctorCommand(console), new DescribeCommand(console),
            new VersionCommand(console)}) {
            root.addSubcommand(c);
        }
        root.addSubcommand(PlusCommands.create(console));
        root.addSubcommand(SiteCommands.create(console));
        root.addSubcommand(SkillsCommands.create(console));
        root.addSubcommand("completion", new CommandLine(new picocli.AutoComplete.GenerateCompletion()));
        root.setExpandAtFiles(false); // An argument never names a file of arguments.
        root.setCaseInsensitiveEnumValuesAllowed(true);
        root.setOut(out);
        root.setErr(err);
        root.setParameterExceptionHandler((e, a) -> {
            err.println("s7: " + Text.oneLine(e.getMessage()));
            err.println("Try: " + e.getCommandLine().getCommandSpec().qualifiedName() + " --help");
            return ExitCode.USAGE.code();
        });
        root.setExecutionExceptionHandler((e, c, r) -> {
            Throwable cause = e instanceof CompletionException && e.getCause() != null ? e.getCause() : e;
            err.println("s7: " + Text.oneLine(cause.getMessage() == null ? cause.toString()
                    : cause.getMessage()));
            failed.accept(cause);
            return ExitCode.of(cause).code();
        });
        return root.execute(args);
    }
}

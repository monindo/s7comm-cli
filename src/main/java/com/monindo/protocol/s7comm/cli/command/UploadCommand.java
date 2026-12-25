package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.BlockType;
import com.monindo.protocol.s7comm.S7Data;
import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.client.S7Client;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code s7 upload}. */
@Command(name = "upload", description = "Copy a block of a CPU into a new file, in the format of the CPU. It never replaces a "
        + "file.")
public final class UploadCommand extends CpuTarget {

    private static final Pattern BLOCK = Pattern.compile("(OB|DB|SDB|FC|SFC|FB|SFB)([0-9]{1,5})");

    @Parameters(index = "1", paramLabel = "BLOCK", description = "The block, for example DB1 or FC10.")
    private String block;

    @Parameters(index = "2", paramLabel = "FILE", description = "The new file.")
    private Path file;

    /** Makes the command. */
    public UploadCommand(Console console) {
        super(console);
    }

    @Override
    int run(S7Client client) throws IOException {
        Matcher m = BLOCK.matcher(block.toUpperCase(Locale.ROOT));
        if (!m.matches()) {
            throw new CliException(ExitCode.USAGE, "not a block: " + block + "; examples: DB1, FC10");
        }
        if (Files.exists(file)) {
            throw new CliException(ExitCode.USAGE, "the file exists: " + file);
        }
        S7Data octets = await(client.uploadBlock(BlockType.valueOf(m.group(1)), Integer.parseInt(m.group(2))));
        try {
            Files.write(file, octets.bytes(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (FileAlreadyExistsException e) {
            throw new CliException(ExitCode.USAGE, "the file exists: " + file);
        }
        Map<String, Object> d = document("upload");
        d.put("host", host());
        d.put("block", m.group());
        d.put("octets", octets.length());
        d.put("file", file.toString());
        emit(new Table("BLOCK", "OCTETS", "FILE").row(m.group(), octets.length(), file), d);
        return ExitCode.SUCCESS.code();
    }
}

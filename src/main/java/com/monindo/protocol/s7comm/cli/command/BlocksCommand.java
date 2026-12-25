package com.monindo.protocol.s7comm.cli.command;

import com.monindo.protocol.s7comm.BlockEntry;
import com.monindo.protocol.s7comm.BlockType;
import com.monindo.protocol.s7comm.cli.Console;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.output.Table;
import com.monindo.protocol.s7comm.client.S7Client;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code s7 blocks}. */
@Command(name = "blocks", description = "List the blocks of a CPU.")
public final class BlocksCommand extends CpuTarget {

    @Option(names = "--block-type", paramLabel = "TYPE", description = "Only one type: ob, db, sdb, fc, sfc, fb or sfb. "
            + "Default: every type that the CPU has.")
    private BlockType only;

    /** Makes the command. */
    public BlocksCommand(Console console) {
        super(console);
    }

    @Override
    int run(S7Client client) {
        List<BlockType> types = only != null ? List.of(only) : await(client.countBlocks()).entrySet().stream()
                .filter(e -> e.getValue() > 0).map(Map.Entry::getKey).sorted().toList();
        Table table = new Table("BLOCK", "LANGUAGE");
        List<Object> blocks = new ArrayList<>();
        for (BlockType type : types) {
            for (BlockEntry b : await(client.listBlocks(type))) {
                table.row(type.name() + b.number(), b.languageName());
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("type", type.name());
                m.put("number", b.number());
                m.put("language", b.languageName());
                blocks.add(m);
            }
        }
        Map<String, Object> d = document("blocks");
        d.put("host", host());
        d.put("blocks", blocks);
        emit(table, d);
        return ExitCode.SUCCESS.code();
    }
}

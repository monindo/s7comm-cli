package com.monindo.protocol.s7comm.cli.serve;

import com.monindo.protocol.s7comm.cli.CliException;
import com.monindo.protocol.s7comm.cli.ExitCode;
import com.monindo.protocol.s7comm.cli.config.Fields;
import com.monindo.protocol.s7comm.cli.config.SecureFiles;
import com.monindo.protocol.s7comm.cli.json.Json;
import com.monindo.protocol.s7comm.cli.json.JsonException;
import com.monindo.protocol.s7comm.cli.json.JsonReader;
import com.monindo.protocol.s7comm.server.plus.S7PlusServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The key and the certificate of a CPU with names. They stay the same when the configuration loads again and, in the state
 * directory, when the command starts again: clients trust one certificate.
 */
public final class KeptCertificate {

    private static final String SCHEMA = "s7comm-cli/serve-certificate/1";
    private static final int MAX_OCTETS = 1 << 16;
    private static final int PASSWORD = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private KeyStore store;
    private String password;
    /** The file that has the current certificate, if one has it. */
    private Path saved;

    /** Gives the certificate to a server. */
    synchronized void give(S7PlusServer.Builder b, Optional<Path> stateDir) {
        Optional<Path> file = stateDir.map(d -> d.resolve("certificate.json"));
        try {
            if (file.isPresent() && !file.get().equals(saved) && Files.exists(file.get())) {
                load(file.get());
            }
            if (store == null) {
                byte[] random = new byte[PASSWORD];
                RANDOM.nextBytes(random);
                password = HexFormat.of().formatHex(random);
                store = S7PlusServer.selfSignedCertificate("s7-serve", password.toCharArray());
            }
            if (file.isPresent() && !file.get().equals(saved)) {
                save(file.get());
            }
        } catch (IOException e) {
            throw wrong(file, SecureFiles.reason(e));
        } catch (GeneralSecurityException | JsonException | IllegalArgumentException e) {
            throw wrong(file, "it is damaged");
        }
        b.certificate(store, password.toCharArray());
    }

    private static CliException wrong(Optional<Path> file, String why) {
        return new CliException(ExitCode.USAGE, "the kept certificate " + file.map(Path::toString).orElse("") + " cannot be used: "
                + why + ". Correct the file, or delete it to make a new certificate");
    }

    private void load(Path file) throws IOException, GeneralSecurityException, JsonException {
        Fields f = new Fields("", JsonReader.readObject(SecureFiles.read(file, MAX_OCTETS)));
        f.schema(SCHEMA);
        String word = f.need("password");
        KeyStore k = KeyStore.getInstance("PKCS12");
        k.load(new ByteArrayInputStream(Base64.getDecoder().decode(f.need("store"))), word.toCharArray());
        store = k;
        password = word;
        saved = file;
    }

    private void save(Path file) throws IOException, GeneralSecurityException {
        ByteArrayOutputStream octets = new ByteArrayOutputStream();
        store.store(octets, password.toCharArray());
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("schema", SCHEMA);
        d.put("password", password);
        d.put("store", Base64.getEncoder().encodeToString(octets.toByteArray()));
        SecureFiles.write(file, Json.write(d, true) + "\n");
        saved = file;
    }
}

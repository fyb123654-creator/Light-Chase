package com.lightchase.network;

import com.google.gson.JsonParser;
import com.lightchase.contracts.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;
import javax.tools.ToolProvider;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

/** Validates the shared v2 JSON fixtures in docs/development/fixtures/v2 and ClientGateway signatures. */
public class DocumentedProtocolTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void allSharedV2WireFixturesPassDirectionalCodecAndRoundTrip() throws Exception {
        String root = System.getProperty("lightchase.repoRoot");
        assertNotNull("Gradle must supply lightchase.repoRoot", root);
        Path dir = Paths.get(root, "docs/development/fixtures/v2");
        assertTrue(Files.isDirectory(dir));

        Set<String> clientTypes = new HashSet<>(Arrays.asList(
                "HELLO", "JOIN_ROOM", "SELECT_ROLE", "SET_READY", "INPUT", "USE_ITEM",
                "HEARTBEAT", "LEAVE_ROOM", "RETURN_LOBBY", "RESULT_ACK"));
        WireCodec codec = new WireCodec();
        Set<String> seenTypes = new TreeSet<>();
        int count = 0;
        try (Stream<Path> files = Files.list(dir)) {
            List<Path> sorted = files.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .filter(p -> !p.getFileName().toString().equals("scenario-expectations.json"))
                    .sorted()
                    .toList();
            for (Path file : sorted) {
                count++;
                String json = Files.readString(file, StandardCharsets.UTF_8);
                WireCodec.Message msg = codec.decode(json);
                assertEquals(Protocol.VERSION, msg.v);
                seenTypes.add(msg.type);
                if (clientTypes.contains(msg.type)) {
                    codec.decodeClient(json);
                } else {
                    codec.decodeServer(json);
                    if ("SNAPSHOT".equals(msg.type)) {
                        PlayerView view = codec.body(msg, PlayerView.class);
                        String reencoded = codec.encode("SNAPSHOT", msg.seq, msg.requestId, msg.matchId, view);
                        assertEquals(msg.body, JsonParser.parseString(reencoded).getAsJsonObject().getAsJsonObject("body"));
                    } else if ("ACTION_RESULT".equals(msg.type)) {
                        ActionResult res = codec.body(msg, ActionResult.class);
                        String reencoded = codec.encode("ACTION_RESULT", msg.seq, msg.requestId, msg.matchId, res);
                        assertEquals(msg.body, JsonParser.parseString(reencoded).getAsJsonObject().getAsJsonObject("body"));
                    } else if ("PUBLIC_EVENT".equals(msg.type)) {
                        PublicEvent ev = codec.body(msg, PublicEvent.class);
                        String reencoded = codec.encode("PUBLIC_EVENT", msg.seq, msg.requestId, msg.matchId, ev);
                        assertEquals(msg.body, JsonParser.parseString(reencoded).getAsJsonObject().getAsJsonObject("body"));
                    }
                }
            }
        }
        assertEquals(15, count);
        assertTrue(seenTypes.containsAll(Arrays.asList("INPUT", "USE_ITEM", "ACTION_RESULT", "PUBLIC_EVENT", "SNAPSHOT")));
    }

    @Test
    public void documentedV2GatewayCallsCompileAgainstCurrentContracts() throws Exception {
        String source = "import com.lightchase.contracts.*;\n"
                + "class DocumentedV2Calls {\n"
                + "  void sample(ClientGateway gateway, double moveX, double moveY, Double aimRad, boolean held, boolean drop) {\n"
                + "    gateway.submitInput(new InputFrame(moveX, moveY, aimRad, held, drop));\n"
                + "    gateway.useItem(0, \"S1\");\n"
                + "  }\n"
                + "}\n";
        Path file = temporary.newFile("DocumentedV2Calls.java").toPath();
        Files.writeString(file, source, StandardCharsets.UTF_8);
        String contractClasses = Paths.get(ClientGateway.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
        assertNotNull(ToolProvider.getSystemJavaCompiler());
        int exit = ToolProvider.getSystemJavaCompiler().run(
                null, diagnostics, diagnostics, "-encoding", "UTF-8", "-classpath", contractClasses,
                "-d", temporary.getRoot().toString(), file.toString());
        assertEquals(diagnostics.toString(StandardCharsets.UTF_8), 0, exit);
    }
}

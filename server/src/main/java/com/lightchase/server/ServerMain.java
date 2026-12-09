package com.lightchase.server;

import com.lightchase.contracts.Protocol;
import com.lightchase.contracts.field.FieldGeometryService;
import com.lightchase.contracts.field.FieldMatchEngineFactory;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.contracts.field.ModeProtocol;
import com.lightchase.data.DataFiles;
import com.lightchase.data.FieldDataFiles;
import com.lightchase.game.field.DefaultFieldGeometryService;
import com.lightchase.game.field.DefaultFieldMatchEngineFactory;
import java.net.InetSocketAddress;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The single production entrypoint for the Light Chase server.
 *
 * <p>One {@link LobbyServer} instance listens on one port and serves both existing protocol
 * families: legacy classic clients ({@link Protocol#VERSION}) and dual-mode FIELD clients
 * ({@link ModeProtocol#VERSION}). The protocol family is negotiated per connection from the
 * first frame, so no build-time or port-level choice between classic and field servers remains.
 *
 * <p>Field rules, geometry and the match-engine factory are wired directly (no reflection): the
 * server refuses to boot when the bundled field rules resource is missing or inconsistent.
 */
public final class ServerMain {
    private static final Logger log = LoggerFactory.getLogger(ServerMain.class);

    private ServerMain() {}

    public static void main(String[] args) throws Exception {
        int port = parsePort(args);
        DataFiles data = DataFiles.bundled();
        LobbyServer server = createServer(new InetSocketAddress("0.0.0.0", port));
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                log.info("Shutdown signal received (SIGINT/SIGTERM), gracefully shutting down LobbyServer...");
                server.shutdown();
                log.info("LobbyServer graceful shutdown complete.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("LobbyServer shutdown interrupted.");
            }
        }, "lightchase-shutdown-hook"));

        try {
            server.start();
            server.awaitStart();
        } catch (Exception ex) {
            try {
                server.shutdown();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                ex.addSuppressed(interrupted);
            }
            throw ex;
        }
        System.out.println("Light Chase v3 unified server listening on ws://0.0.0.0:" + server.getPort() + "/game");
        System.out.println("One port accepts classic protocol v" + Protocol.VERSION
                + " and dual-mode protocol v" + ModeProtocol.VERSION
                + " (CLASSIC + FIELD rooms); classic state and mode state replies follow each session's family.");
        System.out.println("V1 simulation/input, GAME_OVER retry, RESULT_ACK, RETURN_LOBBY rematch, backpressure, rate limiting, and diagnostic logging available.");
        System.out.println("Classic map: " + data.map.mapId
                + "; field rules tickRate=" + FieldDataFiles.bundledRules().tickRate()
                + "; connect both clients with the same map/rules resources.");
    }

    /**
     * Builds the unified production server (classic data + bundled field rules/geometry/engine).
     * Package-private so startup tests exercise exactly the same wiring without opening sockets.
     */
    static LobbyServer createServer(InetSocketAddress address) {
        DataFiles classicData = DataFiles.bundled();
        FieldRules fieldRules = FieldDataFiles.bundledRules();
        FieldGeometryService fieldGeometry = new DefaultFieldGeometryService();
        FieldMatchEngineFactory fieldEngineFactory = new DefaultFieldMatchEngineFactory();
        return LobbyServer.dualMode(address, classicData, fieldRules, fieldGeometry, fieldEngineFactory);
    }

    static int parsePort(String[] args) {
        return parsePort(args, System.getenv());
    }

    static int parsePort(String[] args, Map<String, String> env) {
        if (args != null && args.length > 1) {
            throw new IllegalArgumentException("Usage: server [port], port must be 1..65535");
        }
        if (args != null && args.length == 1) {
            int port;
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Usage: server [port], port must be an integer in 1..65535", ex);
            }
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("Usage: server [port], port must be 1..65535");
            }
            return port;
        }
        // No CLI argument: check PORT environment variable
        String envPort = env != null ? env.get("PORT") : null;
        if (envPort != null && !envPort.trim().isEmpty()) {
            int port;
            try {
                port = Integer.parseInt(envPort.trim());
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Usage: server [port] or PORT env var, port must be an integer in 1..65535 (PORT=" + envPort + ")", ex);
            }
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("Usage: server [port] or PORT env var, port must be 1..65535 (PORT=" + envPort + ")");
            }
            return port;
        }
        return 8080;
    }
}

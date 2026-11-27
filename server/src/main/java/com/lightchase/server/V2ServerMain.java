package com.lightchase.server;

import com.lightchase.data.V2DataFiles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;

public final class V2ServerMain {
    private static final Logger log = LoggerFactory.getLogger(V2ServerMain.class);

    public static void main(String[] args) throws Exception {
        int port = ServerMain.parsePort(args);
        V2DataFiles data = V2DataFiles.bundled();
        V2LobbyServer server = new V2LobbyServer(new InetSocketAddress("0.0.0.0", port), data);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                log.info("Shutdown signal received (SIGINT/SIGTERM), gracefully shutting down V2LobbyServer...");
                server.shutdown();
                log.info("V2LobbyServer graceful shutdown complete.");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("V2LobbyServer shutdown interrupted.");
            }
        }, "lightchase-v2-shutdown-hook"));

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

        System.out.println("Light Chase R3/v2 server listening on ws://0.0.0.0:" + server.getPort() + "/game");
        System.out.println("Protocol version: 2");
        System.out.println("Map: " + data.map.mapId() + " (extension-v2.json), portals: " + data.map.portals().size() + ", cards: " + data.map.cardSpawns().size());
        System.out.println("V2 simulation, independent aim, item slots, portals, public transit events, and rate limiting available.");
    }
}

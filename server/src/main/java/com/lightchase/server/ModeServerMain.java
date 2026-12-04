package com.lightchase.server;

import com.lightchase.contracts.field.FieldGeometryService;
import com.lightchase.contracts.field.FieldMatchEngineFactory;
import com.lightchase.contracts.field.FieldRules;
import com.lightchase.data.DataFiles;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** CLI entrypoint for the v3 dual-mode (CLASSIC + FIELD) lobby server. */
public final class ModeServerMain {
    private static final Logger log = LoggerFactory.getLogger(ModeServerMain.class);
    private static final String FIELD_DATA_CLASS = "com.lightchase.data.FieldDataFiles";
    private static final String FIELD_GEOMETRY_CLASS = "com.lightchase.game.field.DefaultFieldGeometryService";
    private static final String FIELD_ENGINE_CLASS = "com.lightchase.game.field.DefaultFieldMatchEngineFactory";

    private ModeServerMain() {}

    public static void main(String[] args) throws Exception {
        int port = ServerMain.parsePort(args);
        DataFiles classicData = DataFiles.bundled();
        FieldRules fieldRules = loadBundledRules();
        FieldGeometryService geometryService = instantiate(FIELD_GEOMETRY_CLASS, FieldGeometryService.class);
        FieldMatchEngineFactory engineFactory = instantiate(FIELD_ENGINE_CLASS, FieldMatchEngineFactory.class);

        LobbyServer server = LobbyServer.dualMode(
                new InetSocketAddress("0.0.0.0", port),
                classicData,
                fieldRules,
                geometryService,
                engineFactory);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                log.info("Shutdown signal received, gracefully shutting down dual-mode server...");
                server.shutdown();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("Dual-mode server shutdown interrupted.");
            }
        }, "lightchase-mode-shutdown-hook"));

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

        System.out.println("Light Chase v3 dual-mode server listening on ws://0.0.0.0:" + server.getPort() + "/game");
        System.out.println("Classic map: " + classicData.map.mapId + "; Field Chase rules tickRate=" + fieldRules.tickRate());
    }

    static FieldRules loadBundledRules() {
        try {
            Class<?> cls = Class.forName(FIELD_DATA_CLASS);
            Method method = cls.getMethod("bundledRules");
            Object result = method.invoke(null);
            if (!(result instanceof FieldRules rules)) {
                throw new IllegalStateException("FieldDataFiles.bundledRules() returned null or unexpected type");
            }
            return rules;
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException(
                    "Missing A-side field rules loader (" + FIELD_DATA_CLASS
                            + "). Wait for A4 (game-data/resources/rules/field-v1.json) before running ModeServerMain.",
                    ex);
        } catch (ReflectiveOperationException ex) {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            throw new IllegalStateException("Failed to load FieldRules via FieldDataFiles.bundledRules()", cause);
        }
    }

    static <T> T instantiate(String className, Class<T> expectedType) {
        try {
            Class<?> cls = Class.forName(className);
            return expectedType.cast(cls.getDeclaredConstructor().newInstance());
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException(
                    "Missing A-side field implementation (" + className
                            + "). Wait for A1/A2 before running ModeServerMain.",
                    ex);
        } catch (ReflectiveOperationException ex) {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            throw new IllegalStateException("Failed to instantiate " + className, cause);
        }
    }
}

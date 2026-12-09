package com.lightchase.server;

/**
 * Compatibility entrypoint for the former dual-mode server.
 *
 * @deprecated {@link ServerMain} now starts the unified dual-protocol server on one port, so the
 *     separate mode entrypoint is no longer needed. Retained only as an alias for scripts that
 *     still launch this main class; new launchers should use {@link ServerMain}. The
 *     {@code :server:runModeServer} Gradle task remains as the matching compatibility alias.
 */
@Deprecated
public final class ModeServerMain {

    private ModeServerMain() {}

    public static void main(String[] args) throws Exception {
        System.err.println("[DEPRECATED] ModeServerMain is an alias for ServerMain; "
                + "the unified server already accepts classic and dual-mode protocol families on one port.");
        ServerMain.main(args);
    }
}

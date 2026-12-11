package com.lightchase.server;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/** Room-owned state for synchronizing completed maps on the lobby logic thread. */
final class FieldSetupCoordinator {
    private final Set<String> confirmedPlayerIds = new HashSet<>();
    private String boundaryDrawerId;

    void assignBoundaryDrawer(String first, String second, Random random) {
        if (boundaryDrawerId == null) {
            boundaryDrawerId = random.nextBoolean() ? first : second;
        }
    }

    String boundaryDrawerId() {
        return boundaryDrawerId;
    }

    int confirmedCount() {
        return confirmedPlayerIds.size();
    }

    boolean setConfirmed(String playerId, boolean confirmed) {
        return confirmed ? confirmedPlayerIds.add(playerId) : confirmedPlayerIds.remove(playerId);
    }

    void clearConfirmations() {
        confirmedPlayerIds.clear();
    }

    void reset() {
        boundaryDrawerId = null;
        clearConfirmations();
    }
}

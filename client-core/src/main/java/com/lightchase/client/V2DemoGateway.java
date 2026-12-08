package com.lightchase.client;

import com.lightchase.contracts.ConnectionOptions;
import com.lightchase.contracts.ConnectionStatus;
import com.lightchase.contracts.ControlStatus;
import com.lightchase.contracts.GatewayError;
import com.lightchase.contracts.GroundMaterial;
import com.lightchase.contracts.MatchResult;
import com.lightchase.contracts.Role;
import com.lightchase.contracts.RoomPhase;
import com.lightchase.contracts.RoomPlayer;
import com.lightchase.contracts.RoomState;
import com.lightchase.contracts.SessionInfo;
import com.lightchase.contracts.SpawnPose;
import com.lightchase.contracts.v2.ActionState;
import com.lightchase.contracts.v2.ActionStatus;
import com.lightchase.contracts.v2.ActorPose;
import com.lightchase.contracts.v2.BeamView;
import com.lightchase.contracts.v2.CardInstance;
import com.lightchase.contracts.v2.ClientGateway;
import com.lightchase.contracts.v2.EffectType;
import com.lightchase.contracts.v2.EffectView;
import com.lightchase.contracts.v2.GatewayListener;
import com.lightchase.contracts.v2.GroundCard;
import com.lightchase.contracts.v2.GroundItem;
import com.lightchase.contracts.v2.InputFrame;
import com.lightchase.contracts.v2.InteractionBlock;
import com.lightchase.contracts.v2.InteractionView;
import com.lightchase.contracts.v2.ItemInstance;
import com.lightchase.contracts.v2.ItemType;
import com.lightchase.contracts.v2.Motion;
import com.lightchase.contracts.v2.PlayerView;
import com.lightchase.contracts.v2.PortalDefinition;
import com.lightchase.contracts.v2.PortalState;
import com.lightchase.contracts.v2.Position;
import com.lightchase.contracts.v2.ThiefPrivate;
import com.lightchase.contracts.v2.TransitView;
import com.lightchase.contracts.v2.VisibleOpponent;
import com.lightchase.data.V2DataFiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Scripted v2 gateway for the LOCAL DEMO button. It never talks to a socket and never applies the
 * rules; it only produces the same view shapes the real server does, on a fixed timeline, so the
 * page, the HUD, the item slots, the card slot, the portals and the transit orb can be seen (and
 * screenshotted) on a single device.
 */
final class V2DemoGateway implements ClientGateway {

    static final String MATCH_ID = "demo-v2-match";
    static final long COUNTDOWN_MS = 3000L;
    private static final long VIEW_INTERVAL_MS = 200L;
    static final long CARD_AT_MS = 3000L;
    static final long UNLOCK_AT_MS = 6000L;
    static final long TRANSIT_AT_MS = 8000L;
    static final long LAND_AT_MS = 9000L;

    private final V2DataFiles data = V2DataFiles.bundled();

    private GatewayListener listener;
    private Role role;
    private RoomPhase phase = RoomPhase.LOBBY;
    private boolean ready;
    private long elapsedMs;
    private long countdownAt;
    private long matchAt;
    private long tick;
    private long nextViewAt;
    private long actionId;
    private long transitSeq;
    private long revision;
    private Position landed;
    private boolean cardPicked;
    private boolean unlockedP2;

    private final List<ItemInstance> inventory = new ArrayList<>();
    private final List<GroundItem> groundItems = new ArrayList<>();
    private final List<GroundCard> groundCards = new ArrayList<>();
    private final Map<String, Boolean> unlocked = new LinkedHashMap<>();
    private final List<EffectView> effects = new ArrayList<>();
    private CardInstance card;
    private TransitView transit;

    @Override
    public void connect(ConnectionOptions options, GatewayListener listener) {
        this.listener = listener;
        emitConnection(ConnectionStates.CONNECTED, "");
        emitSession();
        resetObjects();
        emitRoom();
    }

    @Override
    public void selectRole(Role role) {
        this.role = role;
        this.ready = false;
        this.effects.clear();
        this.card = null;
        this.transit = null;
        this.landed = null;
        this.cardPicked = false;
        this.unlockedP2 = false;
        this.inventory.clear();
        if (role == Role.THIEF) {
            inventory.add(new ItemInstance("S1", ItemType.SHIELD));
            inventory.add(new ItemInstance("S2", ItemType.SPEED_BOOST));
        } else if (role == Role.POLICE) {
            inventory.add(new ItemInstance("L1", ItemType.LIGHT_BOOST));
            inventory.add(new ItemInstance("P2", ItemType.SPEED_BOOST));
        }
        emitControl("SELECT_ROLE", ControlStatus.State.SUCCEEDED, null);
        emitRoom();
        if (phase == RoomPhase.RUNNING) {
            emitView();
        }
    }

    @Override
    public void setReady(boolean value) {
        ready = value;
        if (role == null) {
            emitControl("SET_READY", ControlStatus.State.FAILED, "ROLE_REQUIRED");
            return;
        }
        if (!value) {
            phase = RoomPhase.LOBBY;
            resetStory();
        } else {
            phase = RoomPhase.COUNTDOWN;
            countdownAt = elapsedMs;
        }
        emitControl("SET_READY", ControlStatus.State.SUCCEEDED, null);
        emitRoom();
    }

    @Override
    public void submitInput(InputFrame frame) {
        // The demo ignores input; the page still exercises the same gateway call path.
    }

    @Override
    public void useItem(int slot, String expectedItemId) {
        if (listener == null) {
            return;
        }
        long id = ++actionId;
        listener.onAction(new ActionStatus(MATCH_ID, id, slot, expectedItemId,
                ActionState.PENDING, null, null));
        boolean matches = slot >= 0 && slot < inventory.size()
                && inventory.get(slot).itemId().equals(expectedItemId);
        if (!matches) {
            listener.onAction(new ActionStatus(MATCH_ID, id, slot, expectedItemId,
                    ActionState.FAILED, "ITEM_MISMATCH", null));
            return;
        }
        ItemInstance item = inventory.remove(slot);
        EffectType effectType = effectType(item.type());
        if (effectType != null) {
            effects.add(new EffectView(effectType, tick + effectTicks(item.type())));
        }
        listener.onAction(new ActionStatus(MATCH_ID, id, slot, expectedItemId,
                ActionState.SUCCEEDED, null, tick));
        emitView();
    }

    @Override
    public void returnToLobby() {
        phase = RoomPhase.LOBBY;
        resetStory();
        emitControl("RETURN_LOBBY", ControlStatus.State.SUCCEEDED, null);
        emitRoom();
    }

    @Override
    public void leaveRoom() {
        phase = RoomPhase.LOBBY;
        resetStory();
        emitRoom();
    }

    @Override
    public void background() {
    }

    @Override
    public void close() {
        emitConnection(ConnectionStates.CLOSED, "demo closed");
    }

    /** Advances the scripted clock; called by the page and by tests. */
    void advance(long ms) {
        elapsedMs += Math.max(0L, ms);
        if (phase == RoomPhase.COUNTDOWN && elapsedMs - countdownAt >= COUNTDOWN_MS) {
            startMatch();
        }
        if (phase != RoomPhase.RUNNING) {
            return;
        }
        tick = (elapsedMs - matchAt) * data.rules.tickRate() / 1000L;
        updateStory();
        if (elapsedMs >= nextViewAt) {
            nextViewAt = elapsedMs + VIEW_INTERVAL_MS;
            emitView();
        }
    }

    private void startMatch() {
        phase = RoomPhase.RUNNING;
        matchAt = elapsedMs;
        tick = 0;
        nextViewAt = elapsedMs;
        emitRoom();
        emitView();
    }

    private void updateStory() {
        long story = elapsedMs - matchAt;
        if (role == Role.THIEF) {
            if (!cardPicked && story >= CARD_AT_MS && !groundCards.isEmpty()) {
                GroundCard picked = null;
                for (GroundCard candidate : groundCards) {
                    if (candidate.portalId().equals("P2")) {
                        picked = candidate;
                        break;
                    }
                }
                if (picked == null) {
                    picked = groundCards.get(0);
                }
                groundCards.remove(picked);
                card = new CardInstance(picked.cardId(), picked.portalId());
                cardPicked = true;
                emitView();
            }
            if (!unlockedP2 && story >= UNLOCK_AT_MS && card != null
                    && "P2".equals(card.portalId())) {
                unlocked.put("P2", true);
                card = null;
                unlockedP2 = true;
                emitView();
            }
            if (story >= TRANSIT_AT_MS && transit == null && unlockedP2) {
                startTransit();
            }
            if (story >= LAND_AT_MS && transit != null) {
                landed = transit.to();
                transit = null;
                emitView();
            }
        }
    }

    private void startTransit() {
        PortalDefinition portal = null;
        for (PortalDefinition candidate : data.map.portals()) {
            if (candidate.portalId().equals("P2")) {
                portal = candidate;
                break;
            }
        }
        if (portal == null) {
            return;
        }
        transitSeq++;
        transit = new TransitView("T" + transitSeq, portal.portalId(), "p-demo",
                portal.entry(), portal.exit(), tick, tick + data.rules.transitTicks());
        emitView();
    }

    private void emitSession() {
        if (listener != null) {
            listener.onSession(new SessionInfo("demo-session", playerId()));
        }
    }

    private void emitRoom() {
        if (listener == null) {
            return;
        }
        List<RoomPlayer> players = new ArrayList<>();
        players.add(new RoomPlayer(playerId(), role, ready, "CONNECTED", false));
        if (role != null) {
            Role opponent = role == Role.POLICE ? Role.THIEF : Role.POLICE;
            players.add(new RoomPlayer("p-opponent", opponent, phase != RoomPhase.LOBBY,
                    "CONNECTED", false));
        }
        int countdown = phase == RoomPhase.COUNTDOWN
                ? (int) Math.max(0L, COUNTDOWN_MS - (elapsedMs - countdownAt))
                : 0;
        listener.onRoom(new RoomState("DEMO", ++revision, phase, "extension-v2",
                data.mapHash, data.configHash,
                phase == RoomPhase.RUNNING || phase == RoomPhase.FINISHED ? MATCH_ID : null,
                countdown, players));
    }

    private void emitView() {
        if (listener == null || phase != RoomPhase.RUNNING) {
            return;
        }
        listener.onView(view());
    }

    private void emitControl(String action, ControlStatus.State state, String error) {
        if (listener != null) {
            listener.onControl(new ControlStatus("demo:" + action, action, state, error));
        }
    }

    private void emitConnection(String state, String reason) {
        if (listener != null) {
            listener.onConnection(new ConnectionStatus(state, reason));
        }
    }

    private void resetObjects() {
        groundItems.clear();
        groundItems.addAll(data.map.itemSpawns());
        groundCards.clear();
        groundCards.addAll(data.map.cardSpawns());
        unlocked.clear();
        for (PortalDefinition portal : data.map.portals()) {
            unlocked.put(portal.portalId(), false);
        }
    }

    private void resetStory() {
        card = null;
        transit = null;
        landed = null;
        cardPicked = false;
        unlockedP2 = false;
        tick = 0;
        effects.clear();
        resetObjects();
    }

    private String playerId() {
        return "p-demo";
    }

    private int effectTicks(ItemType type) {
        switch (type) {
            case SHIELD:
                return data.rules.shieldTicks();
            case SPEED_BOOST:
                return data.rules.speedBoostTicks();
            case LIGHT_BOOST:
                return data.rules.lightBoostTicks();
            default:
                return 0;
        }
    }

    private static EffectType effectType(ItemType type) {
        switch (type) {
            case SHIELD:
                return EffectType.SHIELD;
            case SPEED_BOOST:
                return EffectType.SPEED_BOOST;
            case LIGHT_BOOST:
                return EffectType.LIGHT_BOOST;
            default:
                return null;
        }
    }

    private PlayerView view() {
        boolean thief = role == Role.THIEF;
        Position self = selfPosition();
        double heading = thief ? Math.PI : 0.0;
        Double aim = thief ? null : 0.0;
        BeamView beam = thief ? null
                : new BeamView(data.rules.beamRange(), Math.toRadians(data.rules.beamAngleDeg() / 2.0));
        ActorPose selfPose = new ActorPose(playerId(), self.x(), self.y(), heading, aim, beam,
                transit == null ? Motion.GROUND : Motion.TRANSIT);

        VisibleOpponent opponent = null;
        if (transit == null) {
            if (thief) {
                SpawnPose police = data.map.spawns().get(Role.POLICE);
                opponent = new VisibleOpponent("p-opponent", Role.POLICE, police.x, police.y,
                        police.headingRad, 0.0,
                        new BeamView(data.rules.beamRange(),
                                Math.toRadians(data.rules.beamAngleDeg() / 2.0)), false);
            } else {
                SpawnPose thiefSpawn = data.map.spawns().get(Role.THIEF);
                opponent = new VisibleOpponent("p-opponent", Role.THIEF, thiefSpawn.x, thiefSpawn.y,
                        thiefSpawn.headingRad, null, null, false);
            }
        }

        List<GroundMaterial> materials = new ArrayList<>();
        for (var material : data.map.materials()) {
            materials.add(new GroundMaterial(material.id, material.x, material.y));
        }
        ThiefPrivate thiefPrivate = thief
                ? new ThiefPrivate(null, com.lightchase.contracts.Protection.NORMAL, 0, 0, 0,
                materials, List.of(), card)
                : null;

        List<EffectView> activeEffects = new ArrayList<>();
        for (EffectView effect : effects) {
            if (effect.untilTick() > tick) {
                activeEffects.add(effect);
            }
        }
        List<PortalState> portals = new ArrayList<>();
        for (PortalDefinition portal : data.map.portals()) {
            boolean open = Boolean.TRUE.equals(unlocked.get(portal.portalId()));
            portals.add(new PortalState(portal.portalId(), open, open ? 1 : 0));
        }
        List<TransitView> transits = transit == null ? List.of() : List.of(transit);
        InteractionView interaction = new InteractionView(null, null, 0, 0, false,
                transit == null ? InteractionBlock.NO_TARGET : InteractionBlock.IN_TRANSIT);
        return new PlayerView(MATCH_ID, tick, elapsedMs, 0, role,
                (int) Math.max(0L, data.rules.durationTicks() - tick), 0, 0, false,
                selfPose, opponent, List.of(), thiefPrivate,
                new ArrayList<>(inventory), activeEffects, interaction,
                new ArrayList<>(groundItems), new ArrayList<>(groundCards), portals, transits);
    }

    private Position selfPosition() {
        if (transit != null) {
            long span = Math.max(1L, transit.endTick() - transit.startTick());
            double progress = Math.max(0.0, Math.min(1.0,
                    (tick - transit.startTick()) / (double) span));
            return new Position(
                    transit.from().x() + (transit.to().x() - transit.from().x()) * progress,
                    transit.from().y() + (transit.to().y() - transit.from().y()) * progress);
        }
        if (landed != null) {
            return landed;
        }
        SpawnPose spawn = role == null ? null : data.map.spawns().get(role);
        if (spawn == null) {
            return new Position(0, 0);
        }
        return new Position(spawn.x, spawn.y);
    }
}

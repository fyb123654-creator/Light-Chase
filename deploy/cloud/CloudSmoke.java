import com.lightchase.contracts.*;
import com.lightchase.contracts.field.*;
import com.lightchase.data.DataFiles;
import com.lightchase.network.WebSocketClientGateway;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Predicate;

/** Run explicitly against the deployed game using a disposable two-player room. */
public final class CloudSmoke implements GameGatewayListener, AutoCloseable {
    final WebSocketClientGateway game = new WebSocketClientGateway();
    final BlockingQueue<RoomSnapshot> rooms = new LinkedBlockingQueue<>();
    final BlockingQueue<FieldDrawPreview> previews = new LinkedBlockingQueue<>();
    volatile String error;

    void connect(String code) {
        DataFiles data = DataFiles.bundled();
        game.connect(new ConnectionOptions(CloudGame.HOST, CloudGame.PORT, code, "cloud-smoke",
                data.mapHash, data.configHash, GameMode.FIELD, code.isEmpty(), !code.isEmpty()), this);
    }

    RoomSnapshot await(Predicate<RoomSnapshot> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline && error == null) {
            RoomSnapshot room = rooms.poll(200, TimeUnit.MILLISECONDS);
            if (room != null && condition.test(room)) return room;
        }
        throw new AssertionError(error == null ? "Room state timed out" : error);
    }

    public void onSession(SessionInfo info) {}
    public void onControl(ControlStatus status) {}
    public void onConnection(ConnectionStatus s) { System.out.println(s.state); }
    public void onRoom(RoomSnapshot r) { rooms.add(r); }
    public void onClassicView(PlayerView v) {}
    public void onFieldView(FieldSnapshot v) {}
    public void onFieldDrawPreview(FieldDrawPreview p) { previews.add(p); }
    public void onResult(MatchResult r) {}
    public void onError(GatewayError e) { error = e.code + " " + e.message; System.err.println(error); }
    public void close() { game.close(); }

    public static void main(String[] args) throws Exception {
        try (CloudSmoke host = new CloudSmoke(); CloudSmoke guest = new CloudSmoke()) {
            host.connect("");
            String roomId = host.await(r -> r.mode() == GameMode.FIELD).roomId();
            if (!roomId.matches("[A-Z0-9]{4}")) throw new AssertionError(roomId);
            System.out.println("CREATE " + roomId);
            guest.connect(roomId);
            host.await(r -> r.players().size() == 2);
            guest.await(r -> r.players().size() == 2 && roomId.equals(r.roomId()));
            System.out.println("JOIN OK");
            host.game.selectRole(Role.POLICE);
            guest.game.selectRole(Role.THIEF);
            guest.await(r -> r.players().stream().allMatch(p -> p.role() != null));
            guest.game.setReady(true);
            host.await(r -> r.players().stream().anyMatch(p -> p.role() == Role.THIEF && p.ready()));
            host.game.startMatch();
            RoomSnapshot start = host.await(r -> r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);
            guest.await(r -> r.setupStage() == FieldSetupStage.BOUNDARY_DRAWING);
            System.out.println("ROLES, READY, START OK");
            Thread.sleep(6500);
            FieldDrawPreview trail = new FieldDrawPreview(start.fieldRevision(), FieldPreviewStage.BOUNDARY,
                    List.of(new PointM(0, 0), new PointM(4, 0), new PointM(4, 4)));
            host.game.submitFieldDrawPreview(trail);
            if (!trail.equals(guest.previews.poll(5, TimeUnit.SECONDS))) throw new AssertionError("Missing preview");
            System.out.println("PASS FIELD drawing preview synchronized");
        }
    }
}

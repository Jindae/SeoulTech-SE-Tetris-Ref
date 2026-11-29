import seoultech.se.tetris.game.Cell;
import seoultech.se.tetris.game.Game;
import seoultech.se.tetris.infra.integration.P2PUiCoordinator;
import seoultech.se.tetris.infra.network.*;

import java.net.ServerSocket;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

public final class P2PUiCoordinatorSmoke {
    private static final class Ui implements P2PUiCoordinator.UiPort {
        volatile boolean connected;
        volatile boolean bothReady;
        volatile boolean item;
        volatile boolean timed;
        volatile boolean started;
        volatile int duration;
        volatile P2PUiCoordinator.Winner winner;
        volatile int score1, score2;
        volatile boolean sawOpponent;
        volatile boolean disconnected;
        volatile String error;
        @Override public void onConnected() { connected = true; }
        @Override public void onConnectionFailed(String reason) { error = reason; }
        @Override public void onLobbyState(boolean connected, boolean hostReady, boolean guestReady,
                boolean itemMode, boolean timeMode) {
            bothReady = hostReady && guestReady;
            item = itemMode;
            timed = timeMode;
        }
        @Override public void onOpponentState(Cell[][] b, Cell[][] n, int score, Cell[][] attack) {
            if (b.length != 20 || attack.length != 10) throw new AssertionError("Unexpected display array shape");
            sawOpponent = true;
        }
        @Override public void onMatchStarted(boolean itemMode, boolean timeMode, int seconds) {
            started = true;
            duration = seconds;
        }
        @Override public void onMatchFinished(P2PUiCoordinator.Winner result, int s1, int s2) {
            winner = result;
            score1 = s1;
            score2 = s2;
        }
        @Override public void onNetworkError(String reason) { error = reason; }
        @Override public void onDisconnected(String reason) { disconnected = true; }
    }
    private static void until(BooleanSupplier condition) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime() < until && !condition.getAsBoolean()) Thread.sleep(10);
        if (!condition.getAsBoolean()) throw new AssertionError("Timed out waiting for condition");
    }
    public static void main(String[] args) throws Exception {
        int port;
        try (ServerSocket reserved = new ServerSocket(0)) { port = reserved.getLocalPort(); }
        Ui a = new Ui(); Ui b = new Ui();
        try (P2PUiCoordinator host = new P2PUiCoordinator(a, Runnable::run, port);
             P2PUiCoordinator guest = new P2PUiCoordinator(b, Runnable::run, port)) {
            host.requestConnect(true, null);
            guest.requestConnect(false, "127.0.0.1");
            until(() -> a.connected && b.connected);
            host.requestMode(true, true); // both options simultaneously supported
            until(() -> a.item && a.timed && b.item && b.timed);
            host.requestReady(true);
            guest.requestReady(true);
            until(() -> a.started && b.started);
            if (a.duration != 120 || b.duration != 120) throw new AssertionError("Timed duration mismatch");
            Game g = new Game(Game.NORMAL, true, true);
            guest.afterGameUpdate(g);
            until(() -> a.sawOpponent);
            host.onLocalGameOver(new Game(Game.NORMAL, true, true));
            until(() -> a.winner != null && b.winner != null);
            if (a.winner != P2PUiCoordinator.Winner.PLAYER_2 || b.winner != a.winner)
                throw new AssertionError("Host top-out result mismatch");
            host.requestRematch(); guest.requestRematch();
            a.started = false; b.started = false; a.winner = null; b.winner = null;
            host.requestMode(false, false);
            until(() -> !b.timed && !b.item);
            host.requestReady(true); guest.requestReady(true);
            until(() -> a.started && b.started);
            guest.onLocalGameOver(new Game(Game.NORMAL, false, true));
            until(() -> a.winner != null && b.winner != null);
            if (a.winner != P2PUiCoordinator.Winner.PLAYER_1 || b.winner != a.winner)
                throw new AssertionError("Client top-out should be decided by host");
            if (a.error != null || b.error != null) throw new AssertionError("Network error: " + a.error + " / " + b.error);
        }
        System.out.println("PASS: P2P UI coordinator connect, ITEM+TIMED, Ready, Game snapshot, host result, client result, rematch");
    }
}

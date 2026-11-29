package seoultech.se.tetris.infra.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import seoultech.se.tetris.game.Cell;
import seoultech.se.tetris.game.Game;
import seoultech.se.tetris.infra.network.LobbyPhase;
import seoultech.se.tetris.infra.network.VersusMode;
import seoultech.se.tetris.infra.persistence.RecentIpRepository;

import java.net.ServerSocket;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

class P2PUiCoordinatorTest {
    @TempDir Path tempDir;

    private static final class Ui implements P2PUiCoordinator.UiPort {
        volatile boolean connected;
        volatile boolean item, time;
        volatile boolean started;
        volatile boolean opponentReceived;
        volatile boolean disconnected;
        volatile String connectionFailure;
        volatile P2PUiCoordinator.Winner winner;
        volatile int seconds, score1, score2;
        volatile int hostReadyCount;
        @Override public void onConnected() { connected = true; }
        @Override public void onConnectionFailed(String reason) { connectionFailure = reason; }
        @Override public void onLobbyState(boolean conn, boolean hostReady, boolean guestReady,
                                            boolean itemMode, boolean timeMode) {
            item = itemMode;
            time = timeMode;
            if (hostReady && guestReady) hostReadyCount++;
        }
        @Override public void onOpponentState(Cell[][] board, Cell[][] next, int score, Cell[][] pendingAttack) {
            assertEquals(20, board.length);
            assertEquals(10, pendingAttack.length);
            opponentReceived = true;
        }
        @Override public void onMatchStarted(boolean item, boolean time, int durationSeconds) {
            started = true;
            seconds = durationSeconds;
        }
        @Override public void onMatchFinished(P2PUiCoordinator.Winner winner, int s1, int s2) {
            this.winner = winner;
            score1 = s1;
            score2 = s2;
        }
        @Override public void onDisconnected(String reason) { disconnected = true; }
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime() < end && !condition.getAsBoolean()) Thread.sleep(10);
        assertTrue(condition.getAsBoolean(), "P2P condition timed out");
    }
    private static int unusedPort() throws Exception {
        try (ServerSocket reserved = new ServerSocket(0)) { return reserved.getLocalPort(); }
    }

    @Test void uiCallbacksRunForBothModeFlagsSnapshotsAndHostFinish() throws Exception {
        int port = unusedPort();
        Ui hostUi = new Ui(); Ui guestUi = new Ui();
        try (P2PUiCoordinator host = new P2PUiCoordinator(hostUi, Runnable::run, port,
                     new RecentIpRepository(tempDir.resolve("host")));
             P2PUiCoordinator guest = new P2PUiCoordinator(guestUi, Runnable::run, port,
                     new RecentIpRepository(tempDir.resolve("guest")))) {
            host.requestConnect(true, null);
            guest.requestConnect(false, "127.0.0.1");
            await(() -> hostUi.connected && guestUi.connected);
            host.requestMode(true, true);
            await(() -> guestUi.item && guestUi.time);
            assertEquals(VersusMode.ITEM_TIMED, host.network().getLobbyState().mode());
            host.requestReady(true);
            guest.requestReady(true);
            await(() -> hostUi.started && guestUi.started);
            assertEquals(120, hostUi.seconds);
            assertEquals(120, guestUi.seconds);
            guest.afterGameUpdate(new Game(Game.NORMAL, true, true));
            await(() -> hostUi.opponentReceived);
            host.onLocalGameOver(new Game(Game.NORMAL, true, true));
            await(() -> hostUi.winner != null && guestUi.winner != null);
            assertEquals(P2PUiCoordinator.Winner.PLAYER_2, hostUi.winner);
            assertEquals(hostUi.winner, guestUi.winner);
            assertEquals(hostUi.score1, guestUi.score1);
            assertEquals(hostUi.score2, guestUi.score2);
        }
    }

    @Test void clientGameOverIsDecidedOnHostAndRematchWorks() throws Exception {
        int port = unusedPort();
        Ui hostUi = new Ui(); Ui guestUi = new Ui();
        try (P2PUiCoordinator host = new P2PUiCoordinator(hostUi, Runnable::run, port,
                     new RecentIpRepository(tempDir.resolve("host2")));
             P2PUiCoordinator guest = new P2PUiCoordinator(guestUi, Runnable::run, port,
                     new RecentIpRepository(tempDir.resolve("guest2")))) {
            host.requestConnect(true, null);
            guest.requestConnect(false, "127.0.0.1");
            await(() -> hostUi.connected && guestUi.connected);
            await(() -> guest.network().getLobbyState().mode() == VersusMode.NORMAL);
            host.requestReady(true);
            guest.requestReady(true);
            await(() -> hostUi.started && guestUi.started);
            guest.onLocalGameOver(new Game(Game.NORMAL, false, true));
            await(() -> hostUi.winner != null && guestUi.winner != null);
            assertEquals(P2PUiCoordinator.Winner.PLAYER_1, hostUi.winner);
            assertEquals(hostUi.winner, guestUi.winner);
            host.requestRematch();
            guest.requestRematch();
            hostUi.started = false; guestUi.started = false;
            host.requestReady(true);
            guest.requestReady(true);
            await(() -> hostUi.started && guestUi.started);
            assertEquals(LobbyPhase.PLAYING, host.network().getLobbyState().phase());
        }
    }

    @Test void missingHostIsReportedWithoutFreezingCaller() throws Exception {
        int port = unusedPort();
        Ui ui = new Ui();
        try (P2PUiCoordinator guest = new P2PUiCoordinator(ui, Runnable::run, port,
                new RecentIpRepository(tempDir.resolve("missing")))) {
            assertTimeoutPreemptively(Duration.ofSeconds(2),
                    () -> guest.requestConnect(false, "127.0.0.1"));
            await(() -> ui.connectionFailure != null);
            await(() -> guest.network().getLobbyState().phase() == LobbyPhase.DISCONNECTED);
        }
    }
}

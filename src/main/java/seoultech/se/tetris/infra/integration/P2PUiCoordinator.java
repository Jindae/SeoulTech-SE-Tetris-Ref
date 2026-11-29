package seoultech.se.tetris.infra.integration;

import seoultech.se.tetris.game.Cell;
import seoultech.se.tetris.game.Game;
import seoultech.se.tetris.infra.network.*;
import seoultech.se.tetris.infra.persistence.RecentIpRepository;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Infra-side adapter for P2P_UI_Infra_연동_명세서.
 *
 * P2PGame's existing private request... / before... / after... TODO methods should
 * call the public methods below. Its existing public on... methods can be
 * forwarded by implementing UiPort, without Infra accessing private UI methods.
 *
 * This class does not mutate Core from network threads. All methods taking a
 * Game must be invoked on the UI/game-update thread.
 */
public final class P2PUiCoordinator implements NetworkListener, AutoCloseable {
    public static final int DEFAULT_PORT = 52140;
    public static final int DEFAULT_TIMED_SECONDS = 120;

    public enum Winner { PLAYER_1, PLAYER_2, DRAW }

    /** Implement using P2PGame public on... methods. They already handle JavaFX dispatch. */
    public interface UiPort {
        default void onConnected() {}
        default void onConnectionFailed(String reason) {}
        default void onRecentIpLoaded(String ip) {}
        default void onServerIp(String ip) {} // P2P spec currently has no setter for this label.
        default void onLobbyState(boolean connected, boolean hostReady, boolean guestReady,
                                  boolean itemMode, boolean timeMode) {}
        default void onOpponentState(Cell[][] board, Cell[][] next, int score, Cell[][] pendingAttack) {}
        default void onMatchStatus(int remainingSeconds, long rttMillis) {}
        default void onMatchStarted(boolean itemMode, boolean timeMode, int durationSeconds) {}
        default void onMatchFinished(Winner winner, int score1, int score2) {}
        default void onNetworkError(String reason) {}
        default void onDisconnected(String reason) {}
    }

    private final UiPort ui;
    private final Consumer<Runnable> uiDispatcher;
    private final P2PGameBridge bridge;
    private final int port;
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "tetris-p2p-match-clock");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean finishRequested = new AtomicBoolean();
    private final AtomicBoolean connectionFailureReported = new AtomicBoolean();
    private volatile boolean connecting;
    private volatile boolean everConnected;
    private volatile boolean closed;
    private volatile long matchStartNanos;
    private volatile int matchDurationSeconds;
    private volatile int localScore;
    private volatile int remoteScore;
    private volatile boolean receivedRemoteState;

    /**
     * uiDispatcher can be Runnable::run in unit tests or Platform::runLater in
     * JavaFX. Do not call a JavaFX Node directly from the TCP listener thread.
     */
    public P2PUiCoordinator(UiPort ui, Consumer<Runnable> uiDispatcher) {
        this(ui, uiDispatcher, DEFAULT_PORT);
    }

    public P2PUiCoordinator(UiPort ui, Consumer<Runnable> uiDispatcher, int port) {
        this(ui, uiDispatcher, port, new RecentIpRepository());
    }

    /** Allows network tests to isolate the recent-IP persistence directory. */
    public P2PUiCoordinator(UiPort ui, Consumer<Runnable> uiDispatcher,
                            int port, RecentIpRepository recentIps) {
        this.ui = Objects.requireNonNull(ui);
        this.uiDispatcher = Objects.requireNonNull(uiDispatcher);
        if (port < 0 || port > 65535) throw new IllegalArgumentException("Invalid server port");
        this.port = port;
        this.bridge = new P2PGameBridge(this, e -> notifyError("상태 전송 오류: " + e.getMessage()),
                Objects.requireNonNull(recentIps));
        this.bridge.startAutoPublishing();
        clock.scheduleAtFixedRate(this::updateClockSafely, 200, 200, TimeUnit.MILLISECONDS);
    }

    public P2PNetworkService network() { return bridge.network(); }
    public boolean isPeerConnected() { return bridge.network().isConnected(); }
    public List<String> getLocalServerIpCandidates() {
        return NetworkAddresses.lanIpv4Addresses();
    }
    public String getLocalServerIp() {
        List<String> choices = getLocalServerIpCandidates();
        return choices.isEmpty() ? "127.0.0.1" : choices.get(0);
    }
    public String getRecentIp() {
        List<String> addresses = bridge.network().getRecentIps();
        return addresses.isEmpty() ? null : addresses.get(0);
    }
    public void loadRecentIp() { dispatch(() -> ui.onRecentIpLoaded(getRecentIp())); }

    /** P2PGame.requestConnect: hosting should keep Loading until the peer connects. */
    public void requestConnect(boolean host, String ip) {
        requireOpen();
        connectionFailureReported.set(false);
        everConnected = false;
        connecting = true;
        try {
            if (host) {
                bridge.network().host(port);
                bridge.network().selectMode(VersusMode.NORMAL);
                String localIp = getLocalServerIp();
                dispatch(() -> ui.onServerIp(localIp));
            } else {
                bridge.network().join(Objects.requireNonNullElse(ip, ""), port)
                        .whenComplete((ignored, failure) -> {
                            if (failure != null && connectionFailureReported.compareAndSet(false, true)) {
                                connecting = false;
                                dispatch(() -> ui.onConnectionFailed("서버 접속 실패: " + rootMessage(failure)));
                            }
                        });
            }
        } catch (IOException | RuntimeException failure) {
            connecting = false;
            if (connectionFailureReported.compareAndSet(false, true)) {
                dispatch(() -> ui.onConnectionFailed(rootMessage(failure)));
            }
        }
    }

    /** P2PGame.requestMode. Both toggles may be on at the same time. Host only. */
    public void requestMode(boolean selectedItem, boolean selectedTime) {
        requireOpen();
        try {
            VersusMode mode = VersusMode.fromFlags(selectedItem, selectedTime);
            bridge.network().selectMode(mode, selectedTime ? DEFAULT_TIMED_SECONDS : 0);
        } catch (RuntimeException e) { notifyError("모드 변경 실패: " + e.getMessage()); }
    }

    /** P2PGame.requestReady. Confirmed UI state comes back from onLobbyState. */
    public void requestReady(boolean ready) {
        requireOpen();
        try { bridge.network().setReady(ready); }
        catch (RuntimeException e) { notifyError("준비 상태 변경 실패: " + e.getMessage()); }
    }

    /** Infra starts automatically once both players are ready; avoids double START. */
    public void requestStart() {
        requireOpen();
        if (bridge.network().getLobbyState().phase() != LobbyPhase.PLAYING) {
            LobbyState state = bridge.network().getLobbyState();
            if (!state.localReady() || !state.remoteReady())
                notifyError("양쪽 플레이어 모두 Ready 상태여야 합니다.");
        }
    }

    /** UI game thread only: P2PGame.beforeGameUpdate. */
    public int beforeGameUpdate(Game myGame) { return bridge.applyReceivedAttacks(myGame); }

    /** UI game thread only: P2PGame.afterGameUpdate. */
    public void afterGameUpdate(Game myGame) {
        Objects.requireNonNull(myGame);
        if (bridge.network().getLobbyState().phase() != LobbyPhase.PLAYING) return;
        localScore = myGame.getScore();
        bridge.captureLocalGame(myGame);
        bridge.flushOutgoingAttacks();
    }

    /** UI game thread only: AFTER game.deleteCells(), and only once per deletion. */
    public int afterLinesCleared(Game myGame) { return bridge.afterDeleteCells(myGame); }

    /** UI game thread only: first occurrence of local game-over. */
    public void onLocalGameOver(Game myGame) {
        Objects.requireNonNull(myGame);
        localScore = myGame.getScore();
        if (!finishRequested.compareAndSet(false, true)) return;
        LobbyState state = bridge.network().getLobbyState();
        if (state.phase() != LobbyPhase.PLAYING) return;
        if (state.role() == PeerRole.HOST) {
            finishHostMatch(Winner.PLAYER_2, localScore, remoteScore);
        } else {
            if (!bridge.network().reportClientGameOver(localScore))
                notifyError("클라이언트 종료 정보를 전송하지 못했습니다.");
        }
    }

    /** P2PGame.requestRematch: keep the socket, return to lobby; Ready is reset. */
    public void requestRematch() {
        if (closed) return;
        matchStartNanos = 0;
        finishRequested.set(false);
        reportLobby(bridge.network().getLobbyState());
    }

    /** P2PGame.close or session exit. Creates a fresh coordinator on next entry. */
    @Override public void close() {
        if (closed) return;
        closed = true;
        clock.shutdownNow();
        bridge.close();
    }

    @Override public void onConnected() {
        connecting = false;
        everConnected = true;
        dispatch(ui::onConnected);
        loadRecentIp();
    }
    @Override public void onLobbyChanged(LobbyState state) { reportLobby(state); }

    private void reportLobby(LobbyState state) {
        boolean host = state.role() == PeerRole.HOST;
        boolean hostReady = host ? state.localReady() : state.remoteReady();
        boolean guestReady = host ? state.remoteReady() : state.localReady();
        boolean item = state.mode() != null && state.mode().itemMode();
        boolean time = state.mode() != null && state.mode().timeMode();
        boolean peerConnected = state.phase() == LobbyPhase.WAITING || state.phase() == LobbyPhase.PLAYING;
        dispatch(() -> ui.onLobbyState(peerConnected, hostReady, guestReady, item, time));
    }

    @Override public void onMatchStarted(VersusMode mode, int durationSeconds) {
        finishRequested.set(false);
        localScore = 0;
        remoteScore = 0;
        receivedRemoteState = false;
        matchDurationSeconds = durationSeconds;
        matchStartNanos = System.nanoTime();
        dispatch(() -> ui.onMatchStarted(mode.itemMode(), mode.timeMode(), durationSeconds));
    }

    @Override public void onRemoteGameState(GameStateSnapshot state) {
        remoteScore = state.score();
        receivedRemoteState = true;
        Cell[][] board = GameSnapshotAdapter.decodeBoard(state);
        Cell[][] next = GameSnapshotAdapter.decodeNext(state);
        Cell[][] pending = GameSnapshotAdapter.decodePendingAttacks(state);
        dispatch(() -> ui.onOpponentState(board, next, state.score(), pending));
    }

    @Override public void onRemoteFinishRequested(int clientFinalScore) {
        // Host authority: the client reports its FINAL score; host decides result.
        if (bridge.network().getLobbyState().role() != PeerRole.HOST ||
                bridge.network().getLobbyState().phase() != LobbyPhase.PLAYING) return;
        if (finishRequested.compareAndSet(false, true)) {
            finishHostMatch(Winner.PLAYER_1, localScore, clientFinalScore);
        }
    }

    @Override public void onMatchFinished(String result) {
        matchStartNanos = 0;
        String[] pieces = result.split("\\|", -1);
        if (pieces.length != 3) {
            notifyError("알 수 없는 경기 결과: " + result);
            return;
        }
        try {
            Winner winner = Winner.valueOf(pieces[0]);
            int score1 = Integer.parseInt(pieces[1]);
            int score2 = Integer.parseInt(pieces[2]);
            if (score1 < 0 || score2 < 0) throw new IllegalArgumentException("Negative score");
            dispatch(() -> ui.onMatchFinished(winner, score1, score2));
        } catch (IllegalArgumentException e) { notifyError("경기 결과 데이터 오류"); }
    }

    @Override public void onDisconnected(String reason) {
        matchStartNanos = 0;
        if (!everConnected) {
            connecting = false;
            if (connectionFailureReported.compareAndSet(false, true))
                dispatch(() -> ui.onConnectionFailed(reason));
        } else {
            dispatch(() -> ui.onDisconnected(reason));
        }
    }

    @Override public void onError(String message, Throwable cause) {
        if (connecting) {
            if (connectionFailureReported.compareAndSet(false, true)) {
                connecting = false;
                dispatch(() -> ui.onConnectionFailed(message + (cause == null ? "" : ": " + rootMessage(cause))));
            }
        } else notifyError(message);
    }

    private void finishHostMatch(Winner winner, int score1, int score2) {
        try { bridge.network().finishMatch(winner.name() + "|" + score1 + "|" + score2); }
        catch (IllegalStateException e) { notifyError("게임 종료 동기화 실패: " + e.getMessage()); }
    }

    private void updateClockSafely() {
        try {
            if (closed) return;
            LobbyState lobby = bridge.network().getLobbyState();
            if (lobby.phase() != LobbyPhase.PLAYING || matchStartNanos == 0) return;
            int remain = -1;
            if (lobby.mode() != null && lobby.mode().timeMode()) {
                long elapsedNanos = Math.max(0, System.nanoTime() - matchStartNanos);
                long leftNanos = Math.max(0, TimeUnit.SECONDS.toNanos(matchDurationSeconds) - elapsedNanos);
                remain = (int) ((leftNanos + 999_999_999L) / 1_000_000_000L);
                if (leftNanos == 0 && lobby.role() == PeerRole.HOST
                        && finishRequested.compareAndSet(false, true)) {
                    Winner winner = localScore > remoteScore ? Winner.PLAYER_1
                            : localScore < remoteScore ? Winner.PLAYER_2 : Winner.DRAW;
                    finishHostMatch(winner, localScore, remoteScore);
                }
            }
            final int remaining = remain;
            final long rtt = bridge.network().getLastRttMillis();
            dispatch(() -> ui.onMatchStatus(remaining, rtt));
        } catch (RuntimeException e) { notifyError("경기 타이머 오류: " + e.getMessage()); }
    }

    private void notifyError(String reason) { dispatch(() -> ui.onNetworkError(reason)); }
    private void dispatch(Runnable call) {
        if (!closed) uiDispatcher.accept(() -> { if (!closed) call.run(); });
    }
    private void requireOpen() { if (closed) throw new IllegalStateException("P2P coordinator closed"); }
    private static String rootMessage(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null) root = root.getCause();
        return Objects.toString(root.getMessage(), root.getClass().getSimpleName());
    }
}

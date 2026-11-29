# Infra v6 · P2P UI 연결 계층 (발표 전 통합 준비)

## 적용 기준

- 기존 Infra 커밋: `eb526ea` (`Core boolean[][] attack()` 대응) 이후
- UI 참고 문서: `P2P_UI_Infra_연동_명세서.md`, `LocalPlayUI_Specification.md`
- 패치에 **Core, UI 기존 소스 파일은 넣지 않음**. 현재 확보한 ZIP에는 최신 `P2PGame.java` 자체가 없기 때문에 팀원의 UI 파일을 임의로 덮어쓰지 않는다.
- 이 패치는 **Infra 쪽 연동 계층**이다. UI TODO 실제 호출은 아래 지점에 연결해야 P2P 화면까지 완성된다.

## 추가 파일

`src/main/java/seoultech/se/tetris/infra/integration/P2PUiCoordinator.java`

`P2PUiCoordinator`는 기존 `P2PGameBridge`, `P2PNetworkService`, `GameSnapshotAdapter`를 조합한다.

- TCP 서버/클라이언트 연결, 실제 연결 시 `onConnected` 전파, 접속 실패 표시
- 최근 IP 조회, 서버 LAN IPv4 후보 제공
- 양측 Ready/모드 상태를 UI의 `onLobbyState(connected, hostReady, guestReady, itemMode, timeMode)`로 변환
- 4가지 모드: NORMAL / ITEM / TIMED / ITEM_TIMED (아이템과 시간제한 동시 가능)
- 게임 상태 수신 시 `onOpponentState(Cell[][], Cell[][], int, Cell[][])`로 표시용 배열 변환
- `beforeGameUpdate`, `afterGameUpdate`, `afterLinesCleared`, `onLocalGameOver` 연결 API
- 시간제한 120초, 서버 시계 기준 종료, 점수 비교
- 클라이언트의 게임오버는 서버에 점수 신고, **서버가 승패·양측 점수를 확정**해 전달
- 결과 이후 소켓 유지/Ready 초기화/재대전, 중단 시 리소스 정리
- RTT 표시, 연결 오류/연결 끊김 이벤트 분리

### 핵심 요청 API

| 기존 UI TODO | 붙일 Infra 호출 |
|---|---|
| `requestConnect()` | `coordinator.requestConnect(hostSelected, enteredIp)` |
| `requestMode(item,time)` | `coordinator.requestMode(item,time)` |
| `requestReady(ready)` | `coordinator.requestReady(ready)` |
| `requestStart()` | `coordinator.requestStart()` *(양측 Ready 시 자동 START, 중복 시작 방지)* |
| `beforeGameUpdate(Game)` | `coordinator.beforeGameUpdate(game)` |
| `afterGameUpdate(Game)` | `coordinator.afterGameUpdate(game)` |
| `afterLinesCleared(Game)` | `coordinator.afterLinesCleared(game)` *(Core의 deleteCells 직후)* |
| `onLocalGameOver(Game)` | `coordinator.onLocalGameOver(game)` *(최초 1회)* |
| `requestRematch()` | `coordinator.requestRematch()` |
| UI 세션 `close()` | `coordinator.close()` *(UI 재진입 시 새 인스턴스)* |

### UI 수신 이벤트 연결 예시

기존 `P2PGame`에 `P2PUiCoordinator.UiPort` 구현을 연결한다. 실제 UI 메서드들은 문서상 이미 public으로 노출되어 있다. 현재 UI 클래스의 생성/초기화 순서에 맞춰 인스턴스 생성 시점을 조절한다.

```java
// P2PGame의 초기화 완료 후 한 번 생성한다.
coordinator = new P2PUiCoordinator(new P2PUiCoordinator.UiPort() {
    @Override public void onConnected() { P2PGame.this.onConnected(); }
    @Override public void onConnectionFailed(String reason) { P2PGame.this.onConnectionFailed(reason); }
    @Override public void onRecentIpLoaded(String ip) { P2PGame.this.onRecentIpLoaded(ip); }
    @Override public void onLobbyState(boolean c, boolean h, boolean g, boolean item, boolean time) {
        P2PGame.this.onLobbyState(c, h, g, item, time);
    }
    @Override public void onOpponentState(Cell[][] board, Cell[][] next, int score, Cell[][] pending) {
        P2PGame.this.onOpponentState(board, next, score, pending);
    }
    @Override public void onMatchStatus(int seconds, long rtt) {
        P2PGame.this.onMatchStatus(seconds, rtt);
    }
    @Override public void onMatchStarted(boolean item, boolean time, int seconds) {
        P2PGame.this.onMatchStarted(item, time, seconds);
    }
    @Override public void onMatchFinished(P2PUiCoordinator.Winner winner, int score1, int score2) {
        P2PGame.this.onMatchFinished(Result.Winner.valueOf(winner.name()), score1, score2);
    }
    @Override public void onNetworkError(String reason) { P2PGame.this.onNetworkError(reason); }
    @Override public void onDisconnected(String reason) { P2PGame.this.onDisconnected(reason); }
    @Override public void onServerIp(String ip) {
        // UI 명세서에는 serverIpLabel setter가 아직 없음.
        // P2PGame.java 실제 FXML 연결 방식에 맞춰 갱신한다.
    }
}, javafx.application.Platform::runLater);
coordinator.loadRecentIp();
```

**주의:** 이 예시는 `P2PGame` 내부의 필드·FXML/화면 생성 방식이 확인되면 그대로 옮겨 사용할 수 있는 *배선 예시*이다. UI의 실제 전체 코드가 확보되지 않은 현재 시점에 이 부분을 자동으로 패치하지 않는다.

## 프로토콜 변경

`MessageCodec.VERSION=3`으로 변경. **양쪽 PC 모두 동일 버전(v6) 필요.**

- `VersusMode.ITEM_TIMED` 신설 (아이템 + 시간제한 동시 선택)
- `MessageType.FINISH_REQUEST` 추가: 클라이언트 탑아웃 시 최종 점수를 서버에 전송
- 서버가 `GAME_OVER`를 `PLAYER_1|score1|score2` 또는 `PLAYER_2|...` / `DRAW|...`로 양쪽에 전달
- `P2PGameBridge`가 `onRemoteFinishRequested(int)`를 UI 연동 계층에 전달

## 빠른 검증

```bash
bash scripts/test-p2p-standalone.sh
bash scripts/test-p2p-advanced.sh
bash scripts/test-p2p-game-bridge.sh
bash scripts/test-p2p-core-api.sh
bash scripts/test-p2p-ui-coordinator.sh
./gradlew test --tests 'seoultech.se.tetris.infra.network.*' \
  --tests 'seoultech.se.tetris.infra.integration.*' --rerun-tasks
```

**테스트 제한:** 제공된 이전 ZIP의 `Game.java`는 PR#92 이전의 `Board` API라서, Linux 독립 검증은 별도 *임시 Core 복사본*에서 `boolean[][]` 메서드를 재현해 진행했다. 그 복사본은 패치에 포함하지 않는다. 사용자의 실제 Mac 최신 Core에서는 이미 `boolean[][]` 시그니처가 확인되었으며, 최종 JUnit 검증은 Mac에서 수행해야 한다.

## 아직 완료가 아닌 것

1. 현재 프로젝트 파일로는 최신 UI `P2PGame.java` / 로비/결과 Controller를 확인할 수 없음 → 실제 `private` TODO 호출부 자동 병합 불가
2. 두 컴퓨터의 실제 대전 시연, UI 200ms 표시 지연 검증 미완료
3. 네트워크 랙 상태 전용 UI 콜백/표시(`onMatchStatus`는 RTT 숫자만 표시)는 UI 후속 연결 필요
4. START 수신 시각의 미세한 차이와 종료 직전 점수 스냅샷의 최신성은 실환경에서 최종 확인 필요
5. Core/UI의 최신 전체 테스트 및 JaCoCo 70% 이상 충족 여부 미확정

**UI 최신 소스가 확보되면** 기존 `P2PGame.java`의 TODO만 채워 진짜 화면 연결을 완성하고, 그 상태에서 최종 검증해야 한다.

# Team14 P2P UI — Infra 실제 연결 (v7)

기준: 사용자가 제공한 `Team14-main-final-ui.zip` (`44ea405...`)에 포함된 UI / Infra v6.
Core·UI 명세서의 공개 콜백 및 실제 P2PGame.java 메서드 시그니처를 기준으로 연결했다.

## 수정 파일

- `src/main/java/seoultech/se/tetris/ui/P2PGame.java`: P2PUiCoordinator의 UiPort를 기존 공개 UI 콜백으로 위임. 기존 UI 메서드를 재사용하고 3차 게임 로직·프로토콜·FXML은 변경하지 않음.
- `onServerIp(String)` UI 수신 메서드 신규 추가. 서버 생성 성공 후 실제 IP를 라벨에 표시.

## 실제 연결 내역

1. P2P 화면 생성 시 coordinator 초기화 및 최근 IP 조회.
2. 서버 생성/클라이언트 IP 접속: `requestConnect` -> `infra.requestConnect` -> 연결 성공/실패 콜백.
3. 서버 IP, 최근 IP, Ready, 아이템/시간제한 모드 선택, 로비 상태 및 양측 Ready 자동 시작 연결.
4. P2P 보드·NEXT·점수·상대 공격 대기열은 coordinator가 변환해 `onOpponentState`로 전달.
5. 게임 프레임 전 공격 적용: `beforeGameUpdate` -> `infra.beforeGameUpdate(game)`.
6. 로컬 게임 상태 수집·송신: `afterGameUpdate` -> `infra.afterGameUpdate(game)`.
7. 줄 삭제 완료 후 공격 소진·송신: `afterLinesCleared` -> `infra.afterLinesCleared(game)`; UI에서 `game.attack()` 중복 호출 금지.
8. 로컬 게임오버, 서버 확정 결과, 공통 타이머·RTT, 재대전, 연결 오류·단절 통지 및 종료 시 소켓 정리.

## 명시적 역할/동작

- **서버와 클라이언트는 양측 Ready가 되면 Infra에서 자동 시작**한다. 로비의 Start 버튼은 별도의 START 이벤트를 전송하거나 게임을 이중 실행하지 않는다.
- **각 PC는 내 Game 하나만 조작**한다. 상대 스냅샷은 별도 Core Game 없이 화면 표시 전용이다.
- 연결 성공 판정은 서버가 리슨을 시작한 시점이 아니라 **실제 peer 연결 완료** 시점이다.
- 네트워크 수신 스레드는 Core Game을 직접 수정하지 않고, 공격을 큐에 보관했다가 JavaFX 게임 진행 훅에서 적용한다.
- 통신 프로토콜은 기존 v6 (VERSION 3)를 그대로 사용한다. 양쪽 PC 버전 일치가 필요하다.
- UI의 `P2PLobby`, `MultiPlayUI`, `Result`, `P2PError` 및 Core 소스는 수정하지 않았다.

## 검증

- `bash scripts/test-p2p-standalone.sh`
- `bash scripts/test-p2p-advanced.sh`
- `bash scripts/test-p2p-game-bridge.sh`
- `bash scripts/test-p2p-core-api.sh`
- `bash scripts/test-p2p-ui-coordinator.sh`
- `./gradlew test --tests 'seoultech.se.tetris.infra.network.*' --tests 'seoultech.se.tetris.infra.integration.*' --rerun-tasks`
- `./gradlew clean test jacocoTestReport` 및 실제 두 PC에서 시연 (이 단계는 별도 필수)

이 환경에서는 Gradle 9.8.1/JavaFX 런타임 다운로드가 불가능하여 전체 JavaFX 실행 및 JUnit을 재검증하지 못했다. 독립 통신 테스트 5종은 통과했고, 수정된 P2PGame.java는 실제 Core/Infra 및 API 호환 JavaFX/UI 스텁으로 `javac --release 21` 컴파일 확인했다. 스텁 컴파일은 실제 JavaFX 앱 실행을 증명하지 않는다.

## 남은 점검

- P2P UI를 실제 실행하여 서버 생성·IP 접속·Ready 자동 시작·키 입력·보드·공격·승패·재대전·접속 종료까지 확인.
- 실제 두 PC 간 RTT, 화면 갱신 시간(요구사항 200ms 이내), 연결 단절 UX 검증.
- 전체 JUnit/JaCoCo 70% 이상 최종 확인.
- 현재 UI는 RTT 수치를 표시한다. 실제 '지연 중' 문구나 별도 지연 상태 UI가 필수라면 추후 표시 개선이 필요할 수 있다.

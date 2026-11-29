# Team14 Infra: PR #92 boolean[][] 공격 API 대응

## 적용 대상과 주의사항

Core 담당자 공지 및 기존 `대전 API 및 연동 흐름.md` 기준:

- 이전: `Board Game.attack()` / `void Game.attacked(Board)`
- PR #92 이후: `boolean[][] Game.attack()` / `void Game.attacked(boolean[][])`
- `true` = 공격 셀, `false` = 빈칸; `[행][열]`, 열 10개, 0행은 공격 없음

**이 패치는 PR #92의 변경이 포함된 `Game.java`와 함께 적용해야 컴파일됩니다.**
이전 업로드 ZIP의 `Game.java`는 `Board` 시그니처이므로, 해당 버전에 패치만 적용하면 `javac`/Gradle에서 타입 오류가 납니다.
Core PR #92의 실제 소스는 이 패치를 만들 때 직접 확인하지 못했고, 알려진 시그니처를 재현한 테스트용 Core 복사본으로 검증했습니다.

## 변경 사항

1. `CoreAttackAdapter.fromBooleanRows(boolean[][])`: Core 공격을 `AttackPatternDTO`로 변환. `true -> '#'`, `false -> '.'`. 0행은 전송 없음; 1~10행, 각 행 10열 확인.
2. `CoreAttackAdapter.toBooleanRows(AttackPatternDTO)`: 네트워크 패턴을 새 `boolean[][]`로 복원해 `Game.attacked(boolean[][])`에 전달.
3. `P2PGameBridge.afterDeleteCells(game)`: `game.attack()`의 새 반환형을 변환해 기존 송신·재시도 큐를 유지.
4. `P2PGameBridge.applyReceivedAttacks(game)`: 소켓 스레드에서 큐에 넣은 공격을 게임 프레임 스레드에서 적용.
5. 기존 JUnit 테스트와 독립 Core API 스모크 테스트를 새 시그니처로 수정.
6. **기존 TCP 프레임/공격 DTO/프로토콜 버전 2는 변경하지 않음.** Core 내부 Java 자료형만 변경됨.

## 호출 위치 (UI 연동 시)

```java
// 매 프레임, 게임 업데이트 스레드에서:
bridge.applyReceivedAttacks(game);
bridge.flushOutgoingAttacks();
// ... 이동/틱 등 처리 ...
bridge.captureLocalGame(game);

// 삭제 애니메이션 완료 후, 한 번만:
game.deleteCells();
bridge.afterDeleteCells(game);  // 내부에서 game.attack() 한 번 소비
bridge.captureLocalGame(game);
```

`attack()`은 호출할 때마다 Core의 대기 공격을 소비하므로 UI에서 별도로 `attack()`을 호출하지 않아야 합니다.
수신 `onRemoteAttack()`은 알림용이므로 여기에서 `attacked()`를 직접 호출하면 중복 적용됩니다.

## Mac 적용 순서

PR #92가 `main`에 병합되어 `origin/main`의 `Game.java`가 새 자료형으로 바뀐 것을 확인한 다음:

```bash
cd ~/Desktop/SeoulTech-SE-Tetris-Ref-14
git switch feature/infra-req3-p2p-foundation
git status -sb
git fetch origin
git merge origin/main
unzip -o ~/Desktop/Team14_Req3_Infra_PR92_BooleanAttack_Patch.zip -d .
bash scripts/test-p2p-standalone.sh
bash scripts/test-p2p-advanced.sh
bash scripts/test-p2p-game-bridge.sh
bash scripts/test-p2p-core-api.sh
./gradlew test --tests 'seoultech.se.tetris.infra.network.*' --tests 'seoultech.se.tetris.infra.integration.*' --rerun-tasks
```

`git status -sb`에 기존 작업의 미커밋 변경이 있거나 `git merge origin/main`에서 충돌이 나면 먼저 내용을 확인하세요. PR #92가 아직 병합되지 않았다면 `git merge origin/main`만으로 새 Core 시그니처가 들어오지 않습니다. **현재 Core 버전이 기존 `Board` 시그니처이면 패치를 먼저 적용하지 마세요.**

검증 통과 후 이번 패치 파일만 스테이징해 커밋하고 기존 Infra 브랜치에 push하면 열려 있는 PR에 반영됩니다.

## 검증 범위

- 변경 전 Core `Game.java`에 PR #92 시그니처·`true/false` 동작을 **테스트용으로만** 재현해 Java 21 컴파일 확인
- 기본·고급·Game bridge·Core 공격 독립 테스트 4종 통과
- Core 공격 자료형 변환 테스트 및 TCP 통합 테스트(간이 JUnit 러너) 4개 통과
- 아직 미검증: PR #92의 실제 Core 구현과 직접 컴파일, macOS Gradle 공식 JUnit, 실제 UI·두 PC 전송

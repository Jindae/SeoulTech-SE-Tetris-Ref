package seoultech.se.tetris.game;

import java.util.Random;

public class Game {
    // 상수
    // 보드 크기(20x10 고정)
    public static final int ROWS = 20;
    public static final int COLS = 10;
    // 난이도
    public static final int EASY = 1;
    public static final int NORMAL = 2;
    public static final int HARD = 3;
    // 공격 타입
    public static final char ATTACK_CELL = 'A';
    // 내부 상수
    // tick 간격
    private static final int INITIAL_TICK_INTERVAL = 1000; //ms
    private static final int MIN_TICK_INTERVAL = 200;
    // 공격 대기열 줄 수
    private static final int MAX_ATTACK_LINES = 10;
    // 아이템-폭탄 반경
    private static final int BOMB_RADIUS = 2;
    // 회전 보정 이동 칸 수 {행, 열} 0(U), 1(R), 2(D), 3(L)
    private static final int[][][] JLSTZ_CW_KICKS = {
        {{0, 0}, {0, -1}, {-1, -1}, { 2, 0}, { 2, -1}}, // 0 -> 1
        {{0, 0}, {0,  1}, { 1,  1}, {-2, 0}, {-2,  1}}, // 1 -> 2
        {{0, 0}, {0,  1}, {-1,  1}, { 2, 0}, { 2,  1}}, // 2 -> 3
        {{0, 0}, {0, -1}, { 1, -1}, {-2, 0}, {-2, -1}}  // 3 -> 0
    };
    private static final int[][][] I_CW_KICKS = {
        {{0, 0}, {0, -2}, {0,  1}, { 1, -2}, {-2,  1}}, // 0 -> 1
        {{0, 0}, {0, -1}, {0,  2}, {-2, -1}, { 1,  2}}, // 1 -> 2
        {{0, 0}, {0,  2}, {0, -1}, {-1,  2}, { 2, -1}}, // 2 -> 3
        {{0, 0}, {0,  1}, {0, -2}, { 2,  1}, {-1, -2}}  // 3 -> 0
    };
    private static final int[][] IN_PLACE = {{0, 0}};
    // 점수 관련
    private static final int DROP_SCORE_STEP = 200;
    private static final int PERFECT_CLEAR_BONUS = 1000;

    // 필드
    // Mino 블럭 타입(일반)
    private final char[] minoTypes = {'L', 'J', 'T', 'S', 'Z', 'O', 'I'};
    private final char[] itemTypes = {Mino.LINE_CLEAR, Mino.WEIGHT, Mino.COLUMN_CLEAR, Mino.BOMB, Mino.REPLICATION};
    private Random random;

    // 보드&블럭 관리
    private final Board board;
    private Mino nextMino;
    private Mino currentMino;
    private Mino subMino;

    private int tickInterval;

    private int score;
    private int lines;
    private int level;

    private int combo;

    private int givenItemNumber;

    private int difficulty;
    private boolean itemMode;
    private boolean battleMode;

    private boolean isPaused;
    private boolean isGameover;
    private boolean isWaitingDelete;

    private boolean[][] deleteWaitingCells;
    private Board attackLines;
    private Board attackedLines;
    private int attackedLinesCount;



    public Game(int difficulty, boolean itemMode) {
        this(difficulty, itemMode, false);
    }

    public Game(int difficulty, boolean itemMode, boolean battleMode) {
        board = new Board(ROWS, COLS);
        random = new Random(); // seed 고정 가능
        score = 0;
        lines = 0;
        combo = 0;
        givenItemNumber = 0;
        this.difficulty = difficulty;
        this.itemMode = itemMode;
        this.battleMode = battleMode;
        updateLevel();
        updateTickInterval();
        isPaused = false;
        isGameover = false;
        isWaitingDelete = false;
        deleteWaitingCells = null;
        attackLines = null;
        attackedLines = new Board(MAX_ATTACK_LINES, COLS);
        attackedLinesCount = 0;

        subMino = null;
        nextMino = new Mino(selectMinoType());
        createNewMino();
    }

    // // 사용 가능성이 있으므로 유지
    // public void startGame() {
    //     if (currentMino == null) {
    //         createNewMino();
    //     }
    // }
    
    // if (!checkCanOperate()) return;
    //  if (!checkCanOperate() || currentMino == null) return;
    public boolean checkCanOperate() {
        return !isPaused && !isGameover && !isWaitingDelete;
    }


    private char selectMinoType() {
        int bound = difficulty == EASY ? 72 : difficulty == HARD ? 68 : 70;
        int index = random.nextInt(bound) / 10;

        if (index < 6) {
            return minoTypes[index];
        }
        return minoTypes[6];
    }
    private void createNewMino() {
        if (isGameover) return;

        currentMino = nextMino;
        
        if (subMino != null) {
            nextMino = subMino;
            subMino = null;
        }
        else {
            if (itemMode && (lines / 10 > givenItemNumber)) {
                createItemMino();
                givenItemNumber++;
            }
            else {
                nextMino = new Mino(selectMinoType());
            }

        }

        if (board.canPlace(currentMino, currentMino.getRow(), currentMino.getCol())) return;
        else if (board.canPlace(currentMino, currentMino.getRow() - 1, currentMino.getCol())) currentMino.moveUp();
        else gameover();
    }
    private void createItemMino() {
        char itemType = itemTypes[random.nextInt(itemTypes.length)];
        nextMino = new Mino(selectMinoType(), itemType);

        if (itemType == Mino.COLUMN_CLEAR) {
            subMino = new Mino('I');
        }
    }



    // getter
    // 화면 표시용
    public Cell[][] getDisplayBoard() {
        Cell[][] tempBoard = board.getBoardCopy();

        if (currentMino == null) {
            return tempBoard;
        }

        for (int r = 0; r < currentMino.getHeight(); r++) {
            for (int c = 0; c < currentMino.getWidth(); c++) {
                Cell cell = currentMino.getCell(r, c);
                if (!cell.isEmpty()) {
                    tempBoard[currentMino.getRow() + r][currentMino.getCol() + c] = cell;
                }
            }
        }
        return tempBoard;
    }
    public Cell[][] getNextMino() {
        Cell[][] tempMino = new Cell[nextMino.getHeight()][nextMino.getWidth()];
        for (int r = 0; r < nextMino.getHeight(); r++) {
            for (int c = 0; c < nextMino.getWidth(); c++) {
                tempMino[r][c] = nextMino.getCell(r, c);
            }
        }
        return tempMino;
    }
    public Cell[][] getAttackedLines() {
        return attackedLines.getBoardCopy();
    }

    // 드랍 틱 간격(줄 삭제 시에만 한번씩 확인하면 됨)
    public int getTickInterval() {
        return tickInterval;
    }

    public int getScore() {
        return score;
    }
    public int getLines() {
        return lines;
    }
    public int getLevel() {
        return level;
    }

    public int getCombo() {
        return combo;
    }

    public int getDifficulty() {
        return difficulty;
    }
    public boolean getItemMode() {
        return itemMode;
    }

    public boolean getIsPaused() {
        return isPaused;
    }
    public boolean getIsGameover() {
        return isGameover;
    }
    // UI에서는 getIsWaitingDelete()를 체크하다 true면 (애니처리중에는 확인X)
    // getDeleteWaitingCells() 호출해서 애니메이션 처리 후 
    // deleteCells() 호출
    public boolean getIsWaitingDelete() {
        return isWaitingDelete;
    }
    public boolean[][] getDeleteWaitingCells() {
        if (deleteWaitingCells == null) return null;
        boolean[][] temp = new boolean[ROWS][COLS];
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                temp[r][c] = deleteWaitingCells[r][c];
            }
        }
        return temp;
    }
    // 고정-Mino 생성 사이에 tick 타이머 초기화 방지용
    public boolean hasCurrentMino() {
        return currentMino != null;
    }



    // moveCheck&move
    public void moveLeft() {
        if (!checkCanOperate() || currentMino == null || checkWeightContact()) return;

        if (board.canPlace(currentMino, currentMino.getRow(), currentMino.getCol() - 1)) {
            currentMino.moveLeft();
        }
    }

    public void moveRight() {
        if (!checkCanOperate() || currentMino == null || checkWeightContact()) return;

        if (board.canPlace(currentMino, currentMino.getRow(), currentMino.getCol() + 1)) {
            currentMino.moveRight();
        }
    }

    private boolean checkWeightContact() {
    if (currentMino.getItemType() != Mino.WEIGHT) return false;

    if (!board.canPlace(
            currentMino,
            currentMino.getRow() + 1,
            currentMino.getCol())) {
        currentMino.setContacted();
    }

    return currentMino.getContacted();
}

    // softdrop(수동낙하)
    public void moveDown() {    
        if (!checkCanOperate() || currentMino == null) return;

        if (board.canPlace(currentMino, currentMino.getRow() + 1, currentMino.getCol())) {
            currentMino.moveDown();
            dropScore();
        }
        else {  // 아래로 가야하는데 못가면 고정
            currentMino.setContacted();
            placeMino();
        }
    }

    // harddrop(즉시고정)
    public void harddrop() {
        if (!checkCanOperate() || currentMino == null) return;

        while(board.canPlace(currentMino, currentMino.getRow() + 1, currentMino.getCol())){
            currentMino.moveDown();
            dropScore();
        }
        currentMino.setContacted();
        Mino droppingMino = currentMino;
        // 무게추일 시 계속 반복해서 바닥까지 가야함
        while (currentMino == droppingMino && !isGameover) {
            placeMino();
        }
    }

    // 자동낙하(낙하 틱 당 행동이 추가될 경우를 대비)
    public void tick() {
        if (!checkCanOperate()) return;

        if (currentMino == null) {
            createNewMino();
            return;
        }
        moveDown();
    }

    // 현재 블럭 고정
    private void placeMino() {
        // 고정하면 안되는 아이템 처리
        if (currentMino.getItemType() == Mino.REPLICATION) {
            subMino = nextMino;
            nextMino = null;

            if (currentMino.getRow() >= ROWS-1) {
                nextMino = new Mino(subMino.getType());
            }
            else {
                Cell bottom = board.getCell(currentMino.getRow()+1, currentMino.getCol());
                if (bottom.getType() == ATTACK_CELL) nextMino = new Mino(subMino.getType());
                else nextMino = new Mino(bottom.getType());
            }

            currentMino = null;
            applyAttack();
            createNewMino();
            return;
        }
        if (currentMino.getItemType() == Mino.WEIGHT) {
            // 바로 아래 4칸 빈칸으로 초기화 후 아래로 이동
            if (currentMino.getRow() < ROWS-2) {
                for (int i=0; i<4; i++) {
                    board.setCell(currentMino.getRow()+2, currentMino.getCol()+i, new Cell());
                }
                currentMino.moveDown();
                dropScore();
            }
            // 바닥에서는 무게추 블럭 제거
            else {
                currentMino = null;
                applyAttack();
                createNewMino();
            }
            return;
        }

        Cell[][] temp = null;
        if (battleMode) temp = board.getBoardCopy();
        board.fixMino(currentMino);
        currentMino = null;
        
        // 삭제 필요 칸 탐색 함수
        int[] fullLines = searchDeleteCells();
        // (-> 삭제 필요 칸 존재시 UI에 전달, isWaitingDelete = true;
        // -> UI에서 삭제 함수 실행, isWaitingDelete = false; )
        if (battleMode){
            if (fullLines.length >= 2) {
                attackLines = new Board(fullLines.length, COLS);
                for (int i = 0; i < fullLines.length; i++) {
                    for(int c = 0; c < COLS; c++) {
                        if (!temp[fullLines[i]][c].isEmpty()) {
                            attackLines.setCell(i, c, new Cell(ATTACK_CELL));
                        }
                        else attackLines.setCell(i, c, new Cell());
                    }
                }
            } 
        }
    }


    // rotateCheck&rotate
    public void rotateCW() {
        if (!checkCanOperate() || currentMino == null || currentMino.getItemType() == Mino.WEIGHT) return;

        Cell[][] rotated = currentMino.createRotatedCW();
        int state = currentMino.getRotationState();

        int[][] kicks = switch (rotated.length) {
            case 3 -> JLSTZ_CW_KICKS[state];
            case 4 -> I_CW_KICKS[state];
            default -> IN_PLACE;
        };

        for (int[] kick : kicks) {
            int row = currentMino.getRow() + kick[0];
            int col = currentMino.getCol() + kick[1];

            if (board.canPlace(rotated, row, col)) {
                currentMino.applyRotationCW(rotated, row, col);
                return;
            }
        }
    }

    
    private int[] searchDeleteCells() {
        deleteWaitingCells = new boolean[ROWS][COLS];

        int fullLineCount = 0;
        int[] tempFullLines = new int[10]; 
        for (int r = 0; r < ROWS; r++) {
            boolean fullLine = true;
            
            for (int c = 0; c < COLS; c++) {
                Cell cell = board.getCell(r, c);

                if (cell.isEmpty()) {
                    fullLine = false;
                    continue;
                }

                if (cell.isItem()) {
                    // switch-case로 작동시키기, bomb, lineClear, columnClear 작동
                    switch (cell.getType()) {
                        case Mino.LINE_CLEAR:
                            for (int i = 0; i < COLS; i++) {
                                deleteWaitingCells[r][i] = true;
                            }
                            break;
                            
                        case Mino.COLUMN_CLEAR:
                            for (int i = 0; i < ROWS; i++) {
                                deleteWaitingCells[i][c] = true;
                            }
                            break;
                        
                        case Mino.BOMB:
                            for (int row = Math.max(0, r - BOMB_RADIUS); row <= Math.min(ROWS - 1, r + BOMB_RADIUS); row++) {
                                for (int col = Math.max(0, c - BOMB_RADIUS); col <= Math.min(COLS - 1, c + BOMB_RADIUS); col++) {
                                    deleteWaitingCells[row][col] = true;
                                }
                            }
                            break;
                        
                        default:
                            break;
                    }

                    isWaitingDelete = true;
                }
            }

            if (fullLine) {
                isWaitingDelete = true;
                tempFullLines[fullLineCount] = r;
                fullLineCount++;

                for (int c = 0; c < COLS; c++) {
                    deleteWaitingCells[r][c] = true;
                }
            }
        }

        if (!isWaitingDelete) {
            deleteWaitingCells = null;
            combo = 0;
            applyAttack();
            createNewMino();
        }

        int[] fullLines = new int[fullLineCount];
        for (int i=0; i<fullLineCount; i++){
            fullLines[i] = tempFullLines[i];
        }
        return fullLines;
    }

    // UI에서 애니메이션 이후 호출
    public void deleteCells() {
        if (deleteWaitingCells == null || isWaitingDelete == false) return;

        int tempDeleteLines = 0;
        int tempRows = 0;

        for (int r = ROWS - 1; r >= tempRows; r--) {
            boolean fullLine = true;
            for (int c = 0; c < COLS; c++) {
                if (!deleteWaitingCells[r][c]) {
                    fullLine = false;
                    continue;
                }

                board.setCell(r, c, new Cell());
                
            }

            if (fullLine) {
                for (int i = r; i >= tempRows + 1; i--) {
                    for (int c = 0; c < COLS; c++) {
                        board.setCell(i, c, board.getCell(i-1, c));

                        deleteWaitingCells[i][c] = deleteWaitingCells[i-1][c];

                    }
                }
                for (int c = 0; c < COLS; c++) {
                    board.setCell(tempRows, c, new Cell());
                }

                tempDeleteLines++;
                tempRows++;
                r++;
            }
        }

        // 삭제에 따른 처리
        if (tempDeleteLines > 0) {
            combo++;

            int tempScore = 0;
            tempScore += lineScore(tempDeleteLines);
            if (board.isEmpty()) tempScore += PERFECT_CLEAR_BONUS;

            score += switch (combo) {
                case 1 -> tempScore;
                case 2 -> tempScore *12/10;
                case 3 -> tempScore *15/10;
                default -> tempScore *2;
            };

            lines += tempDeleteLines;
            updateLevel();
            updateTickInterval();
        }
        else combo = 0;

        deleteWaitingCells = null;
        isWaitingDelete = false;
        applyAttack();
        createNewMino();
    }
    

    // 대전모드 공격/수신
    public boolean[][] attack() {
        if(attackLines == null) return new boolean[0][COLS];
        Cell[][] temp = attackLines.getBoardCopy();
        attackLines = null;

        boolean[][] returnResult = new boolean[temp.length][COLS];
        for (int r=0; r < temp.length; r++){
            for (int c=0; c < COLS; c++) {
                returnResult[r][c] = !temp[r][c].isEmpty();
            }
        }
        return returnResult;
    }
    public void attacked(boolean[][] attack) {
        int attackRows = attack.length;
        if (attackRows == 0) return;
        
        for (int i=0; i<attackRows; i++){
            if (attackedLinesCount >= MAX_ATTACK_LINES) break;

            for (int j = MAX_ATTACK_LINES - attackedLinesCount; j < MAX_ATTACK_LINES; j++) {
                for (int k=0; k<COLS; k++) {
                    attackedLines.setCell(j-1, k, attackedLines.getCell(j, k));
                }
            }

            for (int c=0; c < COLS; c++) {
                if (attack[i][c]) attackedLines.setCell(MAX_ATTACK_LINES - 1, c, new Cell(ATTACK_CELL));
                else attackedLines.setCell(MAX_ATTACK_LINES - 1, c, new Cell());
            }
            
            attackedLinesCount++;
        }
    }

    private void applyAttack() {
        if (attackedLinesCount == 0) return;

        for (int r=0; r < attackedLinesCount; r++){
            for (int c=0; c<COLS; c++){
                if (!board.getCell(r, c).isEmpty()) {
                    gameover();
                    break;
                }
            }                
        }

        for (int r = attackedLinesCount; r < ROWS; r++) {
            for(int c=0; c < COLS; c++) {
                board.setCell(r - attackedLinesCount, c, board.getCell(r,c));
            }
        }
        

        while (attackedLinesCount > 0) {
            for (int c=0; c < COLS; c++) {
                board.setCell(ROWS - attackedLinesCount, c, attackedLines.getCell(MAX_ATTACK_LINES - attackedLinesCount, c));
                attackedLines.setCell(MAX_ATTACK_LINES - attackedLinesCount, c, new Cell());
            }
            attackedLinesCount--;
        }
    }


    // 삭제된 줄 수에 따른 레벨 기준(5 15 30 50 ...)
    private void updateLevel() {
        int t = 0;
        int i = 0;
        do {
            t += (i+1) * 5;
            i++;
        } while(t <= lines);

        level = i;
    }

    private void updateTickInterval() {
        int decr = difficulty == EASY ? 80 : difficulty == HARD ? 120 : 100;

        tickInterval = Math.max(INITIAL_TICK_INTERVAL - decr * (level-1), MIN_TICK_INTERVAL);
    }



    private void dropScore() {
        score += 1 + Math.ceilDiv(INITIAL_TICK_INTERVAL - tickInterval, DROP_SCORE_STEP);
    }
    private int lineScore(int lines) {
        if (lines <= 0 ) return 0;
        return switch(lines) {
            case 1 -> 100;
            case 2 -> 300;
            case 3 -> 600;
            default -> 1000;
        };
    }


    public void pause() {
        isPaused = true;
    }

    public void resume() {
        isPaused = false;
    }

    public void gameover() {
        isGameover = true;
    }
}

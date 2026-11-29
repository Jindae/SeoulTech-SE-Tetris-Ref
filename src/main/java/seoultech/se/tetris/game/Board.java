package seoultech.se.tetris.game;

public class Board {
    // 보드 전체 칸 배열
    private final Cell[][] board;

    // 보드 행렬 길이
    private final int rows;
    private final int cols;


    // 보드 크기에 맞게 배열생성 및 빈칸으로 초기화
    public Board(int rows, int cols) {
        this.rows = rows;
        this.cols = cols;
        board = new Cell[rows][cols];
        for (int row = 0; row < board.length; row++) {
            for (int col = 0; col < board[row].length; col++) {
                board[row][col] = new Cell();
            }
        }
    }


    // board의 크기 조회 용 getter
    public int getRows() {return rows;}
    public int getCols() {return cols;}

    // 보드 각 칸(cell) 조회
    public Cell getCell(int row, int col) {
        return board[row][col];
    }
    
    // 퍼펙트 클리어 확인용
    public boolean isEmpty() {
        for (Cell[] row : board) {
            for (Cell cell : row) {
                if (!cell.isEmpty()) return false;
            }
        }
        return true;
    }

    // 보드 자체를 copy해서 반환(조회) - 본래의 보드 배열 영향&접근 X
    public Cell[][] getBoardCopy() {
        Cell[][] copy = new Cell[rows][cols];
        for (int row = 0; row < board.length; row++) {
            for (int col = 0; col < board[row].length; col++) {
                Cell temp = board[row][col];
                copy[row][col] = new Cell(temp.getMark(), temp.isItem(), temp.getType());
            }
        }
        return copy;
    }


    // arg로 mino를 받는건 move용, cell[][]을 받는건 rotate용
    public boolean canPlace(Mino mino, int row, int col) {
        for (int r = 0; r < mino.getHeight(); r++) {
            for (int c = 0; c < mino.getWidth(); c++){
                if (mino.getCell(r, c).isEmpty()) {
                    continue;
                }

                int boardRow = row + r;
                int boardCol = col + c;

                if (boardRow < 0 || boardRow >= rows || boardCol < 0 || boardCol >= cols) {
                    return false;
                }

                if (!board[boardRow][boardCol].isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }

    public boolean canPlace(Cell[][] shape, int row, int col) {
        for (int r = 0; r < shape.length; r++) {
            for (int c = 0; c < shape[r].length; c++){
                if (shape[r][c].isEmpty()) {
                    continue;
                }

                int boardRow = row + r;
                int boardCol = col + c;

                if (boardRow < 0 || boardRow >= rows || boardCol < 0 || boardCol >= cols) {
                    return false;
                }

                if (!board[boardRow][boardCol].isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }


    public void fixMino(Mino mino) {
        for (int r = 0; r < mino.getHeight(); r++) {
            for (int c = 0; c < mino.getWidth(); c++) {
                Cell cell = mino.getCell(r, c);
                if (!cell.isEmpty()) {
                    board[mino.getRow() + r][mino.getCol() + c] = cell;
                }
            }
        }
    }


    public void setCell(int row, int col, Cell cell) {
        board[row][col] = cell;
    }
}

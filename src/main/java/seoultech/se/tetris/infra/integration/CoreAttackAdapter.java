package seoultech.se.tetris.infra.integration;

import seoultech.se.tetris.game.Game;
import seoultech.se.tetris.infra.network.AttackPatternDTO;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Converts Core's boolean[][] attack API to the existing P2P attack DTO.
 * true = attack block, false = hole; rows run top to bottom.
 * This class does not modify Core's attack queue or timing rules.
 */
public final class CoreAttackAdapter {
    private CoreAttackAdapter() {}

    /**
     * Core Game.attack() -> wire DTO. A zero-row array means no attack.
     * Core's attack() consumes its outgoing buffer, so call only once per deletion.
     */
    public static Optional<AttackPatternDTO> fromBooleanRows(boolean[][] attack) {
        Objects.requireNonNull(attack, "attack");
        if (attack.length == 0) return Optional.empty();
        if (attack.length > 10) throw new IllegalArgumentException("Attack exceeds 10 rows");
        List<String> rows = new ArrayList<>(attack.length);
        for (boolean[] sourceRow : attack) {
            if (sourceRow == null || sourceRow.length != Game.COLS)
                throw new IllegalArgumentException("Attack rows must contain exactly 10 cells");
            StringBuilder row = new StringBuilder(Game.COLS);
            for (boolean occupied : sourceRow) row.append(occupied ? '#' : '.');
            rows.add(row.toString());
        }
        return Optional.of(new AttackPatternDTO(rows));
    }

    /** Wire DTO -> new Core boolean[][], suitable for Game.attacked(boolean[][]). */
    public static boolean[][] toBooleanRows(AttackPatternDTO attack) {
        Objects.requireNonNull(attack, "attack");
        boolean[][] result = new boolean[attack.rows().size()][Game.COLS];
        for (int r = 0; r < result.length; r++) {
            String row = attack.rows().get(r);
            for (int c = 0; c < Game.COLS; c++) result[r][c] = row.charAt(c) == '#';
        }
        return result;
    }
}

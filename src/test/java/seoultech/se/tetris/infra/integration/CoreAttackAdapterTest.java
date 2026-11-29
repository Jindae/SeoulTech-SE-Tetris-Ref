package seoultech.se.tetris.infra.integration;

import org.junit.jupiter.api.Test;
import seoultech.se.tetris.game.Cell;
import seoultech.se.tetris.game.Game;
import seoultech.se.tetris.infra.network.AttackPatternDTO;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CoreAttackAdapterTest {
    @Test void booleanCoreAttackToDtoAndBackPreservesHolesAndRowOrder() {
        boolean[][] original = new boolean[2][Game.COLS];
        for (int r = 0; r < original.length; r++) {
            for (int c = 0; c < Game.COLS; c++) original[r][c] = c != r && c != r + 3;
        }
        AttackPatternDTO encoded = CoreAttackAdapter.fromBooleanRows(original).orElseThrow();
        assertEquals(List.of(".##.######", "#.##.#####"), encoded.rows());
        boolean[][] decoded = CoreAttackAdapter.toBooleanRows(encoded);
        assertArrayEquals(original, decoded);
        assertEquals(encoded, CoreAttackAdapter.fromBooleanRows(decoded).orElseThrow());

        // The adapter must never return mutable references into the DTO.
        decoded[0][0] = true;
        assertEquals(".##.######", encoded.rows().get(0));

        Game game = new Game(Game.NORMAL, false, true);
        game.attacked(CoreAttackAdapter.toBooleanRows(encoded));
        var pending = GameSnapshotAdapter.capture(game);
        assertEquals(10, pending.pendingAttacks().size());
        assertEquals(encoded.rows(), pending.pendingAttacks().subList(8, 10));
        Cell[][] remote = GameSnapshotAdapter.decodePendingAttacks(pending);
        assertEquals(Game.ATTACK_CELL, remote[9][0].getType());
        assertTrue(remote[9][1].isEmpty());
    }

    @Test void zeroRowAttackIsNotSent() {
        assertTrue(CoreAttackAdapter.fromBooleanRows(new boolean[0][Game.COLS]).isEmpty());
    }

    @Test void invalidAttackShapesAreRejected() {
        assertThrows(NullPointerException.class, () -> CoreAttackAdapter.fromBooleanRows(null));
        assertThrows(IllegalArgumentException.class, () -> CoreAttackAdapter.fromBooleanRows(new boolean[11][Game.COLS]));
        assertThrows(IllegalArgumentException.class, () -> CoreAttackAdapter.fromBooleanRows(new boolean[][]{null}));
        assertThrows(IllegalArgumentException.class, () -> CoreAttackAdapter.fromBooleanRows(new boolean[][]{new boolean[9]}));
        assertThrows(IllegalArgumentException.class, () -> CoreAttackAdapter.fromBooleanRows(new boolean[][]{new boolean[11]}));
        assertThrows(NullPointerException.class, () -> CoreAttackAdapter.toBooleanRows(null));
    }
}

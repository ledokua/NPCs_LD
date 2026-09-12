package net.ledok.npcsld.compat.dungeondifficulty;

import net.dungeon_difficulty.logic.ItemScaling;
import net.ledok.npcsld.api.NpcsLdAddon;
import net.ledok.npcsld.dialog.action.GiveItemAction;

/**
 * Dungeon Difficulty: no types of its own — it plugs its item scaler into the vanilla give-item action,
 * which then grows a "power level" field in the editor. Items that Dungeon Difficulty's config doesn't
 * scale (bread) come through unchanged, exactly as its loot scaling would leave them.
 */
public final class DungeonDifficultyCompat implements NpcsLdAddon {
    @Override
    public void register() {
        GiveItemAction.POWER_SCALER = ItemScaling::scale;
    }
}

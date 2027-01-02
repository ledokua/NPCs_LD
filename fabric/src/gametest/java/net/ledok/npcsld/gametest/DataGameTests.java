package net.ledok.npcsld.gametest;

import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.ledok.npcsld.dialog.PlayerFlagsData;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import java.io.IOException;
import java.nio.file.Path;

import static net.ledok.npcsld.gametest.Tester.*;

public class DataGameTests implements FabricGameTest {
    private static CompoundTag flags(Path dir, String player) throws IOException {
        return NbtIo.readCompressed(dir.resolve("flags.dat"), NbtAccounter.unlimitedHeap()).getCompound("data").getCompound("players").getCompound(player);
    }

    /**
     * A crash after this: who left has in the file what their player file has, and who stayed has what theirs had at the last
     * autosave.
     */
    @GameTest(template = EMPTY_STRUCTURE)
    public void whoLeavesIsSavedAndNobodyElse(GameTestHelper helper) throws IOException {
        Tester leaves = new Tester(helper), stays = new Tester(helper);
        leaves.flag("gt_reward", "taken");
        stays.flag("gt_reward", "taken");
        Path dir = PlayerFlagsData.worldDataDir(leaves.player.server);
        leaves.leave();
        check(flags(dir, leaves.player.getStringUUID()).toString().contains("gt_reward"), "the one who left is in the file");
        check(!flags(dir, stays.player.getStringUUID()).toString().contains("gt_reward"), "the one who is still there is not");
        stays.leave();
        check(flags(dir, leaves.player.getStringUUID()).toString().contains("gt_reward") && flags(dir, stays.player.getStringUUID()).toString().contains("gt_reward"), "both are now");
        helper.succeed();
    }
}

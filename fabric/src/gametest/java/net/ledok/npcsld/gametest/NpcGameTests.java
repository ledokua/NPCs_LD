package net.ledok.npcsld.gametest;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.ledok.npcsld.npc.NpcEntity;
import net.ledok.npcsld.npc.NpcsLdEntities;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import static net.ledok.npcsld.gametest.Tester.*;

public class NpcGameTests implements FabricGameTest {
    private static NpcEntity npc(GameTestHelper helper, String dialog) {
        for (int x = 0; x < 8; x++) for (int z = 0; z < 8; z++) helper.setBlock(x, 1, z, net.minecraft.world.level.block.Blocks.STONE);
        NpcEntity npc = helper.spawn(NpcsLdEntities.npc(), new Vec3(4.5, 2, 4.5));
        if (!dialog.isEmpty()) npc.update(d -> d.withDialog(java.util.Optional.of(id(dialog))));
        return npc;
    }

    @GameTest(template = EMPTY_STRUCTURE, timeoutTicks = 100)
    public void nothingMovesAnNpcAway(GameTestHelper helper) {
        NpcEntity npc = npc(helper, "");
        helper.runAfterDelay(5, () -> {
            Vec3 before = npc.position();
            npc.setDeltaMovement(1, 0.4, 0.5); // a fishing rod
            npc.hurtMarked = true;
            helper.getLevel().explode(null, npc.getX() - 1, npc.getY(), npc.getZ(), 2, Level.ExplosionInteraction.NONE);
            helper.runAfterDelay(30, () -> {
                check(npc.position().distanceTo(before) < 0.01, "it stands where it stood; it moved by " + npc.position().subtract(before));
                helper.succeed();
            });
        });
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void machinesDoNotTalkAndNameTagsStay(GameTestHelper helper) {
        dialog("hello", line("hello"), "", "hello");
        NpcEntity npc = npc(helper, "hello");
        Tester t = new Tester(helper);
        t.player.moveTo(npc.position());
        FakePlayer machine = FakePlayer.get(helper.getLevel(), t.player.getGameProfile());
        npc.interactAt(machine, Vec3.ZERO, InteractionHand.MAIN_HAND);
        npc.interact(machine, InteractionHand.MAIN_HAND);
        t.isAt("no conversation");

        ItemStack tag = new ItemStack(Items.NAME_TAG, 2);
        tag.set(DataComponents.CUSTOM_NAME, Component.literal("Bob"));
        t.player.setItemInHand(InteractionHand.MAIN_HAND, tag);
        if (!npc.interactAt(t.player, Vec3.ZERO, InteractionHand.MAIN_HAND).consumesAction()) npc.interact(t.player, InteractionHand.MAIN_HAND);
        t.has(Items.NAME_TAG, 2);
        check(!npc.getName().getString().contains("Bob"), "it keeps its own name");
        t.isAt("hello");
        t.done();
    }

    @GameTest(template = EMPTY_STRUCTURE)
    public void theWandEditsInsteadOfTalking(GameTestHelper helper) {
        dialog("hello", line("hello"), "", "hello");
        NpcEntity npc = npc(helper, "hello");
        Tester t = new Tester(helper);
        t.player.moveTo(npc.position());
        t.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.ledok.npcsld.npc.NpcsLdItems.npcWand()));
        var operators = t.player.server.getPlayerList().getOps(); // op() gives level 0 on a test server
        operators.add(new net.minecraft.server.players.ServerOpListEntry(t.player.getGameProfile(), 2, false));
        t.player.interactOn(npc, InteractionHand.MAIN_HAND);
        operators.remove(t.player.getGameProfile());
        t.isAt("no conversation");
        t.player.interactOn(npc, InteractionHand.MAIN_HAND); // to anybody else it is a stick
        t.isAt("hello");
        t.done();
    }

    /** Written by a newer version, or by hand: saving the NPC must not put the default one in its place. */
    @GameTest(template = EMPTY_STRUCTURE)
    public void dataThatCannotBeReadIsKept(GameTestHelper helper) {
        NpcEntity npc = npc(helper, "hello");
        CompoundTag saved = npc.saveWithoutId(new CompoundTag());
        String key = saved.getAllKeys().stream().filter(k -> saved.getCompound(k).contains("dialog")).findFirst().orElseThrow();
        CompoundTag odd = saved.getCompound(key);
        odd.putInt("dialog", 5);
        npc.load(saved);
        check(npc.saveWithoutId(new CompoundTag()).getCompound(key).equals(odd), "what could not be read is written back as it was");
        check(npc.data().dialog().isEmpty(), "and the NPC does without it meanwhile");
        npc.update(d -> d.withDialog(java.util.Optional.of(id("hello"))));
        check(npc.saveWithoutId(new CompoundTag()).getCompound(key).getString("dialog").contains("hello"), "until somebody changes the NPC");
        helper.succeed();
    }
}

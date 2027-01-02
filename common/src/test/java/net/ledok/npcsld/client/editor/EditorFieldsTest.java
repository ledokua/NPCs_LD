package net.ledok.npcsld.client.editor;

import com.mojang.datafixers.util.Either;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.action.Action;
import net.ledok.npcsld.dialog.action.ActionTypes;
import net.ledok.npcsld.dialog.condition.Condition;
import net.ledok.npcsld.dialog.condition.ConditionTypes;
import net.ledok.npcsld.dialog.condition.ItemCondition;
import net.ledok.npcsld.dialog.condition.PartShownCondition;
import net.ledok.npcsld.dialog.node.WaitNode;
import net.ledok.npcsld.dialog.node.GraphNode;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whatever is typed into a form can be saved: the codecs refuse what is out of their range when writing, too. */
class EditorFieldsTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        NpcsLd.bootstrapTypes();
    }

    private static final List<String> TYPED = List.of("-5", "0", "90000", "2000000000", "-", "", "1.5");

    /** Every number field of every form, with numbers nobody should type. */
    @Test
    void numbersStayWithinWhatCanBeSaved() {
        for (var type : ConditionTypes.REGISTRY.all()) {
            Forms.Entry<? extends Condition> entry = Forms.CONDITIONS.get(type);
            if (entry != null && entry.form().isPresent()) numbers(entry, v -> Condition.CODEC.encodeStart(DialogManager.ops(), (Condition) v).getOrThrow());
        }
        for (var type : ActionTypes.REGISTRY.all()) {
            Forms.Entry<? extends Action> entry = Forms.ACTIONS.get(type);
            if (entry != null && entry.form().isPresent()) numbers(entry, v -> Action.CODEC.encodeStart(DialogManager.ops(), (Action) v).getOrThrow());
        }
    }

    private static <T> void numbers(Forms.Entry<T> entry, java.util.function.Consumer<Object> write) {
        for (Forms.Field<T> f : entry.form().orElseThrow().fields()) {
            if (f.kind() != Forms.Field.Kind.INT && f.kind() != Forms.Field.Kind.FLOAT) continue;
            for (String typed : TYPED) {
                try {
                    write.accept(f.set().apply(entry.defaults().get(), typed));
                } catch (RuntimeException e) {
                    throw new AssertionError(entry.label() + ", " + f.label() + ": '" + typed + "'", e);
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> Forms.Field<T> field(Forms.Entry<?> entry, int index) {
        return (Forms.Field<T>) entry.form().orElseThrow().fields().get(index);
    }

    @Test
    void anEmptyScreenPartIsNotTakenOver() {
        var field = EditorFieldsTest.<PartShownCondition>field(Forms.CONDITIONS.get(ConditionTypes.PART_SHOWN), 0);
        assertEquals("a:b", field.set().apply(new PartShownCondition("a:b"), "  ").part());
        assertEquals("c:d", field.set().apply(new PartShownCondition("a:b"), " c:d ").part());
    }

    @Test
    void aWaitIsTypedInItsUnitAndCut() {
        assertEquals(6000, WaitUnit.MINUTES.ticks("5", 20));
        assertEquals(WaitUnit.MAX, WaitUnit.MINUTES.ticks("90", 20));
        assertTrue(WaitUnit.MINUTES.tooLong("90"));
        assertFalse(WaitUnit.MINUTES.tooLong("60"));
        assertFalse(WaitUnit.TICKS.tooLong("-"));
        assertEquals(40, WaitUnit.SECONDS.ticks("", 40), "nothing typed yet");
        assertEquals(1, WaitUnit.SECONDS.ticks("-3", 40));
        assertEquals(WaitUnit.MAX, WaitUnit.MINUTES.ticks("99999999999999999999", 40));
        for (WaitUnit u : WaitUnit.values()) {
            DialogManager.toJson(net.ledok.npcsld.dialog.DialogGraph.builder().build()
                    .withNode(new WaitNode(GraphNode.Common.of("a"), u.ticks("1000000", 20))));
        }
    }

    @Test
    void aWaitShowsInTheBiggestUnitThatFits() {
        assertEquals(WaitUnit.MINUTES, WaitUnit.of(72000));
        assertEquals(WaitUnit.SECONDS, WaitUnit.of(100));
        assertEquals(WaitUnit.TICKS, WaitUnit.of(30));
        assertEquals("60", WaitUnit.MINUTES.show(72000));
        assertEquals("1.5", WaitUnit.SECONDS.show(30));
        assertEquals("0.083", WaitUnit.MINUTES.show(100));
    }

    private static final String DAMAGE = "{\"minecraft:damage\":5}";

    @Test
    void itemDataStaysWhileTheTextCantBeRead() {
        Optional<DataComponentPatch> before = Forms.patchOr(DAMAGE, Optional.empty());
        assertEquals(5, before.orElseThrow().get(DataComponents.DAMAGE).orElseThrow());
        assertEquals(before, Forms.patchOr("{\"minecraft:damage\":", before));
        assertEquals(before, Forms.patchOr("{\"minecraft:damagee\":5}", before));
        assertEquals(Optional.empty(), Forms.patchOr(" ", before));
        assertEquals(Optional.empty(), Forms.patchOr("{}", before));
    }

    @Test
    void theFieldTellsWhetherItReadsTheText() {
        Forms.Entry<?> entry = Forms.CONDITIONS.get(ConditionTypes.ITEM);
        Forms.Field<ItemCondition> data = field(entry, entry.form().orElseThrow().fields().size() - 1);
        assertEquals(Forms.Field.Kind.JSON, data.kind());
        ItemCondition c = new ItemCondition(Either.right(BuiltInRegistries.ITEM.wrapAsHolder(Items.BREAD)), 1, true, Forms.patchOr(DAMAGE, Optional.empty()));
        assertTrue(Forms.readable(data, c, DAMAGE));
        assertTrue(Forms.readable(data, c, ""));
        assertTrue(Forms.readable(data, c, "{}"));
        assertFalse(Forms.readable(data, c, "{\"minecraft:damagee\":5}"));
        assertFalse(Forms.readable(data, c, "{"));
        assertEquals(c.data(), data.set().apply(c, "{").data());
    }

    @Test
    void nodesOfDifferentGroupsGetDifferentLangKeys() {
        ResourceLocation dialog = ResourceLocation.parse("world:quests/mayor");
        assertEquals("world.quests.mayor.dialog_1", Inspector.langKey(dialog, List.of(), "dialog_1", "text"));
        assertEquals("world.quests.mayor.dialog_1.speaker", Inspector.langKey(dialog, List.of(), "dialog_1", "speaker"));
        assertEquals("world.quests.mayor.group_1.group_2.dialog_1", Inspector.langKey(dialog, List.of("group_1", "group_2"), "dialog_1", "text"));
    }
}

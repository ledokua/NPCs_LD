package net.ledok.npcsld.fabric.client.emi;

import dev.emi.emi.api.EmiDragDropHandler;
import dev.emi.emi.api.EmiEntrypoint;
import dev.emi.emi.api.EmiPlugin;
import dev.emi.emi.api.EmiRegistry;
import dev.emi.emi.api.stack.EmiIngredient;
import dev.emi.emi.api.stack.EmiStack;
import dev.emi.emi.api.widget.Bounds;
import net.ledok.npcsld.client.editor.ItemPickScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Optional EMI integration: the item pick screen shows EMI's panels beside it, and dragging any EMI stack
 * onto the window picks it (data components included, so enchanted books work). Loaded only by EMI itself
 * via the "emi" entrypoint — the mod runs unchanged without EMI installed.
 */
@EmiEntrypoint
public class NpcsLdEmiPlugin implements EmiPlugin {
    @Override
    public void register(EmiRegistry registry) {
        // A pinned dialog hovers over every screen, EMI's panels included; excluding its rectangle makes
        // EMI reflow its item pages around it instead of hiding stacks underneath.
        registry.addGenericExclusionArea((screen, consumer) -> {
            int[] b = net.ledok.npcsld.client.ClientDialogState.pinnedScreenBounds();
            if (b != null) consumer.accept(new Bounds(b[0], b[1], b[2], b[3]));
        });

        // EMI only shows its panels on container screens by default; a bounds provider opts our plain
        // Screen in and tells EMI where the UI sits so the panels appear beside it.
        registry.addScreenBoundsProvider(ItemPickScreen.class, screen -> {
            int[] b = screen.emiScreenBounds();
            return new Bounds(b[0], b[1], b[2], b[3]);
        });

        registry.addDragDropHandler(ItemPickScreen.class, new EmiDragDropHandler<>() {
            @Override
            public boolean dropStack(ItemPickScreen screen, EmiIngredient ingredient, int x, int y) {
                ItemStack stack = firstStack(ingredient);
                return stack != null && screen.emiPick(stack);
            }

            @Override
            public void render(ItemPickScreen screen, EmiIngredient dragged,
                               GuiGraphics graphics, int mouseX, int mouseY, float delta) {
                if (firstStack(dragged) != null) screen.renderEmiDropTarget(graphics);
            }
        });
    }

    /** The dragged ingredient as an item stack (components included), or null for fluids etc. */
    private static ItemStack firstStack(EmiIngredient ingredient) {
        List<EmiStack> stacks = ingredient.getEmiStacks();
        if (stacks.isEmpty()) return null;
        ItemStack stack = stacks.getFirst().getItemStack();
        return stack.isEmpty() ? null : stack.copy();
    }
}

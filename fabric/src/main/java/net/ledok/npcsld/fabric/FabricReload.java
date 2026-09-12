package net.ledok.npcsld.fabric;

import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** Registers one of the mod's loader-agnostic reload listeners with Fabric under an id. */
public final class FabricReload {
    private FabricReload() {}

    public static void register(PackType type, ResourceLocation id, PreparableReloadListener listener) {
        ResourceManagerHelper.get(type).registerReloadListener(new IdentifiableResourceReloadListener() {
            @Override public ResourceLocation getFabricId() { return id; }

            @Override
            public CompletableFuture<Void> reload(PreparableReloadListener.PreparationBarrier barrier, ResourceManager manager,
                                                  ProfilerFiller prep, ProfilerFiller apply, Executor prepExec, Executor applyExec) {
                return listener.reload(barrier, manager, prep, apply, prepExec, applyExec);
            }
        });
    }
}

package net.ledok.npcsld.api;

/**
 * Entry point for addons (Fabric: entrypoint {@code "npcs_ld"}; NeoForge: a {@link java.util.ServiceLoader}
 * provider of this interface), both sides. Called after NPCs_LD's own
 * registries exist — register condition types, action types and node types here:
 *
 * <pre>{@code
 * public class MyAddon implements NpcsLdAddon {
 *     public void register() {
 *         ConditionTypes.register(ResourceLocation.fromNamespaceAndPath("mymod", "time"),
 *                 new ConditionType<>(TimeCondition.CODEC));
 *     }
 * }
 * }</pre>
 *
 * See {@code API.md} in the repository for a complete worked example.
 */
public interface NpcsLdAddon {
    void register();
}

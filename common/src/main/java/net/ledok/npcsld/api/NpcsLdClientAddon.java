package net.ledok.npcsld.api;

/**
 * Client entry point for addons (Fabric: entrypoint {@code "npcs_ld_client"}; NeoForge: a
 * {@link java.util.ServiceLoader} provider of this interface). Called after the editor's
 * form registry exists — register {@code Forms} entries (labels, defaults, field lists) so your types get
 * proper editor UI instead of the raw-JSON fallback, and optionally palette entries for custom node types.
 */
public interface NpcsLdClientAddon {
    void registerClient();
}

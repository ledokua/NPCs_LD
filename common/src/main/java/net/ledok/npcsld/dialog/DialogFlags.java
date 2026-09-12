package net.ledok.npcsld.dialog;

import java.util.Map;
import java.util.Optional;

/**
 * Per-player key-value store persisted in player data. Powers one-time dialogs and quest-ish state.
 * Only {@link net.ledok.npcsld.dialog.action.Action}s may change it.
 */
public interface DialogFlags {
    Optional<String> get(String key);
    void set(String key, String value);
    void clear(String key);
    Map<String, String> view();

    default boolean isSet(String key) { return get(key).isPresent(); }
}

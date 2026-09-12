package net.ledok.npcsld.dialog;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Minimal id → type registry with a dispatching codec. Used for node, condition and action types so other mods
 * can add their own without touching core. Registration must happen before any graph is parsed.
 *
 * @param <T> the registered "type" object (holds the value codec).
 * @param <V> the value type (node / condition / action).
 */
public final class TypeRegistry<T, V> {
    private final String name;
    private final Map<ResourceLocation, T> byId = new LinkedHashMap<>();
    private final Map<T, ResourceLocation> ids = new LinkedHashMap<>();
    private final Function<T, MapCodec<? extends V>> codecGetter;
    private final Function<V, T> typeGetter;
    private final Codec<T> typeCodec;
    private final Codec<V> valueCodec;

    public TypeRegistry(String name, Function<T, MapCodec<? extends V>> codecGetter, Function<V, T> typeGetter) {
        this.name = name;
        this.codecGetter = codecGetter;
        this.typeGetter = typeGetter;
        this.typeCodec = ResourceLocation.CODEC.flatXmap(
                id -> {
                    T t = byId.get(id);
                    return t == null
                            ? com.mojang.serialization.DataResult.error(() -> "Unknown " + name + " type: " + id)
                            : com.mojang.serialization.DataResult.success(t);
                },
                t -> {
                    ResourceLocation id = ids.get(t);
                    return id == null
                            ? com.mojang.serialization.DataResult.error(() -> "Unregistered " + name + " type")
                            : com.mojang.serialization.DataResult.success(id);
                });
        this.valueCodec = typeCodec.dispatch("type", typeGetter, codecGetter);
    }

    /**
     * Registering the same type under a second id makes the first an alias: every registered id decodes,
     * the <em>last</em> one becomes what {@link #idOf} and the codec encode — how a type gets renamed
     * without breaking saved dialogs.
     */
    public <S extends T> S register(ResourceLocation id, S type) {
        if (byId.containsKey(id)) throw new IllegalStateException("Duplicate " + name + " type: " + id);
        byId.put(id, type);
        ids.put(type, id);
        return type;
    }

    public T get(ResourceLocation id) { return byId.get(id); }
    public ResourceLocation idOf(T type) { return ids.get(type); }
    /** Each registered type once, in first-registration order — aliases do not repeat it. */
    public Collection<T> all() { return Collections.unmodifiableCollection(ids.keySet()); }
    public Map<ResourceLocation, T> entries() { return Collections.unmodifiableMap(byId); }

    /** Codec for a type reference (its id). */
    public Codec<T> typeCodec() { return typeCodec; }
    /** Codec for a value, dispatched on the {@code "type"} field. */
    public Codec<V> codec() { return valueCodec; }
    public MapCodec<? extends V> codecOf(T type) { return codecGetter.apply(type); }
    public T typeOf(V value) { return typeGetter.apply(value); }
}

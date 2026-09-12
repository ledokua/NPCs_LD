package net.ledok.npcsld.npc;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;


/** Humanoid arm width. {@link #AUTO} follows the skin (player skins carry it; defaults/URLs fall back to classic). */
public enum ModelType {
    AUTO, CLASSIC, SLIM;

    public static final Codec<ModelType> CODEC = Codecs.lowercaseEnum(ModelType.class);
}

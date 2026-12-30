package net.ledok.npcsld.npc;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;


/** Where an NPC's skin comes from. */
public sealed interface SkinSource {
    enum Type {
        DEFAULT, PLAYER, URL;
        public static final Codec<Type> CODEC = Codecs.lowercaseEnum(Type.class);
    }

    Codec<SkinSource> CODEC = Type.CODEC.dispatch("type", SkinSource::type, t -> switch (t) {
        case DEFAULT -> Default.CODEC;
        case PLAYER -> Player.CODEC;
        case URL -> Url.CODEC;
    });

    Type type();

    /**
     * One of vanilla's bundled skins: steve, alex, ari, efe, kai, makena, noor, sunny, zuri — or, with a namespace, a
     * skin texture from a mod or a resource pack: {@code my_pack:npc/baker} is
     * {@code assets/my_pack/textures/npc/baker.png}.
     */
    record Default(String name) implements SkinSource {
        public static final MapCodec<Default> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.optionalFieldOf("name", "steve").forGetter(Default::name)).apply(i, Default::new));
        public static final Default STEVE = new Default("steve");
        @Override public Type type() { return Type.DEFAULT; }
    }

    /** A player's current skin, looked up by name. */
    record Player(String name) implements SkinSource {
        public static final MapCodec<Player> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("name").forGetter(Player::name)).apply(i, Player::new));
        @Override public Type type() { return Type.PLAYER; }
    }

    /** A skin PNG downloaded from a URL (cached client-side). */
    record Url(String url) implements SkinSource {
        public static final MapCodec<Url> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.STRING.fieldOf("url").forGetter(Url::url)).apply(i, Url::new));
        @Override public Type type() { return Type.URL; }
    }
}

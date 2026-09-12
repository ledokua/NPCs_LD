package net.ledok.npcsld.npc;

import net.ledok.npcsld.util.Codecs;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import org.joml.Vector3f;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Body pose. {@link Kind#CUSTOM} applies per-part rotations (degrees), pivot offsets (model pixels) and
 * scales on top of the standing pose; parts not listed keep their animated values. {@code hidden} parts are
 * not rendered regardless of kind.
 */
public record NpcPose(Kind kind, Map<Part, Vector3f> rotations, Map<Part, Vector3f> positions,
                      Map<Part, Vector3f> scales, Set<Part> hidden) {
    public enum Kind {
        STANDING, SITTING, CUSTOM;
        public static final Codec<Kind> CODEC = Codecs.lowercaseEnum(Kind.class);
    }

    public enum Part {
        HEAD, BODY, RIGHT_ARM, LEFT_ARM, RIGHT_LEG, LEFT_LEG;
        public static final Codec<Part> CODEC = Codecs.lowercaseEnum(Part.class);
    }

    private static final Codec<Vector3f> VEC3 = Codec.FLOAT.listOf(3, 3)
            .xmap(l -> new Vector3f(l.get(0), l.get(1), l.get(2)), v -> List.of(v.x, v.y, v.z));
    private static final Codec<Map<Part, Vector3f>> PART_VECS = Codec.unboundedMap(Part.CODEC, VEC3);

    public static final Codec<NpcPose> CODEC = RecordCodecBuilder.create(i -> i.group(
            Kind.CODEC.optionalFieldOf("kind", Kind.STANDING).forGetter(NpcPose::kind),
            PART_VECS.optionalFieldOf("rotations", Map.of()).forGetter(NpcPose::rotations),
            PART_VECS.optionalFieldOf("positions", Map.of()).forGetter(NpcPose::positions),
            PART_VECS.optionalFieldOf("scales", Map.of()).forGetter(NpcPose::scales),
            Part.CODEC.listOf().optionalFieldOf("hidden", List.of())
                    .xmap(l -> (Set<Part>) new LinkedHashSet<>(l), List::copyOf).forGetter(NpcPose::hidden)
    ).apply(i, NpcPose::new));

    public NpcPose(Kind kind, Map<Part, Vector3f> rotations) {
        this(kind, rotations, Map.of(), Map.of(), Set.of());
    }

    public static final NpcPose STANDING = new NpcPose(Kind.STANDING, Map.of());
    public static final NpcPose SITTING = new NpcPose(Kind.SITTING, Map.of());

    public NpcPose withRotation(Part part, Vector3f degrees) {
        return new NpcPose(Kind.CUSTOM, put(rotations, part, degrees), positions, scales, hidden);
    }

    public NpcPose withPosition(Part part, Vector3f offset) {
        return new NpcPose(Kind.CUSTOM, rotations, put(positions, part, offset), scales, hidden);
    }

    public NpcPose withScale(Part part, Vector3f scale) {
        return new NpcPose(Kind.CUSTOM, rotations, positions, put(scales, part, scale), hidden);
    }

    /** Visibility is independent of the pose kind (hiding a part does not make the pose custom). */
    public NpcPose withHidden(Part part, boolean hide) {
        Set<Part> set = new LinkedHashSet<>(hidden);
        if (hide) set.add(part); else set.remove(part);
        return new NpcPose(kind, rotations, positions, scales, set);
    }

    /** Copy with a new kind, keeping visibility (the maps only apply while the kind is CUSTOM). */
    public NpcPose withKind(Kind kind, Map<Part, Vector3f> rotations) {
        return new NpcPose(kind, rotations, Map.of(), Map.of(), hidden);
    }

    private static Map<Part, Vector3f> put(Map<Part, Vector3f> map, Part part, Vector3f value) {
        Map<Part, Vector3f> out = new LinkedHashMap<>(map);
        out.put(part, value);
        return out;
    }
}

package net.ledok.npcsld.npc;

import com.mojang.serialization.DataResult;
import net.ledok.npcsld.NpcsLd;
import net.ledok.npcsld.dialog.DialogManager;
import net.ledok.npcsld.dialog.runtime.DialogSessions;
import net.ledok.npcsld.dialog.runtime.EditorServer;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * The NPC: a humanoid with no aggression and no wandering that looks at nearby players and opens its dialog
 * on interact. All configuration lives in {@link NpcData}, synced to clients through entity data.
 */
public class NpcEntity extends PathfinderMob {
    /** Dialog used when an NPC has none configured. */
    public static final ResourceLocation PLACEHOLDER_DIALOG = NpcsLd.id("placeholder");

    private static final EntityDataAccessor<CompoundTag> DATA =
            SynchedEntityData.defineId(NpcEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final String TAG_NPC = "NpcData";

    /** Client-side decoded cache of {@link #DATA}. */
    private NpcData cached = NpcData.DEFAULT;
    private CompoundTag cachedTag = new CompoundTag();
    /** {@link #cached}'s name without sizes, which vanilla's nameplates and chat can't draw; computed per data change. */
    private Component cachedName = net.ledok.vectorlib.text.TextSize.strip(NpcData.DEFAULT.name());

    public NpcEntity(EntityType<? extends NpcEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    // ---------------------------------------------------------------- data

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA, encode(NpcData.DEFAULT));
    }

    public NpcData data() {
        CompoundTag tag = entityData.get(DATA);
        if (tag != cachedTag) {
            cachedTag = tag;
            cached = decode(tag);
            cachedName = net.ledok.vectorlib.text.TextSize.strip(cached.name());
        }
        return cached;
    }

    public void setData(NpcData data) {
        unreadable = null;
        entityData.set(DATA, encode(data), true);
        sight.clear();
        placeKnown = false;
        cachedTag = entityData.get(DATA);
        cached = data;
        cachedName = net.ledok.vectorlib.text.TextSize.strip(data.name());
        setCustomName(cachedName);
        setCustomNameVisible(data.nameVisible());
        setNoGravity(data.noGravity());
        setSilent(data.silent());
        // Size goes through the vanilla scale attribute, so hitbox, eye height, name-tag height and the
        // renderer all follow it; the attribute syncs to clients on its own.
        var scale = getAttribute(Attributes.SCALE);
        if (scale != null && scale.getBaseValue() != data.scale()) {
            scale.setBaseValue(data.scale());
            refreshDimensions();
        }
    }

    public void update(java.util.function.UnaryOperator<NpcData> change) {
        setData(change.apply(data()));
    }

    private CompoundTag encode(NpcData data) {
        DataResult<Tag> r = NpcData.CODEC.encodeStart(registryAccess().createSerializationContext(NbtOps.INSTANCE), data);
        if (r.isError() && !data.visibleWhen().isEmpty()) { // one odd condition must not cost the NPC everything else
            var ops = registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var fit = data.visibleWhen().stream().filter(c -> net.ledok.npcsld.dialog.condition.UnreadableCondition.KEEPING.encodeStart(ops, c).isSuccess()).toList();
            NpcsLd.LOGGER.warn("Dropping what can't be written of visible_when of NPC {}: {}", data.name().getString(), r.error().orElseThrow().message());
            return encode(data.withVisibleWhen(fit.size() < data.visibleWhen().size() ? fit : java.util.List.of()));
        }
        return r.result().filter(t -> t instanceof CompoundTag).map(t -> (CompoundTag) t).orElseGet(CompoundTag::new);
    }

    private NpcData decode(CompoundTag tag) {
        return read(tag).resultOrPartial().orElse(NpcData.DEFAULT);
    }

    private DataResult<NpcData> read(CompoundTag tag) {
        DataResult<NpcData> data = NpcData.CODEC.parse(registryAccess().createSerializationContext(NbtOps.INSTANCE), tag);
        data.error().ifPresent(err -> NpcsLd.LOGGER.warn("Bad NPC data of {}: {}", getUUID(), err.message()));
        return data;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put(TAG_NPC, unreadable != null ? unreadable : encode(data()));
    }

    /**
     * What the world has saved of this NPC and could not be read, or not all of it, because a mod it names is gone for
     * example. It is written back as it was, until somebody changes the NPC.
     */
    private @org.jetbrains.annotations.Nullable CompoundTag unreadable;

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (!tag.contains(TAG_NPC)) return;
        CompoundTag saved = tag.getCompound(TAG_NPC);
        DataResult<NpcData> data = read(saved);
        setData(data.resultOrPartial().orElse(NpcData.DEFAULT));
        if (data.isError() && !saved.isEmpty()) unreadable = saved.copy();
    }

    // ---------------------------------------------------------------- behaviour

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 8.0f, 1.0f));
        goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }

    /** Vanilla uses a name tag up before {@link #mobInteract} is asked, and the name it gives doesn't stay: it is a click like any other. */
    @Override
    public InteractionResult interactAt(Player player, net.minecraft.world.phys.Vec3 at, InteractionHand hand) {
        if (player.getItemInHand(hand).is(net.minecraft.world.item.Items.NAME_TAG)) return mobInteract(player, hand);
        return super.interactAt(player, at, hand);
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer sp) || !visibleTo(sp) || !net.ledok.npcsld.util.RealPlayers.is(sp)) return InteractionResult.PASS;

        // The wand is asked only after the entity, which takes every click: so it is looked for here.
        if ((player.isShiftKeyDown() || player.getItemInHand(hand).getItem() instanceof NpcWandItem) && player.hasPermissions(2)) {
            openEditor(sp); // the dialog editor is the main screen; the NPC editor is in its ≡ menu
            return InteractionResult.CONSUME;
        }
        // Re-clicking this NPC mid-conversation is always a signal (the talked_again condition), never a
        // restart — the "go do X, then come back and talk to me" quest step. Not gated on isWaiting():
        // the wait a click is meant for often arms a moment AFTER the click, because the line telling the
        // player to come back is still typing or pacing its auto_continue — that gate restarted quests
        // from the top whenever the player clicked "too soon". The session remembers the click until a
        // wait passes or the next line shows (see noteReinteract). A player who can click the NPC at all
        // is in a non-blocking presentation (blocking ones hold a screen), so no restart path is lost;
        // desynced blocking screens close themselves client-side. Matched by UUID: the session holds the
        // entity instance from when the conversation started (none at all right after a restored parked
        // wait), and walking off far enough to unload the chunk hands the returning player a freshly
        // loaded instance of the same NPC.
        var existing = net.ledok.npcsld.dialog.runtime.DialogSessions.get(sp);
        if (existing != null && existing.isNpc(getUUID())) {
            existing.noteReinteract();
            return InteractionResult.CONSUME;
        }
        ResourceLocation dialog = data().dialog().orElse(PLACEHOLDER_DIALOG);
        if (DialogManager.get().graph(dialog) == null) {
            String problem = getName().getString() + " references missing dialog " + dialog;
            if (!dialog.equals(missingLogged)) NpcsLd.LOGGER.warn("NPC {} at {}", problem, blockPosition().toShortString());
            missingLogged = dialog;
            if (sp.hasPermissions(2)) sp.sendSystemMessage(Component.literal("[NPCs_LD] " + problem).withStyle(ChatFormatting.RED));
            else sp.sendSystemMessage(Component.translatable("npcs_ld.npc.silent", getName()).withStyle(ChatFormatting.GRAY));
            return InteractionResult.CONSUME;
        }
        DialogSessions.open(sp, this, dialog);
        return InteractionResult.CONSUME;
    }

    private @org.jetbrains.annotations.Nullable ResourceLocation missingLogged;

    /** Open the graph editor on this NPC's dialog (falls back to the placeholder dialog). */
    public void openEditor(ServerPlayer player) {
        ResourceLocation dialog = data().dialog().orElse(PLACEHOLDER_DIALOG);
        EditorServer.open(player, dialog, this);
    }

    // ---------------------------------------------------------------- ambient dialog
    // The idle loop runs once per nearby player, each with their own cursor through the graph. That is what
    // lets one bubble be meant for a single player without the others feeling its pacing: a bubble a player
    // cannot see costs them no time at all, and it swallows the pause that follows it, so their loop keeps
    // its rhythm instead of leaving a hole. Conditions evaluate for that player; actions still do nothing
    // here — an idle loop is not a conversation, and every action would fire once per listener.

    /** How often the list of players in earshot is rebuilt. */
    private static final int AUDIENCE_RESCAN = 20;
    /** Consecutive hidden bubbles before a walker rests anyway, so a fully hidden loop cannot spin. */
    private static final int MAX_SKIPS = 8;

    /** One player's place in the idle loop. */
    private static final class Walker {
        @org.jetbrains.annotations.Nullable String node;
        int delay = 40; // settle in before the first line
        boolean skipNextWait; // a hidden bubble leaves its pause to be swallowed
        int skipped;
    }

    private final java.util.Map<java.util.UUID, Walker> ambientWalkers = new java.util.HashMap<>();
    private final java.util.List<ServerPlayer> ambientAudience = new java.util.ArrayList<>();
    private @org.jetbrains.annotations.Nullable ResourceLocation ambientGraph;
    private @org.jetbrains.annotations.Nullable net.ledok.npcsld.dialog.DialogGraph ambientGraphRef;
    private double ambientRadius = 32;
    private int audienceCooldown;

    @Override
    public void tick() {
        if (!level().isClientSide) {
            // It stands where it was put. A fishing rod and a blast move it without asking isPushable; a fall is its own.
            var motion = getDeltaMovement();
            setDeltaMovement(0, isNoGravity() ? 0 : Math.min(motion.y, 0), 0);
        }
        super.tick();
        if (level().isClientSide) return;
        tickAmbient();
        if (tickCount % SIGHT_RESCAN == 0) refreshSight();
        if (!placeKnown || tickCount % PLACE_RESCAN == 0) {
            placeKnown = true;
            net.ledok.npcsld.quest.Placements.get(level().getServer()).seen(this);
        }
    }

    // ---------------------------------------------------------------- who sees it
    // An NPC with visible_when exists only for the players it is true for: the others are never told of the entity, so
    // there is nothing for them to see, click or bump into.

    private static final int SIGHT_RESCAN = 20;
    /** NPCs stand still, but a command or a piston may move one. */
    private static final int PLACE_RESCAN = 200;

    private final java.util.Map<java.util.UUID, Boolean> sight = new java.util.HashMap<>();
    private boolean placeKnown;

    /** Whether this NPC is there at all for a player. */
    public boolean visibleTo(ServerPlayer player) {
        if (data().visibleWhen().isEmpty()) return true;
        return sight.computeIfAbsent(player.getUUID(), k -> net.ledok.npcsld.quest.Placements.visible(data().visibleWhen(), player, this));
    }

    @Override
    public boolean broadcastToPlayer(ServerPlayer player) {
        return super.broadcastToPlayer(player) && visibleTo(player);
    }

    private void refreshSight() {
        if (data().visibleWhen().isEmpty() && !sightLimited) return;
        sightLimited = !data().visibleWhen().isEmpty();
        var level = (net.minecraft.server.level.ServerLevel) level();
        java.util.Set<java.util.UUID> here = new java.util.HashSet<>();
        for (ServerPlayer p : java.util.List.copyOf(level.players())) {
            here.add(p.getUUID());
            boolean now = net.ledok.npcsld.quest.Placements.visible(data().visibleWhen(), p, this);
            var talk = DialogSessions.get(p);
            if (!now && talk != null && talk.isNpc(getUUID())) now = true; // not in the middle of a sentence
            Boolean before = shown.put(p.getUUID(), now);
            sight.put(p.getUUID(), now);
            if (before == null || before != now) level.getChunkSource().move(p); // has the tracker ask broadcastToPlayer again
        }
        sight.keySet().retainAll(here);
        shown.keySet().retainAll(here);
    }

    /** What the tracker was last told, which outlives {@link #sight} when the data changes. */
    private final java.util.Map<java.util.UUID, Boolean> shown = new java.util.HashMap<>();
    /** It has, or had until just now, somebody to hide from. */
    private boolean sightLimited;

    @Override
    public void remove(RemovalReason reason) {
        if (!level().isClientSide && reason.shouldDestroy()) {
            net.ledok.npcsld.quest.Placements.get(level().getServer()).gone(getUUID());
        }
        super.remove(reason);
    }

    /**
     * The dialog the idle loop runs: the NPC's ambient dialog id, or — when it has none — its own
     * conversation dialog, but only when that one has a passive entry to start from.
     */
    private @org.jetbrains.annotations.Nullable ResourceLocation ambientResolvedFor;
    private @org.jetbrains.annotations.Nullable net.ledok.npcsld.dialog.DialogGraph ambientResolvedIn;
    private @org.jetbrains.annotations.Nullable ResourceLocation ambientResolved;

    private @org.jetbrains.annotations.Nullable ResourceLocation idleDialogId() {
        ResourceLocation main = data().dialog().orElse(null);
        if (main == null) return null;
        // Scanning for a passive entry every tick would be wasteful; the answer only changes with the dialog.
        net.ledok.npcsld.dialog.DialogGraph g = DialogManager.get().graph(main);
        if (!main.equals(ambientResolvedFor) || g != ambientResolvedIn) { // an edited dialog is another graph
            ambientResolvedFor = main;
            ambientResolvedIn = g;
            ambientResolved = g != null && passiveStart(g) != null ? main : null;
        }
        return ambientResolved;
    }

    /** Where the idle loop begins: the node wired to the passive entry, or null when there is none. */
    private static @org.jetbrains.annotations.Nullable String passiveStart(net.ledok.npcsld.dialog.DialogGraph g) {
        for (net.ledok.npcsld.dialog.node.GraphNode n : g.nodes().values()) {
            if (n instanceof net.ledok.npcsld.dialog.node.PassiveEntryNode p) {
                return g.next(p.id(), net.ledok.npcsld.dialog.PortDef.NEXT).orElse(null);
            }
        }
        return null;
    }

    /** Ticks to pause before looping back to the start (the passive entry's setting, or 5s). */
    private static int restartDelay(net.ledok.npcsld.dialog.DialogGraph g) {
        for (net.ledok.npcsld.dialog.node.GraphNode n : g.nodes().values()) {
            if (n instanceof net.ledok.npcsld.dialog.node.PassiveEntryNode p) return p.restartDelay();
        }
        return 100;
    }

    /** The widest bubble in the graph decides how far away a player still needs a walker. */
    private static double audienceRadius(net.ledok.npcsld.dialog.DialogGraph g) {
        double max = 16;
        for (net.ledok.npcsld.dialog.node.GraphNode n : g.nodes().values()) {
            if (n instanceof net.ledok.npcsld.dialog.node.BubbleNode b) max = Math.max(max, b.range());
        }
        return max;
    }

    private void tickAmbient() {
        ResourceLocation id = idleDialogId();
        if (id == null) {
            if (ambientGraph != null) reset();
            return;
        }
        net.ledok.npcsld.dialog.DialogGraph g = DialogManager.get().graph(id);
        if (g == null) { if (ambientGraph != null) reset(); return; }
        if (!id.equals(ambientGraph) || g != ambientGraphRef) { // an edited dialog reloads as a new graph
            reset();
            ambientGraph = id;
            ambientGraphRef = g;
            ambientRadius = audienceRadius(g);
        }
        if (--audienceCooldown <= 0) {
            audienceCooldown = AUDIENCE_RESCAN;
            refreshAudience();
        }
        for (ServerPlayer player : ambientAudience) {
            if (player.isRemoved() || player.level() != level()) continue;
            Walker w = ambientWalkers.get(player.getUUID());
            if (w == null) continue;
            try {
                stepWalker(g, player, w);
            } catch (RuntimeException | LinkageError e) { // a condition that fails: this one rests, everything else goes on
                NpcsLd.LOGGER.error("The idle dialog {} of NPC {} failed at node '{}' for {}", id, getName().getString(), w.node, player.getGameProfile().getName(), e);
                w.node = null;
                w.delay = 1200;
            }
        }
    }

    private void reset() {
        ambientGraph = null;
        ambientGraphRef = null;
        ambientWalkers.clear();
        ambientAudience.clear();
        audienceCooldown = 0;
    }

    /** Players in earshot get a walker; those who left lose theirs, so their loop starts fresh on return. */
    private void refreshAudience() {
        ambientAudience.clear();
        ambientAudience.addAll(level().getEntitiesOfClass(ServerPlayer.class,
                getBoundingBox().inflate(ambientRadius), p -> !p.isSpectator()));
        if (ambientAudience.isEmpty()) { ambientWalkers.clear(); return; }
        java.util.Set<java.util.UUID> present = new java.util.HashSet<>();
        for (ServerPlayer p : ambientAudience) {
            present.add(p.getUUID());
            ambientWalkers.computeIfAbsent(p.getUUID(), k -> new Walker());
        }
        ambientWalkers.keySet().retainAll(present);
    }

    private void stepWalker(net.ledok.npcsld.dialog.DialogGraph g, ServerPlayer player, Walker w) {
        if (w.delay > 0) { w.delay--; return; }
        for (int step = 0; step < 16; step++) {
            if (w.node == null) {
                w.node = passiveStart(g);
                if (w.node == null) { w.delay = 200; return; }
                w.skipNextWait = false;
            }
            net.ledok.npcsld.dialog.node.GraphNode node = g.node(w.node);
            if (node == null) { w.node = null; w.delay = restartDelay(g); return; }
            String next;
            boolean pause = false;
            switch (node) {
                case net.ledok.npcsld.dialog.node.BubbleNode b -> {
                    next = g.next(b.id(), net.ledok.npcsld.dialog.PortDef.NEXT).orElse(null);
                    if (showBubble(g, player, b)) {
                        w.delay = b.effectiveDuration();
                        w.skipNextWait = false;
                        w.skipped = 0;
                        pause = true;
                    } else if (++w.skipped >= MAX_SKIPS) { // nothing is ever shown to this player: stop churning
                        w.skipped = 0;
                        w.skipNextWait = false;
                        w.delay = 100;
                        pause = true;
                    } else {
                        w.skipNextWait = true;
                    }
                }
                case net.ledok.npcsld.dialog.node.WaitNode wait -> {
                    next = g.next(wait.id(), net.ledok.npcsld.dialog.PortDef.NEXT).orElse(null);
                    if (w.skipNextWait) w.skipNextWait = false; // the hidden bubble took this pause with it
                    else { w.delay = wait.ticks(); pause = true; }
                }
                case net.ledok.npcsld.dialog.node.RandomNode r -> {
                    java.util.List<String> connected = new java.util.ArrayList<>();
                    for (int pi = 0; pi <= r.weights().size(); pi++) {
                        String port = net.ledok.npcsld.dialog.node.RandomNode.portName(pi);
                        if (!g.outgoing(r.id(), port).isEmpty()) connected.add(port);
                    }
                    String picked = net.ledok.npcsld.dialog.node.RandomNode.pick(r, connected, getRandom());
                    next = picked == null ? null : g.next(r.id(), picked).orElse(null);
                }
                case net.ledok.npcsld.dialog.node.SplitNode sp -> {
                    // An idle loop walks one cursor per listener, so there is nothing here to fan out into:
                    // take the first wired exit. Without this the walker would look for a 'next' port the
                    // node does not have and the loop would silently stop.
                    next = null;
                    for (int pi = 0; pi <= sp.exits() && next == null; pi++) {
                        next = g.next(sp.id(), net.ledok.npcsld.dialog.node.SplitNode.portName(pi)).orElse(null);
                    }
                }
                case net.ledok.npcsld.dialog.node.ConditionNode c -> {
                    boolean value = c.condition().test(context(player));
                    next = g.next(c.id(), value ? net.ledok.npcsld.dialog.PortDef.TRUE
                            : net.ledok.npcsld.dialog.PortDef.FALSE).orElse(null);
                }
                case net.ledok.npcsld.dialog.node.GateNode gate -> {
                    boolean value = net.ledok.npcsld.dialog.runtime.BoolEval.eval(g, gate, context(player), 0);
                    next = g.next(gate.id(), value ? net.ledok.npcsld.dialog.PortDef.TRUE
                            : net.ledok.npcsld.dialog.PortDef.FALSE).orElse(null);
                }
                default -> next = g.next(node.id(), net.ledok.npcsld.dialog.PortDef.NEXT).orElse(null);
            }
            w.node = next;
            if (next == null) { // the chain ended: rest, then start over at the passive entry
                w.delay = Math.max(w.delay, restartDelay(g));
                return;
            }
            if (pause) return;
        }
        w.delay = 100; // step guard: a cycle with no bubbles or waits rests instead of spinning
    }

    private net.ledok.npcsld.dialog.DialogContext context(ServerPlayer player) {
        return new net.ledok.npcsld.dialog.runtime.AmbientContext(player, this);
    }

    /** Shows one bubble to one player, unless they are out of its range or its {@code visible} input says no. */
    private boolean showBubble(net.ledok.npcsld.dialog.DialogGraph g, ServerPlayer player,
                               net.ledok.npcsld.dialog.node.BubbleNode b) {
        if (player.distanceToSqr(this) > b.range() * b.range() || !visibleTo(player)) return false;
        if (!g.incoming(b.id(), net.ledok.npcsld.dialog.node.BubbleNode.VISIBLE).isEmpty()
                && !net.ledok.npcsld.dialog.runtime.BoolEval.input(g, b.id(),
                        net.ledok.npcsld.dialog.node.BubbleNode.VISIBLE, context(player), true)) {
            return false;
        }
        sendBubble(player, b.text(), b.effectiveDuration(), b.style(), b.seeThrough());
        return true;
    }

    private void sendBubble(ServerPlayer player, Component text, int durationTicks,
                            java.util.Optional<net.minecraft.resources.ResourceLocation> style, boolean seeThrough) {
        net.ledok.npcsld.network.DialogNetwork.INSTANCE.sendToPlayer(player,
                new net.ledok.npcsld.network.DialogPayloads.NpcBubble(getId(),
                        net.ledok.npcsld.util.Placeholders.apply(text, player, this), durationTicks,
                        style.or(this::styleId), seeThrough));
    }

    /** The NPC's own dialog style, so a bubble with no override still follows the theme. */
    private java.util.Optional<net.minecraft.resources.ResourceLocation> styleId() {
        return data().style();
    }

    /**
     * Shows a bubble to every player in range — skipping those a wired {@code visible} condition rejects,
     * which is evaluated per player, so the same line can be meant for one of them only. Used for asides
     * inside a conversation; the idle loop walks per player instead (see {@link #stepWalker}).
     */
    public void broadcastBubble(net.ledok.npcsld.dialog.DialogGraph graph,
                               @org.jetbrains.annotations.Nullable net.ledok.npcsld.dialog.node.BubbleNode bubble,
                               Component text, int durationTicks, float range) {
        boolean gated = bubble != null && !graph.incoming(bubble.id(), net.ledok.npcsld.dialog.node.BubbleNode.VISIBLE).isEmpty();
        for (ServerPlayer p : ((net.minecraft.server.level.ServerLevel) level()).players()) {
            if (p.distanceToSqr(this) > range * range || !visibleTo(p)) continue;
            if (gated && !net.ledok.npcsld.dialog.runtime.BoolEval.input(graph, bubble.id(),
                    net.ledok.npcsld.dialog.node.BubbleNode.VISIBLE, context(p), true)) {
                continue;
            }
            sendBubble(p, text, durationTicks, bubble != null ? bubble.style() : java.util.Optional.empty(),
                    bubble != null && bubble.seeThrough());
        }
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        if (super.isInvulnerableTo(source)) return true;
        if (source.getEntity() instanceof ServerPlayer p && !visibleTo(p)) return true;
        return data().invulnerable() && !source.isCreativePlayer();
    }

    @Override public boolean removeWhenFarAway(double distance) { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean isPushedByFluid() { return false; }
    @Override protected void doPush(net.minecraft.world.entity.Entity entity) {}
    @Override public boolean canBeLeashed() { return false; }
    @Override protected boolean shouldDespawnInPeaceful() { return false; }

    @Override
    public Component getName() {
        data(); // refreshes cachedName after a sync
        return cachedName;
    }

    @Override
    protected void dropExperience(net.minecraft.world.entity.Entity killer) {}

    /** Convenience for renderers/commands. */
    public boolean isSitting() {
        return data().pose().kind() == NpcPose.Kind.SITTING;
    }

}

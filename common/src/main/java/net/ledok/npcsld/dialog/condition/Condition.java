package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.Codec;
import net.ledok.npcsld.dialog.DialogContext;

/** A server-evaluated predicate. Register new kinds via {@link ConditionTypes#register}. */
public interface Condition {
    Codec<Condition> CODEC = Codec.lazyInitialized(() -> ConditionTypes.REGISTRY.codec());

    ConditionType<?> type();

    boolean test(DialogContext ctx);
}

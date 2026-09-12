package net.ledok.npcsld.dialog.condition;

import com.mojang.serialization.MapCodec;

public record ConditionType<C extends Condition>(MapCodec<C> codec) {}

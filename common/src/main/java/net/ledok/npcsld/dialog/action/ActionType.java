package net.ledok.npcsld.dialog.action;

import com.mojang.serialization.MapCodec;

public record ActionType<A extends Action>(MapCodec<A> codec) {}

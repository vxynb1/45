package dev.finishers;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerSkin;

/** A client-only copy of a player that performs one side of a finisher. */
public final class Actor extends RemotePlayer {
    /** Entity id to actor, read by the model mixin. */
    public static final Map<Integer, Actor> ALL = new HashMap<>();

    private final PlayerSkin skin;
    public final boolean victim;
    public final int variant;

    Actor(ClientLevel level, AbstractClientPlayer source, boolean victim, int variant, int id) {
        super(level, new GameProfile(UUID.randomUUID(), source.getGameProfile().name()));
        this.skin = source.getSkin();
        this.victim = victim;
        this.variant = variant;
        setId(id);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            setItemSlot(slot, source.getItemBySlot(slot).copy());
        }
    }

    void place(double x, double y, double z, float yaw) {
        snapTo(x, y, z, yaw, 0f);
        yRotO = yaw;
        yBodyRot = yBodyRotO = yaw;
        yHeadRot = yHeadRotO = yaw;
    }

    /** Current pose. {@code age} includes the partial tick. */
    public float[] pose(float age) {
        return Anim.sample(victim, variant, Anim.warp(variant, age));
    }

    public boolean headGone(float age) {
        return victim && variant % Anim.STYLES == Anim.BEHEAD && Anim.warp(variant, age) - Anim.introLength(variant) >= 18;
    }

    public boolean armGone(float age) {
        return victim && variant % Anim.STYLES == Anim.IMPALE && Anim.warp(variant, age) - Anim.introLength(variant) >= 46;
    }

    @Override
    public PlayerSkin getSkin() {
        return skin;
    }

    @Override
    public boolean isModelPartShown(PlayerModelPart part) {
        return part != PlayerModelPart.CAPE;
    }

    @Override
    public boolean isPickable() {
        return false; // attacking a fake entity would get you kicked
    }

    @Override
    public boolean isPushable() {
        return false;
    }
}

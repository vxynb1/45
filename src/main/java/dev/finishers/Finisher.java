package dev.finishers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * One running finisher. Everything here is client-only and cosmetic:
 * the gore items and blood splats do not exist on the server.
 */
final class Finisher {
    static final int VARIANTS = Anim.STYLES * Anim.INTROS;

    private static final List<Finisher> ACTIVE = new ArrayList<>();
    private static final Map<Integer, Integer> GORE = new HashMap<>(); // entity id -> ticks left
    private static int nextId = -1_000_000;
    private static final int LINGER = 100; // how long the body stays after the animation

    private final Vec3 pos;      // where the victim stood
    private final Vec3 forward;  // direction from attacker to victim
    private final Random random;
    private final int variant, victimId, killerId;
    private final ItemStack head;
    private final boolean mine;
    private Actor attacker, victim;
    private int age;
    private int lastTime = -1;

    private Finisher(ClientLevel level, FinisherPayload p, boolean mine, ItemStack weapon) {
        pos = new Vec3(p.x(), p.y(), p.z());
        random = new Random(p.seed());
        variant = Math.floorMod(p.variant(), VARIANTS);
        victimId = p.victimId();
        killerId = p.killerId();
        this.mine = mine;

        Entity killerEntity = level.getEntity(killerId);
        Entity victimEntity = level.getEntity(victimId);
        head = headFor(victimEntity);

        Vec3 dir = killerEntity == null ? Vec3.ZERO : pos.subtract(killerEntity.position()).multiply(1, 0, 1);
        if (dir.lengthSqr() < 0.01 && killerEntity != null) {
            dir = killerEntity.getLookAngle().multiply(1, 0, 1);
        }
        forward = dir.lengthSqr() < 0.0001 ? new Vec3(0, 0, 1) : dir.normalize();
        float yaw = (float) Math.toDegrees(Math.atan2(-forward.x, forward.z));

        if (killerEntity instanceof AbstractClientPlayer killer) {
            attacker = spawn(level, killer, false);
            // The weapon that made the kill, even if they have switched since.
            ItemStack held = weapon != null ? weapon : new ItemStack(Item.byId(p.weapon()));
            attacker.setItemSlot(EquipmentSlot.MAINHAND, held.copy());
            Vec3 at = pos.subtract(forward.scale(1.1));
            attacker.place(at.x, at.y, at.z, yaw);
            // Mobs (test mode) have no skin, so the killer's is borrowed.
            victim = spawn(level, victimEntity instanceof AbstractClientPlayer player ? player : killer, true);
            victim.place(pos.x, pos.y, pos.z, yaw + 180f);
            if (variant >= Anim.STYLES && victim.getMainHandItem().isEmpty()) {
                victim.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            }
        }
    }

    private Actor spawn(ClientLevel level, AbstractClientPlayer source, boolean isVictim) {
        Actor actor = new Actor(level, source, isVictim, variant, nextId--);
        level.addEntity(actor);
        Actor.ALL.put(actor.getId(), actor);
        return actor;
    }

    private static void despawn(ClientLevel level, Actor actor) {
        if (actor == null) return;
        Actor.ALL.remove(actor.getId());
        level.removeEntity(actor.getId(), Entity.RemovalReason.DISCARDED);
    }

    static boolean hides(Entity entity) {
        for (Finisher f : ACTIVE) {
            if (f.attacker == null) continue;
            if (entity.getId() == f.victimId && entity instanceof Player p && p.isDeadOrDying()) return true;
            // Not in test mode; and a killer who walks away becomes visible again.
            if (f.killerId != f.victimId && entity.getId() == f.killerId && f.age <= Anim.length(f.variant)
                    && entity.position().distanceToSqr(f.pos) < 6.25) return true;
        }
        return false;
    }

    private static ItemStack headFor(Entity victim) {
        ItemStack stack = new ItemStack(Items.PLAYER_HEAD);
        if (victim instanceof Player player) {
            stack.set(DataComponents.PROFILE, ResolvableProfile.createResolved(player.getGameProfile()));
        }
        return stack;
    }

    /** {@code weapon} is null for finishers received from other players. */
    static void start(ClientLevel level, FinisherPayload payload, boolean mine, ItemStack weapon) {
        ACTIVE.add(new Finisher(level, payload, mine, weapon));
    }

    static void clear() {
        ACTIVE.clear();
        GORE.clear();
        Actor.ALL.clear();
    }

    static void tickAll(ClientLevel level) {
        ACTIVE.removeIf(f -> f.tick(level));
        GORE.entrySet().removeIf(e -> {
            e.setValue(e.getValue() - 1);
            if (e.getValue() > 0) return false;
            level.removeEntity(e.getKey(), Entity.RemovalReason.DISCARDED);
            return true;
        });
    }

    private boolean tick(ClientLevel level) {
        int time = (int) Anim.warp(variant, age);
        // Animation time stands still during a hit pause, so each event runs once.
        if (time != lastTime) {
            lastTime = time;
            int t = time - Anim.introLength(variant);
            if (t < 0) fight(level, time);
            else switch (variant % Anim.STYLES) {
                case Anim.BLADE -> blade(level, t);
                case Anim.BEHEAD -> behead(level, t);
                case Anim.IMPALE -> impale(level, t);
                case Anim.TORNADO -> tornado(level, t);
                case Anim.SMASH -> smash(level, t);
                default -> archer(level, t);
            }
        }
        age++;
        if (age == Anim.length(variant)) despawn(level, attacker);
        if (age < Anim.length(variant) + LINGER) return false;
        despawn(level, victim);
        return true;
    }

    /** Effects for the opening where the victim fights back. */
    private void fight(ClientLevel level, int t) {
        if (variant / Anim.STYLES == 1) {
            if (t == 10) trail(level, 0.7, 1.4);
            if (t == 20) clash(level);
            if (t == 33) shove(level);
        } else {
            if (t == 8 || t == 18) trail(level, 0.7, 1.3);
            if (t == 26) shove(level);
        }
    }

    private void clash(ClientLevel level) {
        Vec3 at = pos.subtract(forward.scale(0.55)).add(0, 1.4, 0);
        for (int i = 0; i < 40; i++) {
            level.addParticle(i % 2 == 0 ? ParticleTypes.CRIT : ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z,
                    random.nextGaussian() * 0.6, random.nextGaussian() * 0.6, random.nextGaussian() * 0.6);
        }
        trail(level, 0.55, 1.4);
        sound(level, SoundEvents.ANVIL_LAND, 0.5f, 1.9f);
    }

    private void shove(ClientLevel level) {
        level.addParticle(ParticleTypes.EXPLOSION, pos.x, pos.y + 1, pos.z, 0, 0, 0);
        dust(level, 0.4, 16);
        sound(level, SoundEvents.PLAYER_ATTACK_KNOCKBACK, 1f, 0.7f);
        if (victim != null) victim.hurtTime = victim.hurtDuration = 8;
    }

    /** White crescent showing the path of a swing. */
    private void trail(ClientLevel level, double back, double height) {
        Vec3 at = pos.subtract(forward.scale(back));
        level.addParticle(Blood.SLASH, at.x, at.y + height, at.z, 0, 0, 0);
        sound(level, SoundEvents.PLAYER_ATTACK_SWEEP, 1f, 1.1f + random.nextFloat() * 0.3f);
    }

    private void blade(ClientLevel level, int t) {
        if (t == 10) { slash(level, 1.2); hit(level, 1.2, 0, 80, 0.25); }
        if (t > 15 && t <= 22) slash(level, 1.0);
        if (t == 22) hit(level, 1.1, 0, 90, 0.3);
        if (t == 32 || t == 48) dust(level, -1.0, 14);
        if (t == 40) { hit(level, 1.4, 0, 110, 0.3); slash(level, 1.8); }
        if (t == 48) pool(level, 0.9);
        if (t == 70) { bigHit(level, 0.35, 0.7); pool(level, 1.4); }
    }

    private void behead(ClientLevel level, int t) {
        if (t >= 13 && t < 18) slash(level, 1.5);
        if (t == 18) { slash(level, 1.6); bigHit(level, 1.5, 0); gore(level, head, 0.75); }
        if (t > 18 && t < 58 && t % 7 < 3) spray(level, t < 44 ? 1.45 : 0.9, 0, 12, 0.06, 0.4);
        if (t == 60) { hit(level, 0.3, -1.2, 50, 0.15); dust(level, -1.0, 18); pool(level, -1.4); }
    }

    private void impale(ClientLevel level, int t) {
        if (t == 12) hit(level, 1.1, 0, 110, 0.25);
        if (t > 14 && t < 44 && t % 3 == 0) spray(level, t < 28 ? 1.1 : 2.1, 0, 7, 0.08, 0.05);
        if (t == 46) {
            bigHit(level, 0.4, 0.9);
            crater(level, 0.9);
            pool(level, 1.2);
        }
    }

    private void tornado(ClientLevel level, int t) {
        if (t == 10) hit(level, 1.1, 0, 45, 0.2);
        if (t == 19) hit(level, 1.5, 0, 55, 0.25);
        if (t > 22 && t <= 28) slash(level, 1.0);
        if (t == 28) hit(level, 1.2, 0, 100, 0.35);
        if (t == 42) { hit(level, 1.6, 0.4, 60, 0.2); dust(level, 0.4, 16); }
        if (t > 42 && t < 50) slash(level, 2.3);
        if (t == 50) { bigHit(level, 2.0, 0.6); }
        if (t == 55) { crater(level, 0.9); spray(level, 0.3, 0.9, 120, 0.3, 0.3); pool(level, 1.3); }
    }

    private void smash(ClientLevel level, int t) {
        if (t == 8) dust(level, -1.4, 24);
        if (t > 20 && t < 34 && t % 2 == 0) slash(level, 2.8);
        if (t == 36) {
            bigHit(level, 0.6, 0.4);
            crater(level, 0.4);
            spray(level, 0.4, 0.4, 250, 0.45, 0.35);
            pool(level, 0.9);
        }
    }

    private void archer(ClientLevel level, int t) {
        if (t == 10) { hit(level, 0.9, 0, 30, 0.15); dust(level, 0.2, 12); }
        if (t == 30) sound(level, SoundEvents.PLAYER_ATTACK_STRONG, 1f, 1.6f);
        if (t == 38 || t == 54) {
            arrowTrail(level);
            if (victim != null) victim.setArrowCount(t == 38 ? 2 : 6);
            if (t == 38) hit(level, 1.2, 0.9, 70, 0.3);
            else { bigHit(level, 1.3, 1.1); pool(level, 1.8); }
        }
        if (t > 40 && t < 50) slash(level, 1.6);
    }

    /** One weapon impact. {@code back} is how far behind where the victim stood. */
    private void hit(ClientLevel level, double height, double back, int drops, double speed) {
        spray(level, height, back, drops, speed, 0.2);
        sound(level, SoundEvents.PLAYER_ATTACK_CRIT, 1f, 0.6f + random.nextFloat() * 0.2f);
        sound(level, SoundEvents.SLIME_BLOCK_BREAK, 0.9f, 0.55f);
        if (victim != null) victim.hurtTime = victim.hurtDuration = 8; // red flash
    }

    private void bigHit(ClientLevel level, double height, double back) {
        hit(level, height, back, 240, 0.4);
        if (mine) ImpactFrames.hit();
        sound(level, SoundEvents.ANVIL_LAND, 0.4f, 0.5f);
    }

    /** Ground debris kicked up by a landing. */
    private void dust(ClientLevel level, double along, int count) {
        Vec3 at = pos.add(forward.scale(along));
        BlockState ground = level.getBlockState(BlockPos.containing(at.x, at.y - 0.5, at.z));
        if (ground.isAir()) return;
        var particle = new BlockParticleOption(ParticleTypes.BLOCK, ground);
        for (int i = 0; i < count; i++) {
            double a = i * Math.PI * 2 / count;
            level.addParticle(particle, at.x + Math.cos(a) * 0.6, at.y + 0.15, at.z + Math.sin(a) * 0.6,
                    Math.cos(a), 0.4, Math.sin(a));
        }
    }

    private void crater(ClientLevel level, double along) {
        dust(level, along, 48);
        Vec3 at = pos.add(forward.scale(along));
        level.addParticle(ParticleTypes.EXPLOSION, at.x, at.y + 0.3, at.z, 0, 0, 0);
    }

    private void arrowTrail(ClientLevel level) {
        Vec3 from = pos.subtract(forward.scale(2.2)).add(0, 1.3, 0);
        for (int i = 0; i < 30; i++) {
            Vec3 at = from.add(forward.scale(i * 0.1));
            level.addParticle(ParticleTypes.CRIT, at.x, at.y, at.z, 0, 0, 0);
        }
        sound(level, SoundEvents.PLAYER_ATTACK_SWEEP, 1f, 1.8f);
    }

    private void spray(ClientLevel level, double height, double back, int count, double spread, double up) {
        Vec3 at = pos.add(forward.scale(back)).add(0, height, 0);
        for (int i = 0; i < count; i++) {
            double push = random.nextDouble() * spread * 0.8; // mostly away from the attacker
            level.addParticle(Blood.DROP, at.x, at.y, at.z,
                    forward.x * push + random.nextGaussian() * spread * 0.5,
                    up * (0.3 + random.nextDouble()),
                    forward.z * push + random.nextGaussian() * spread * 0.5);
        }
    }

    private void pool(ClientLevel level, double back) {
        Vec3 at = pos.add(forward.scale(back));
        BlockPos below = BlockPos.containing(at.x, at.y - 0.1, at.z);
        if (!level.getBlockState(below).isAir()) {
            level.addParticle(Blood.POOL, at.x, at.y + 0.018 + random.nextDouble() * 0.004, at.z, 0, 0, 0);
        }
    }

    private void slash(ClientLevel level, double height) {
        level.addParticle(Blood.SLASH, pos.x - forward.x * 0.5, pos.y + height, pos.z - forward.z * 0.5, 0, 0, 0);
        level.addParticle(ParticleTypes.SWEEP_ATTACK, pos.x - forward.x * 0.4, pos.y + height,
                pos.z - forward.z * 0.4, 0, 0, 0);
        sound(level, SoundEvents.PLAYER_ATTACK_SWEEP, 1f, 0.8f + random.nextFloat() * 0.3f);
    }

    private void gore(ClientLevel level, ItemStack stack, double power) {
        ItemEntity item = new ItemEntity(level, pos.x, pos.y + 1.4, pos.z, stack.copy(),
                random.nextGaussian() * power * 0.4, power * (0.5 + random.nextDouble() * 0.5),
                random.nextGaussian() * power * 0.4);
        item.setId(nextId--);
        level.addEntity(item);
        GORE.put(item.getId(), 160);
    }

    private void sound(ClientLevel level, SoundEvent event, float volume, float pitch) {
        level.playLocalSound(pos.x, pos.y + 1, pos.z, event, SoundSource.PLAYERS, volume, pitch, false);
    }
}

package dev.finishers.mixin;

import dev.finishers.Actor;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Poses finisher actors. Player models and armour models both pass through here. */
@Mixin(HumanoidModel.class)
public abstract class HumanoidModelMixin {
    @Shadow @Final public ModelPart head;
    @Shadow @Final public ModelPart body;
    @Shadow @Final public ModelPart rightArm;
    @Shadow @Final public ModelPart leftArm;
    @Shadow @Final public ModelPart rightLeg;
    @Shadow @Final public ModelPart leftLeg;

    // Models are shared, so undo whatever the last actor did.
    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("HEAD"))
    private void finishers$reset(HumanoidRenderState state, CallbackInfo ci) {
        ((Model<?>) (Object) this).root().resetPose();
        finishers$scale(head, 1f);
        finishers$scale(leftArm, 1f);
    }

    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("TAIL"))
    private void finishers$pose(HumanoidRenderState state, CallbackInfo ci) {
        if (!(state instanceof AvatarRenderState avatar)) return;
        Actor actor = Actor.ALL.get(avatar.id);
        if (actor == null) return;

        float age = state.ageInTicks;
        float[] p = actor.pose(age);
        float lean = (float) Math.toRadians(p[0]);
        float spin = (float) Math.toRadians(p[1]);
        float pivot = p[5];

        // Rotate the whole body around the pivot, then move it.
        ModelPart root = ((Model<?>) (Object) this).root();
        root.xRot = lean;
        root.yRot = spin;
        float back = pivot * (float) Math.sin(lean);
        root.x = -back * (float) Math.sin(spin) - p[4];
        root.y = pivot - pivot * (float) Math.cos(lean) - p[2];
        root.z = -back * (float) Math.cos(spin) - p[3];

        finishers$rotate(head, p[6], 0f);
        finishers$rotate(body, 0f, 0f);
        finishers$rotate(rightArm, p[7], p[8]);
        finishers$rotate(leftArm, p[9], p[10]);
        finishers$rotate(rightLeg, p[11], 0f);
        finishers$rotate(leftLeg, p[12], 0f);

        float[] before = actor.pose(Math.max(0f, age - 1.5f));
        float fling = Math.min(1f, Math.abs(p[1] - before[1]) / 60f);
        rightArm.zRot += fling * 1.1f;
        leftArm.zRot -= fling * 1.1f;
        rightLeg.zRot += fling * 0.3f;
        leftLeg.zRot -= fling * 0.3f;

        if (actor.headGone(age)) finishers$scale(head, 0f);
        if (actor.armGone(age)) finishers$scale(leftArm, 0f);
    }

    private static void finishers$rotate(ModelPart part, float x, float z) {
        part.xRot = x;
        part.yRot = 0f;
        part.zRot = z;
    }

    private static void finishers$scale(ModelPart part, float scale) {
        part.xScale = part.yScale = part.zScale = scale;
    }
}

package com.example.coconut;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.Optional;

/**
 * Free look. In third person (F5) the mouse swings the camera around your character while the character keeps facing the same way.
 * Mining, placing and attacking use the camera's crosshair, so you can look straight down and mine the block under you.
 * The character only turns to follow the camera while you are walking (optional).
 */
public class FreeLook extends Feature {
    private final Setting thirdOnly = bool("Only In Third Person (F5)", true);
    private final Setting interact = bool("Mine And Place From Camera Crosshair", true);
    private final Setting follow = bool("Body Follows Camera While Moving", true);
    private final Setting followSpeed = num("Body Turn Speed", 12, 2, 40, 1);
    private final Setting sens = num("Mouse Sensitivity", 1.0, 0.2, 3.0, 0.1);
    private final Setting smoothing = num("Camera Smoothing", 0.0, 0.0, 0.95, 0.05);
    private final Setting reachSet = num("Interaction Reach", 4.5, 2.0, 6.0, 0.1);
    private final Setting snapBack = bool("Face Camera When Turned Off", true);

    private Marker cam;
    private boolean active;
    private float camYaw, camPitch, tgtYaw, tgtPitch;
    private float lockYaw, lockPitch;
    private double x, y, z;
    private long lastNs;

    public FreeLook() {
        super("FreeLook", Category.RENDER, "In third person the mouse orbits the camera while your character keeps facing the same way. You can still mine and place where the camera looks, including straight down.");
        groupOf("Activation", "Only In Third Person (F5)", "Mine And Place From Camera Crosshair", "Interaction Reach");
        groupOf("Feel", "Mouse Sensitivity", "Camera Smoothing", "Body Follows Camera While Moving", "Body Turn Speed", "Face Camera When Turned Off");
    }

    private boolean wanted(Minecraft c) {
        return !thirdOnly.on() || !c.options.getCameraType().isFirstPerson();
    }

    private void begin(Minecraft c, LocalPlayer p) {
        cam = new Marker(EntityType.MARKER, c.level);
        lockYaw = camYaw = tgtYaw = p.getYRot();
        lockPitch = camPitch = tgtPitch = p.getXRot();
        Vec3 eye = p.getEyePosition();
        x = eye.x;
        y = eye.y;
        z = eye.z;
        lastNs = System.nanoTime();
        cam.setPos(x, y, z);
        cam.setYRot(camYaw);
        cam.setXRot(camPitch);
        cam.setOldPosAndRot();
        c.setCameraEntity(cam);
        active = true;
    }

    private void end(Minecraft c, LocalPlayer p) {
        if (!active) return;
        active = false;
        if (p != null) {
            if (snapBack.on()) {
                p.setYRot(camYaw);
                p.setXRot(camPitch);
            } else {
                p.setYRot(lockYaw);
                p.setXRot(lockPitch);
            }
            c.setCameraEntity(p);
        }
        cam = null;
    }

    @Override
    public void onDisable() {
        Minecraft c = Minecraft.getInstance();
        end(c, c.player);
    }

    @Override
    public void onPreTick(Minecraft c) {
        LocalPlayer p = c.player;
        if (p == null || c.level == null) return;
        boolean want = wanted(c) && !Features.isOn("freecam");
        if (want && (!active || cam == null || cam.level() != c.level)) begin(c, p);
        else if (!want && active) end(c, p);
        if (active) {
            if (c.getCameraEntity() != cam) c.setCameraEntity(cam);
            if (interact.on() && c.screen == null) c.hitResult = pickFromCamera(c, p);
        }
    }

    @Override
    public void onTick(Minecraft c) {
    }

    private HitResult pickFromCamera(Minecraft c, LocalPlayer p) {
        Vec3 eye = p.getEyePosition();
        double reach = Math.min(reachSet.value, Math.max(p.blockInteractionRange(), p.entityInteractionRange()));
        Vec3 dir = Vec3.directionFromRotation(camPitch, camYaw);
        Vec3 end = eye.add(dir.scale(reach));
        BlockHitResult br = c.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, CollisionContext.of(p)));
        double blockDist = br.getType() == HitResult.Type.MISS ? Double.MAX_VALUE : br.getLocation().distanceTo(eye);
        LivingEntity bestE = null;
        Vec3 bestHit = null;
        double bestD = Math.min(blockDist, p.entityInteractionRange());
        for (LivingEntity e : c.level.getEntitiesOfClass(LivingEntity.class, new AABB(eye, end).inflate(1.0))) {
            if (e == p || e.isSpectator()) continue;
            Optional<Vec3> hit = e.getBoundingBox().inflate(e.getPickRadius()).clip(eye, end);
            if (hit.isEmpty()) continue;
            double d = hit.get().distanceTo(eye);
            if (d < bestD) {
                bestD = d;
                bestE = e;
                bestHit = hit.get();
            }
        }
        if (bestE != null) return new EntityHitResult(bestE, bestHit);
        return br;
    }

    /** Every frame: the mouse turns the camera, the body stays put (or follows while walking). */
    @Override
    public void onRender(Minecraft c) {
        LocalPlayer p = c.player;
        if (!active || cam == null || p == null) return;
        long now = System.nanoTime();
        float dt = Mth.clamp((now - lastNs) / 1.0e9f, 0f, 0.1f);
        lastNs = now;

        float dyaw = Mth.wrapDegrees(p.getYRot() - lockYaw);
        float dpitch = p.getXRot() - lockPitch;
        tgtYaw += dyaw * (float) sens.value;
        tgtPitch = Mth.clamp(tgtPitch + dpitch * (float) sens.value, -90f, 90f);

        boolean moving = c.options.keyUp.isDown() || c.options.keyDown.isDown() || c.options.keyLeft.isDown() || c.options.keyRight.isDown();
        if (follow.on() && moving) lockYaw += Mth.wrapDegrees(tgtYaw - lockYaw) * (1f - (float) Math.exp(-followSpeed.value * dt));
        p.setYRot(lockYaw);
        p.setXRot(lockPitch);
        p.yRotO = lockYaw;
        p.xRotO = lockPitch;

        double sm = smoothing.value;
        float a = sm <= 0 ? 1f : 1f - (float) Math.pow(sm, dt * 60.0);
        camYaw += Mth.wrapDegrees(tgtYaw - camYaw) * a;
        camPitch += (tgtPitch - camPitch) * a;

        Vec3 eye = p.getEyePosition();
        double k = 1.0 - Math.exp(-35 * dt);
        x += (eye.x - x) * k;
        y += (eye.y - y) * k;
        z += (eye.z - z) * k;
        cam.setPos(x, y, z);
        cam.setYRot(camYaw);
        cam.setXRot(camPitch);
        cam.setOldPosAndRot();
        if (interact.on() && c.screen == null) c.hitResult = pickFromCamera(c, p);
    }
}

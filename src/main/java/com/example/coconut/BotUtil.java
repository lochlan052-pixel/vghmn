package com.example.coconut;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Helpers shared by the bots: placing blocks, moving the hotbar items around, steering with the movement keys. */
final class BotUtil {
    private BotUtil() {
    }

    static int count(LocalPlayer p, Item item) {
        Inventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < 36; i++) if (inv.getItem(i).is(item)) n += inv.getItem(i).getCount();
        return n;
    }

    /** Selects the item if it is in the hotbar. If it is deeper in the inventory it is swapped in and true comes next tick. */
    static boolean select(Minecraft c, LocalPlayer p, Item item) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < 9; i++) {
            if (inv.getItem(i).is(item)) {
                inv.setSelectedSlot(i);
                return true;
            }
        }
        for (int i = 9; i < 36; i++) {
            if (inv.getItem(i).is(item)) {
                c.gameMode.handleInventoryMouseClick(p.inventoryMenu.containerId, i, inv.getSelectedSlot(), ClickType.SWAP, p);
                return false;
            }
        }
        return false;
    }

    /** Any plain block the player carries (no chests, no falling blocks). */
    static BlockItem anyBuildItem(LocalPlayer p) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty() || !(st.getItem() instanceof BlockItem bi)) continue;
            BlockState d = bi.getBlock().defaultBlockState();
            if (d.hasBlockEntity() || bi.getBlock() instanceof FallingBlock) continue;
            return bi;
        }
        return null;
    }

    static Direction supportFace(Minecraft c, BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockPos nb = pos.relative(d);
            BlockState ns = c.level.getBlockState(nb);
            if (!ns.canBeReplaced() && ns.isFaceSturdy(c.level, nb, d.getOpposite())) return d;
        }
        return null;
    }

    /** Places the item at pos by clicking a neighbouring block. Returns true if a click was sent. */
    static boolean place(Minecraft c, LocalPlayer p, BlockPos pos, Item item) {
        if (c.level == null || c.gameMode == null) return false;
        if (!c.level.getBlockState(pos).canBeReplaced()) return false;
        Direction d = supportFace(c, pos);
        if (d == null) return false;
        if (!select(c, p, item)) return false;
        BlockPos nb = pos.relative(d);
        Direction face = d.getOpposite();
        Vec3 hit = Vec3.atCenterOf(nb).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        c.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, new BlockHitResult(hit, face, nb, false));
        p.swing(InteractionHand.MAIN_HAND);
        return true;
    }

    static void releaseKeys(Minecraft c) {
        c.options.keyUp.setDown(false);
        c.options.keyDown.setDown(false);
        c.options.keyLeft.setDown(false);
        c.options.keyRight.setDown(false);
        c.options.keyJump.setDown(false);
        c.options.keySprint.setDown(false);
    }

    /** Looks toward a point and holds forward. Jumps when blocked by a wall. */
    static void walkToward(Minecraft c, LocalPlayer p, Vec3 target, boolean sprint, float turnSpeed) {
        Targets.turn(p, target, turnSpeed, false);
        c.options.keyUp.setDown(true);
        c.options.keySprint.setDown(sprint);
        c.options.keyJump.setDown(p.horizontalCollision && p.onGround());
    }
}

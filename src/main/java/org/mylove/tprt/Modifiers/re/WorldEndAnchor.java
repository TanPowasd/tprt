package org.mylove.tprt.Modifiers.re;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import slimeknights.tconstruct.library.tools.item.IModifiable;
import slimeknights.tconstruct.library.tools.nbt.ToolStack;
import top.theillusivec4.curios.api.CuriosApi;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * One rewind point. Keep values and item identities, never live ItemStacks, players or levels.
 * Restore the same slot order as capture, including non-equipped Curios positions.
 */
final class WorldEndAnchor {
    private final ResourceKey<Level> dimension;
    private final Vec3 pos;
    private final float yRot;
    private final float xRot;
    private final float health;
    private final int foodLevel;
    private final float saturation;
    private final Map<String, SavedSlotDamage> slotDamages = new HashMap<>();

    WorldEndAnchor(Player player, ResourceKey<Level> dimension, Vec3 pos, float yRot, float xRot, float health) {
        this.dimension = dimension;
        this.pos = pos;
        this.yRot = yRot;
        this.xRot = xRot;
        visitSlots(player, this::recordSlotDamage);
        FoodData food = player.getFoodData();
        this.health = Math.max(1.0f, health);
        foodLevel = food.getFoodLevel();
        saturation = food.getSaturationLevel();
    }

    float health() {
        return health;
    }

    void returnPlayer(Player player) {
        if (player instanceof ServerPlayer serverPlayer) {
            ServerLevel targetLevel = serverPlayer.server.getLevel(dimension);
            if (targetLevel == null) {
                targetLevel = serverPlayer.serverLevel();
            }
            Vec3 safeLanding = findSafeRewindPos(targetLevel, serverPlayer, pos);
            if (targetLevel != serverPlayer.serverLevel()) {
                serverPlayer.teleportTo(targetLevel, safeLanding.x, safeLanding.y, safeLanding.z, yRot, xRot);
            } else {
                serverPlayer.teleportTo(safeLanding.x, safeLanding.y, safeLanding.z);
            }
            serverPlayer.fallDistance = 0.0f;
        }
    }

    void restoreSupplies(Player player) {
        FoodData food = player.getFoodData();
        if (food.getFoodLevel() < foodLevel) {
            food.setFoodLevel(foodLevel);
        }
        if (food.getSaturationLevel() < saturation) {
            food.setSaturation(saturation);
        }
        visitSlots(player, this::restoreSlotDamage);
    }

    private static void visitSlots(Player player, BiConsumer<String, ItemStack> visitor) {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            visitor.accept("eq:" + slot.getName(), player.getItemBySlot(slot));
        }
        CuriosApi.getCuriosInventory(player).resolve().ifPresent(inv -> {
            for (var entry : inv.getCurios().entrySet()) {
                String slotId = entry.getKey();
                var stacks = entry.getValue().getStacks();
                for (int i = 0; i < stacks.getSlots(); i++) {
                    visitor.accept("curio:" + slotId + ":" + i, stacks.getStackInSlot(i));
                }
            }
        });
    }

    private void recordSlotDamage(String slotKey, ItemStack stack) {
        if (stack.isEmpty()) return;
        if (stack.getItem() instanceof IModifiable && ToolStack.isInitialized(stack)) {
            slotDamages.put(slotKey, new SavedSlotDamage(stack.getItem(), ToolStack.from(stack).getDamage()));
        } else if (stack.isDamageableItem()) {
            slotDamages.put(slotKey, new SavedSlotDamage(stack.getItem(), stack.getDamageValue()));
        }
    }

    private void restoreSlotDamage(String slotKey, ItemStack stack) {
        if (stack.isEmpty()) return;
        SavedSlotDamage saved = slotDamages.get(slotKey);
        if (saved == null || stack.getItem() != saved.item) return;
        if (stack.getItem() instanceof IModifiable && ToolStack.isInitialized(stack)) {
            ToolStack tool = ToolStack.from(stack);
            if (tool.getDamage() > saved.damage) {
                tool.setDamage(saved.damage);
            }
        } else if (stack.isDamageableItem() && stack.getDamageValue() > saved.damage) {
            stack.setDamageValue(saved.damage);
        }
    }

    /** 校验回溯锚点是否已被后续放置的方块填埋或被岩浆淹没, 自动寻找附近安全站立空间防卡墙窒息 */
    private static Vec3 findSafeRewindPos(ServerLevel level, Player player, Vec3 desired) {
        if (isSpaceSafe(level, player, desired)) {
            return desired;
        }
        for (int dy = 1; dy <= 4; dy++) {
            Vec3 up = desired.add(0.0D, dy, 0.0D);
            if (isSpaceSafe(level, player, up)) {
                return up;
            }
        }
        for (int r = 1; r <= 2; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    for (int dy = 0; dy <= 2; dy++) {
                        Vec3 candidate = desired.add(dx, dy, dz);
                        if (isSpaceSafe(level, player, candidate)) {
                            return candidate;
                        }
                    }
                }
            }
        }
        return desired;
    }

    private static boolean isSpaceSafe(ServerLevel level, Player player, Vec3 pos) {
        double halfW = player.getBbWidth() * 0.45D;
        double h = player.getBbHeight();
        AABB box = new AABB(pos.x - halfW, pos.y, pos.z - halfW, pos.x + halfW, pos.y + h, pos.z + halfW);
        if (!level.noCollision(player, box)) {
            return false;
        }
        BlockPos feet = BlockPos.containing(pos.x, pos.y, pos.z);
        BlockPos head = BlockPos.containing(pos.x, pos.y + 1.0D, pos.z);
        return !level.getFluidState(feet).is(FluidTags.LAVA) && !level.getFluidState(head).is(FluidTags.LAVA);
    }

    private record SavedSlotDamage(Item item, int damage) {
    }
}

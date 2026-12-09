package com.mrgregles.bsp_region_guard.item;

import com.mrgregles.bsp_region_guard.registry.ModItems;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.List;

/**
 * The Raid Key (D410, look 17A, D420): found in an extraction arena's Epic loot and above, it opens one of that arena's
 * secret doors and takes the holder out at once. It names its arena; it never reaches a stash and vanishes when its
 * holder leaves the raid.
 */
public class RaidKeyItem extends Item {
    public static final String ARENA = "raidArena", ARENA_NAME = "raidArenaName", DIM = "raidDim";

    public RaidKeyItem() {
        super(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC));
    }

    /** A key for an arena. */
    public static ItemStack forArena(String dimension, String arenaId, String arenaName) {
        ItemStack s = new ItemStack(ModItems.RAID_KEY.get());
        s.getOrCreateTag().putString(ARENA, arenaId);
        s.getOrCreateTag().putString(ARENA_NAME, arenaName);
        s.getOrCreateTag().putString(DIM, dimension);
        return s;
    }

    public static boolean isKey(ItemStack s) {
        return s.is(ModItems.RAID_KEY.get());
    }

    /** Whether this key opens doors of the arena {@code arenaId} in {@code dimension}. */
    public static boolean opens(ItemStack s, String dimension, String arenaId) {
        return isKey(s) && s.hasTag() && arenaId.equals(s.getTag().getString(ARENA)) && dimension.equals(s.getTag().getString(DIM));
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> lines, TooltipFlag flag) {
        String name = stack.hasTag() ? stack.getTag().getString(ARENA_NAME) : "";
        lines.add(Component.literal(name.isEmpty() ? "Any arena's raid" : name + ", this raid only").withStyle(ChatFormatting.GRAY));
        lines.add(Component.literal("Opens a secret door.").withStyle(ChatFormatting.GRAY));
        lines.add(Component.literal("Vanishes when you leave.").withStyle(ChatFormatting.RED));
    }
}

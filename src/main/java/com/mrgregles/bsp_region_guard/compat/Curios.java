package com.mrgregles.bsp_region_guard.compat;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.items.IItemHandler;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The only class that touches Curios, which is optional: the items a player wears in Curios slots, read by
 * reflection ({@code CuriosApi.getCuriosInventory(entity)} then {@code getEquippedCurios()}, Curios 5.x for 1.20.1),
 * so Region Guard neither compiles against Curios nor fails without it. Any error is logged once and treated as
 * "nothing worn".
 */
public final class Curios {
    private static Method inventory, equipped;
    private static boolean failed;

    private Curios() {
    }

    public static List<ItemStack> equipped(LivingEntity entity) {
        List<ItemStack> out = new ArrayList<>();
        if (failed || !ModList.get().isLoaded("curios")) {
            return out;
        }
        try {
            if (inventory == null) {
                inventory = Class.forName("top.theillusivec4.curios.api.CuriosApi").getMethod("getCuriosInventory", LivingEntity.class);
            }
            Object lazy = inventory.invoke(null, entity);
            Optional<?> handler = lazy instanceof LazyOptional<?> lo ? lo.resolve() : Optional.empty();
            if (handler.isEmpty()) {
                return out;
            }
            if (equipped == null) {
                equipped = handler.get().getClass().getMethod("getEquippedCurios");
            }
            if (equipped.invoke(handler.get()) instanceof IItemHandler items) {
                for (int i = 0; i < items.getSlots(); i++) {
                    out.add(items.getStackInSlot(i));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
            BSPRegionGuard.LOGGER.warn("Could not read Curios slots ({}); banned items worn there are not checked.", e.toString());
        }
        return out;
    }

    /**
     * Takes everything the entity wears in Curios slots off it (extraction's locker, D383), as {@code slot} and {@code item}
     * tags; empty without Curios or when the slots can't be written. Put back with {@link #putBack}.
     */
    public static net.minecraft.nbt.ListTag takeAll(LivingEntity entity) {
        net.minecraft.nbt.ListTag out = new net.minecraft.nbt.ListTag();
        IItemHandler items = handler(entity);
        if (!(items instanceof net.minecraftforge.items.IItemHandlerModifiable m)) {
            return out;
        }
        for (int i = 0; i < m.getSlots(); i++) {
            ItemStack s = m.getStackInSlot(i);
            if (!s.isEmpty()) {
                net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
                t.putInt("slot", i);
                t.put("item", s.save(new net.minecraft.nbt.CompoundTag()));
                out.add(t);
                m.setStackInSlot(i, ItemStack.EMPTY);
            }
        }
        return out;
    }

    /** Everything worn in Curios slots now, taken off (what a raider carries out or loses); empty without Curios. */
    public static List<ItemStack> clear(LivingEntity entity) {
        List<ItemStack> out = new ArrayList<>();
        IItemHandler items = handler(entity);
        if (items instanceof net.minecraftforge.items.IItemHandlerModifiable m) {
            for (int i = 0; i < m.getSlots(); i++) {
                ItemStack s = m.getStackInSlot(i);
                if (!s.isEmpty()) {
                    out.add(s);
                    m.setStackInSlot(i, ItemStack.EMPTY);
                }
            }
        }
        return out;
    }

    /**
     * Puts back what {@link #takeAll} took. A slot that is gone or taken meanwhile gives its item back in the returned
     * list, for the caller to place in the inventory.
     */
    public static List<ItemStack> putBack(LivingEntity entity, net.minecraft.nbt.ListTag taken) {
        List<ItemStack> left = new ArrayList<>();
        IItemHandler items = handler(entity);
        for (net.minecraft.nbt.Tag tag : taken) {
            net.minecraft.nbt.CompoundTag t = (net.minecraft.nbt.CompoundTag) tag;
            ItemStack s = ItemStack.of(t.getCompound("item"));
            int i = t.getInt("slot");
            if (items instanceof net.minecraftforge.items.IItemHandlerModifiable m && i >= 0 && i < m.getSlots() && m.getStackInSlot(i).isEmpty()) {
                m.setStackInSlot(i, s);
            } else if (!s.isEmpty()) {
                left.add(s);
            }
        }
        return left;
    }

    @org.jetbrains.annotations.Nullable
    private static IItemHandler handler(LivingEntity entity) {
        if (failed || ModList.get() == null || !ModList.get().isLoaded("curios")) {
            return null;
        }
        try {
            if (inventory == null) {
                inventory = Class.forName("top.theillusivec4.curios.api.CuriosApi").getMethod("getCuriosInventory", LivingEntity.class);
            }
            Object lazy = inventory.invoke(null, entity);
            Optional<?> h = lazy instanceof LazyOptional<?> lo ? lo.resolve() : Optional.empty();
            if (h.isEmpty()) {
                return null;
            }
            if (equipped == null) {
                equipped = h.get().getClass().getMethod("getEquippedCurios");
            }
            return equipped.invoke(h.get()) instanceof IItemHandler items ? items : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            failed = true;
            BSPRegionGuard.LOGGER.warn("Could not reach Curios slots ({}); they stay on raiders.", e.toString());
            return null;
        }
    }
}

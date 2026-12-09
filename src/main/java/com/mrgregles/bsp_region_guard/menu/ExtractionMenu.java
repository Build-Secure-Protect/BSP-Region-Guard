package com.mrgregles.bsp_region_guard.menu;

import com.mrgregles.bsp_region_guard.arena.Extraction;
import com.mrgregles.bsp_region_guard.block.RaidBlocks;
import com.mrgregles.bsp_region_guard.registry.ModMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * The Extraction Chest's screen (11A, X4): nine extraction slots above the player's inventory, and EXTRACT. The slots take
 * only what may be extracted (never kit items or Raid Keys, D385, D439), up to the raider's limit ({@link Extraction#limit}).
 * EXTRACT (menu button 0) starts the 10-second countdown with what was put in and closes the screen; the countdown then
 * shows at the top of the screen. Closing without EXTRACT gives the stacks back (D445). Replaces the one-row chest of X3.
 */
public class ExtractionMenu extends AbstractContainerMenu {
    public static final int EXTRACT = 0;
    /** Where the slots sit in the screen (GUI pixels from its corner). */
    public static final int BOX_Y = 24, INV_Y = 96, HOTBAR_Y = 154;

    private final SimpleContainer box = new SimpleContainer(Extraction.SLOTS_A_GO);
    private final Level level;
    private final BlockPos pos;
    private final int limit, used, allowance, point;

    /** The server's side, when a raider right-clicks an open chest. */
    public ExtractionMenu(int id, Inventory inv, BlockPos pos, int limit, int used, int slots, int point) {
        super(ModMenus.EXTRACTION_CHEST.get(), id);
        this.level = inv.player.level();
        this.pos = pos;
        this.limit = limit;
        this.used = used;
        this.allowance = slots;
        this.point = point;
        addSlots(inv);
    }

    /** The client's side, from what {@link #write} sent. */
    public ExtractionMenu(int id, Inventory inv, FriendlyByteBuf buf) {
        super(ModMenus.EXTRACTION_CHEST.get(), id);
        this.level = inv.player.level();
        this.pos = buf.readBlockPos();
        this.limit = buf.readVarInt();
        this.used = buf.readVarInt();
        this.allowance = buf.readVarInt();
        this.point = buf.readVarInt();
        addSlots(inv);
    }

    /** What the client's side needs: the chest, the limit now, the allowance used and whole, the point's number (from 1). */
    public static void write(FriendlyByteBuf buf, BlockPos pos, int limit, int used, int slots, int point) {
        buf.writeBlockPos(pos);
        buf.writeVarInt(limit);
        buf.writeVarInt(used);
        buf.writeVarInt(slots);
        buf.writeVarInt(point);
    }

    private void addSlots(Inventory inv) {
        for (int i = 0; i < Extraction.SLOTS_A_GO; i++) {
            addSlot(new Slot(box, i, 8 + i * 18, BOX_Y) {
                @Override
                public boolean mayPlace(ItemStack s) {
                    return Extraction.mayDeposit(s) && (hasItem() || filled() < limit);
                }
            });
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inv, col + row * 9 + 9, 8 + col * 18, INV_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inv, col, 8 + col * 18, HOTBAR_Y));
        }
    }

    public int filled() {
        int n = 0;
        for (int i = 0; i < Extraction.SLOTS_A_GO; i++) {
            if (!box.getItem(i).isEmpty()) {
                n++;
            }
        }
        return n;
    }

    public int limit() {
        return limit;
    }

    public int used() {
        return used;
    }

    /** The raider's whole allowance in stacks (13, or their pack's). */
    public int slots() {
        return allowance;
    }

    public int point() {
        return point;
    }

    public BlockPos pos() {
        return pos;
    }

    /** EXTRACT: the countdown starts with what is in the slots (server), and the screen closes. */
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (id != EXTRACT || !(player instanceof ServerPlayer sp)) {
            return id == EXTRACT;
        }
        List<ItemStack> in = new ArrayList<>();
        for (int i = 0; i < Extraction.SLOTS_A_GO; i++) {
            ItemStack s = box.removeItemNoUpdate(i);
            if (!s.isEmpty()) {
                in.add(s);
            }
        }
        if (in.isEmpty()) {
            return false;
        }
        Extraction.deposit(sp, pos, in); // gives back what it can't take
        sp.closeContainer();
        return true;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack s = slot.getItem(), copy = s.copy();
        int n = Extraction.SLOTS_A_GO;
        if (index < n ? !moveItemStackTo(s, n, slots.size(), true) : !moveInto(s)) {
            return ItemStack.EMPTY;
        }
        if (s.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return copy;
    }

    /** Shift-click from the inventory: whole stacks into empty extraction slots, within the limit. */
    private boolean moveInto(ItemStack s) {
        for (int i = 0; i < Extraction.SLOTS_A_GO; i++) {
            Slot slot = slots.get(i);
            if (!slot.hasItem() && slot.mayPlace(s)) {
                slot.setByPlayer(s.split(s.getCount()));
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 36 && level.getBlockState(pos).hasProperty(RaidBlocks.PHASE);
    }

    /** Closed without EXTRACT: the stacks go back (D445). */
    @Override
    public void removed(Player player) {
        super.removed(player);
        clearContainer(player, box); // empty after EXTRACT
    }

    /**
     * Puts what is in the slots back into the player's inventory (dropped at their feet when it is full), even when they
     * have just disconnected, so a raid exit counts it as carried (audit X7). The screen is then empty.
     */
    public void giveBack(ServerPlayer player) {
        for (int i = 0; i < Extraction.SLOTS_A_GO; i++) {
            ItemStack s = box.removeItemNoUpdate(i);
            if (!s.isEmpty() && !player.getInventory().add(s) && !s.isEmpty()) {
                player.drop(s, false);
            }
        }
    }

    /** For tests: what is in the slots. */
    public SimpleContainer box() {
        return box;
    }
}

package com.mrgregles.bsp_region_guard.registry;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.block.ArenaViewerBlock;
import com.mrgregles.bsp_region_guard.block.ArenaViewerBlockEntity;
import com.mrgregles.bsp_region_guard.block.InsuranceStandBlock;
import com.mrgregles.bsp_region_guard.block.InsuranceStandBlockEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Region Guard's blocks: the Arena Viewer (D284) and the Insurance Stand (D274, D331). */
public final class ModBlocks {
    public static final DeferredRegister<Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, BSPRegionGuard.MODID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, BSPRegionGuard.MODID);

    public static final RegistryObject<Block> ARENA_VIEWER = BLOCKS.register("arena_viewer", ArenaViewerBlock::new);
    /** No crafting recipe: the creative tab or {@code /give} only (D304). */
    public static final RegistryObject<Item> ARENA_VIEWER_ITEM = ModItems.ITEMS.register("arena_viewer",
            () -> new BlockItem(ARENA_VIEWER.get(), new Item.Properties().rarity(Rarity.UNCOMMON)));
    @SuppressWarnings("DataFlowIssue")
    public static final RegistryObject<BlockEntityType<ArenaViewerBlockEntity>> ARENA_VIEWER_ENTITY = BLOCK_ENTITIES.register("arena_viewer",
            () -> BlockEntityType.Builder.of(ArenaViewerBlockEntity::new, ARENA_VIEWER.get()).build(null));

    public static final RegistryObject<Block> INSURANCE_STAND = BLOCKS.register("insurance_stand", InsuranceStandBlock::new);
    /** Like the viewer: no crafting recipe, admins only. */
    public static final RegistryObject<Item> INSURANCE_STAND_ITEM = ModItems.ITEMS.register("insurance_stand",
            () -> new BlockItem(INSURANCE_STAND.get(), new Item.Properties().rarity(Rarity.UNCOMMON)));
    @SuppressWarnings("DataFlowIssue")
    public static final RegistryObject<BlockEntityType<InsuranceStandBlockEntity>> INSURANCE_STAND_ENTITY = BLOCK_ENTITIES.register("insurance_stand",
            () -> BlockEntityType.Builder.of(InsuranceStandBlockEntity::new, INSURANCE_STAND.get()).build(null));

    // extraction mode, X2: placed by an arena's growth (no items), and the gate and stash admins place
    public static final RegistryObject<Block> EXTRACTION_CHEST = BLOCKS.register("extraction_chest", com.mrgregles.bsp_region_guard.block.RaidBlocks.ExtractionChest::new);
    public static final RegistryObject<Block> GATEWAY_PAD = BLOCKS.register("gateway_pad", com.mrgregles.bsp_region_guard.block.RaidBlocks.GatewayPad::new);
    public static final RegistryObject<Block> VAULT_DOOR = BLOCKS.register("vault_door", com.mrgregles.bsp_region_guard.block.RaidBlocks.VaultDoor::new);
    public static final RegistryObject<Block> RAID_GATE = BLOCKS.register("raid_gate", com.mrgregles.bsp_region_guard.block.RaidBlocks.RaidGate::new);
    public static final RegistryObject<Item> RAID_GATE_ITEM = ModItems.ITEMS.register("raid_gate",
            () -> new BlockItem(RAID_GATE.get(), new Item.Properties().rarity(Rarity.UNCOMMON)));
    public static final RegistryObject<Block> STASH = BLOCKS.register("stash", com.mrgregles.bsp_region_guard.block.RaidBlocks.Stash::new);
    public static final RegistryObject<Item> STASH_ITEM = ModItems.ITEMS.register("stash",
            () -> new BlockItem(STASH.get(), new Item.Properties().rarity(Rarity.UNCOMMON)));
    @SuppressWarnings("DataFlowIssue")
    public static final RegistryObject<BlockEntityType<com.mrgregles.bsp_region_guard.block.RaidBlocks.Beam>> RAID_BEAM_ENTITY = BLOCK_ENTITIES.register("raid_beam",
            () -> BlockEntityType.Builder.of(com.mrgregles.bsp_region_guard.block.RaidBlocks.Beam::new, EXTRACTION_CHEST.get(), GATEWAY_PAD.get()).build(null));
    @SuppressWarnings("DataFlowIssue")
    public static final RegistryObject<BlockEntityType<com.mrgregles.bsp_region_guard.block.RaidBlocks.Gate>> RAID_GATE_ENTITY = BLOCK_ENTITIES.register("raid_gate",
            () -> BlockEntityType.Builder.of(com.mrgregles.bsp_region_guard.block.RaidBlocks.Gate::new, RAID_GATE.get()).build(null));

    private ModBlocks() {
    }

    /** Before {@link ModItems#register}, so the block item joins the item register. */
    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        modBus.addListener(ModBlocks::onCreativeTabs);
    }

    private static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(ARENA_VIEWER_ITEM);
            event.accept(INSURANCE_STAND_ITEM);
            event.accept(RAID_GATE_ITEM);
            event.accept(STASH_ITEM);
            event.accept(ModItems.RAID_KEY);
        }
    }
}

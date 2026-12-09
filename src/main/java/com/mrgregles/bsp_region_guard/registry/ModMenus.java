package com.mrgregles.bsp_region_guard.registry;

import com.mrgregles.bsp_region_guard.BSPRegionGuard;
import com.mrgregles.bsp_region_guard.menu.ExtractionMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraftforge.common.extensions.IForgeMenuType;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/** Region Guard's container screens: the Extraction Chest (11A, X4). */
public final class ModMenus {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(ForgeRegistries.MENU_TYPES, BSPRegionGuard.MODID);

    public static final RegistryObject<MenuType<ExtractionMenu>> EXTRACTION_CHEST = MENUS.register("extraction_chest",
            () -> IForgeMenuType.create(ExtractionMenu::new));

    private ModMenus() {
    }

    public static void register(IEventBus modBus) {
        MENUS.register(modBus);
    }
}

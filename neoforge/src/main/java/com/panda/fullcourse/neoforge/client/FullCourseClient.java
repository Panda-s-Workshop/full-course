package com.panda.fullcourse.neoforge.client;

import com.panda.fullcourse.FullCourse;
import com.panda.fullcourse.client.BrickOvenScreen;
import com.panda.fullcourse.client.ClientOptions;
import com.panda.fullcourse.client.ClientSync;
import com.panda.fullcourse.client.CookingPotScreen;
import com.panda.fullcourse.client.CuttingBoardRenderer;
import com.panda.fullcourse.client.DevExit;
import com.panda.fullcourse.client.FoodTooltips;
import com.panda.fullcourse.client.JournalScreen;
import com.panda.fullcourse.client.KitchenRecipes;
import com.panda.fullcourse.client.MealHud;
import com.panda.fullcourse.client.PotSoupTint;
import com.panda.fullcourse.client.compat.cfb.CookingForBlockheadsClient;
import com.panda.fullcourse.food.TastingJournalItem;
import com.panda.fullcourse.kitchen.CuttingBoardBlockEntity;
import com.panda.fullcourse.neoforge.client.compat.AppleSkinCompat;
import com.panda.fullcourse.network.ProfilesPayload;
import com.panda.fullcourse.network.RecoveryPayload;
import com.panda.fullcourse.network.RulesPayload;
import com.panda.fullcourse.platform.registry.DeferredHolder;
import com.panda.fullcourse.registry.ModBlockEntities;
import com.panda.fullcourse.registry.ModBlocks;
import com.panda.fullcourse.registry.ModMenus;
import com.panda.fullcourse.registry.ModRecipes;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RecipesReceivedEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
import net.neoforged.neoforge.client.event.RenderHudLayerEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.client.gui.VanillaHudLayers;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The NeoForge client entry point: hands the common client registrations NeoForge's events. */
@Mod(value = FullCourse.MODID, dist = Dist.CLIENT)
public final class FullCourseClient {
    private static final DeferredRegister<MenuScreens.ScreenConstructor<?, ?>> SCREENS = DeferredRegister.create(ClientRegistries.MENU_SCREEN, FullCourse.MODID);
    private static final DeferredRegister<BlockEntityRendererProvider<?, ?>> RENDERERS = DeferredRegister.create(ClientRegistries.BLOCK_ENTITY_RENDERER, FullCourse.MODID);

    public FullCourseClient(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, NeoForgeClientConfig.SPEC);
        // the mod list's Config button: NeoForge's own screen for the client and server settings
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        ClientOptions.use(new NeoForgeClientConfig());
        modBus.addListener((RegisterClientPayloadHandlersEvent e) -> {
            e.register(ProfilesPayload.TYPE, (payload, context) -> ClientSync.received(payload));
            e.register(RecoveryPayload.TYPE, (payload, context) -> ClientSync.recovered());
            e.register(RulesPayload.TYPE, (payload, context) -> ClientSync.received(payload));
        });
        // each under the id of the menu or block entity type it draws
        screen(ModMenus.COOKING_POT, CookingPotScreen::new);
        screen(ModMenus.BRICK_OVEN, BrickOvenScreen::new);
        SCREENS.register(modBus);
        BlockEntityRendererProvider<CuttingBoardBlockEntity, CuttingBoardRenderer.State> board = CuttingBoardRenderer::new;
        RENDERERS.register(ModBlockEntities.CUTTING_BOARD.getId().getPath(), () -> board);
        RENDERERS.register(modBus);
        modBus.addListener((RegisterColorHandlersEvent.BlockTintSources e) -> e.register(List.of(new PotSoupTint()), ModBlocks.COOKING_POT.get()));
        // the meal row sits where the food bar was, above the mount's hearts when riding; it stacks the rows above it,
        // with room for the held-food marker so the held item's name and the action bar clear it. Moved off the hotbar by
        // the player's settings, it leaves the stack alone
        modBus.addListener((RegisterHudLayersEvent e) -> e.registerAbove(VanillaHudLayers.VEHICLE_HEALTH, MealHud.LAYER, g -> {
            Hud hud = Minecraft.getInstance().gui.hud;
            if (MealHud.extract(g, g.guiHeight() - hud.rightHeight + 9) && MealHud.stacksOnHotbar()) hud.rightHeight += MealHud.lift() + MealHud.MARKER_ROOM;
        }));
        NeoForge.EVENT_BUS.addListener((RenderHudLayerEvent.Pre e) -> {
            if (e.getName().equals(VanillaHudLayers.FOOD_LEVEL) && MealHud.active()) e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((ItemTooltipEvent e) -> FoodTooltips.onTooltip(e.getItemStack(), e.getToolTip()));
        TastingJournalItem.setOpener(JournalScreen::open);
        if (ModList.get().isLoaded("appleskin")) AppleSkinCompat.register();
        if (ModList.get().isLoaded("cookingforblockheads")) CookingForBlockheadsClient.register();
        NeoForge.EVENT_BUS.addListener((GameShuttingDownEvent e) -> DevExit.onClientStopping());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> ClientSync.disconnected());
        // before recipe viewers read them (JEI listens at the lowest priority); only an event that carries the kitchen's types
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, false, (RecipesReceivedEvent e) -> {
            if (e.getRecipeTypes().containsAll(ModRecipes.kitchenTypes())) {
                KitchenRecipes.received(type -> e.getRecipeMap().byType((RecipeType) type));
            }
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> ClientSync.tick());
    }

    private static <M extends AbstractContainerMenu, U extends Screen & MenuAccess<M>> void screen(DeferredHolder<MenuType<?>, MenuType<M>> type, MenuScreens.ScreenConstructor<M, U> screen) {
        SCREENS.register(type.getId().getPath(), () -> screen);
    }
}

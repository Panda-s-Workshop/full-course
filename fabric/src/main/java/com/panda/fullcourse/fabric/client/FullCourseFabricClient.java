package com.panda.fullcourse.fabric.client;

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
import com.panda.fullcourse.network.ProfilesPayload;
import com.panda.fullcourse.network.RecoveryPayload;
import com.panda.fullcourse.network.RulesPayload;
import com.panda.fullcourse.registry.ModBlockEntities;
import com.panda.fullcourse.registry.ModBlocks;
import com.panda.fullcourse.registry.ModMenus;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.recipe.v1.sync.ClientRecipeSynchronizedEvent;
import net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.crafting.RecipeType;

/** The Fabric client entry point: hands the common client registrations to Fabric API's registries and events. */
public final class FullCourseFabricClient implements ClientModInitializer {
    /** Vanilla draws the food row 39 px above the bottom, 9 px tall, and mount hearts in its place when riding. */
    private static final int FOOD_ROW_BOTTOM = 30;

    @Override
    public void onInitializeClient() {
        ClientOptions.use(FabricClientConfig.load());
        ClientPlayNetworking.registerGlobalReceiver(ProfilesPayload.TYPE, (payload, context) -> ClientSync.received(payload));
        ClientPlayNetworking.registerGlobalReceiver(RecoveryPayload.TYPE, (payload, context) -> ClientSync.recovered());
        ClientPlayNetworking.registerGlobalReceiver(RulesPayload.TYPE, (payload, context) -> ClientSync.received(payload));
        screen(ModMenus.COOKING_POT.get(), CookingPotScreen::new);
        screen(ModMenus.BRICK_OVEN.get(), BrickOvenScreen::new);
        BlockEntityRendererProvider<CuttingBoardBlockEntity, CuttingBoardRenderer.State> board = CuttingBoardRenderer::new;
        Registry.register(BuiltInClientRegistries.BLOCK_ENTITY_RENDERER, BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(ModBlockEntities.CUTTING_BOARD.get()), board);
        BlockColorRegistry.register(List.of(new PotSoupTint()), ModBlocks.COOKING_POT.get());
        // the meal row replaces the food bar, sits above the mount's hearts when riding, and lifts the air bubbles over it
        // (and over the held-food marker above it); moved off the hotbar by the player's settings, it lifts nothing
        HudElementRegistry.replaceElement(VanillaHudElements.FOOD_BAR, vanilla -> new Wrapped(vanilla, g -> {
            if (!MealHud.active()) vanilla.extractRenderState(g);
        }));
        HudElementRegistry.attachElementAfter(VanillaHudElements.MOUNT_HEALTH, MealHud.LAYER, g -> {
            var player = Minecraft.getInstance().player;
            if (player == null) return;
            MealHud.extract(g, g.guiHeight() - FOOD_ROW_BOTTOM - 10 * MealHud.vehicleHeartRows(player));
        });
        HudElementRegistry.replaceElement(VanillaHudElements.AIR_BAR, vanilla -> new Wrapped(vanilla, g -> {
            if (!MealHud.active() || !MealHud.stacksOnHotbar()) {
                vanilla.extractRenderState(g);
                return;
            }
            g.pose().pushMatrix();
            g.pose().translate(0, -(MealHud.lift() - 10 + MealHud.MARKER_ROOM));
            vanilla.extractRenderState(g);
            g.pose().popMatrix();
        }));
        // the held item's name sits where the lifted air bubbles now are (and the row, when mount hearts lift it): lift it too
        HudElementRegistry.replaceElement(VanillaHudElements.HELD_ITEM_TOOLTIP, vanilla -> new Wrapped(vanilla, g -> {
            var player = Minecraft.getInstance().player;
            if (player == null || !MealHud.active() || !MealHud.stacksOnHotbar()) {
                vanilla.extractRenderState(g);
                return;
            }
            g.pose().pushMatrix();
            g.pose().translate(0, -(MealHud.lift() - 10 + MealHud.MARKER_ROOM + 10 * MealHud.vehicleHeartRows(player)));
            vanilla.extractRenderState(g);
            g.pose().popMatrix();
        }));
        // vanilla's action-bar message sits just above the held item's name: lifted as far as the name is, so the two
        // keep vanilla's spacing and the message clears the row too; NeoForge already stacks it above the HUD
        HudElementRegistry.replaceElement(VanillaHudElements.OVERLAY_MESSAGE, vanilla -> new Wrapped(vanilla, g -> {
            var player = Minecraft.getInstance().player;
            int lift = player == null || !MealHud.active() || !MealHud.stacksOnHotbar() ? 0 : Math.max(0, MealHud.lift() - 10 + MealHud.MARKER_ROOM + 10 * MealHud.vehicleHeartRows(player));
            if (lift == 0) {
                vanilla.extractRenderState(g);
                return;
            }
            g.pose().pushMatrix();
            g.pose().translate(0, -lift);
            vanilla.extractRenderState(g);
            g.pose().popMatrix();
        }));
        ItemTooltipCallback.EVENT.register((stack, context, flags, lines) -> FoodTooltips.onTooltip(stack, lines));
        TastingJournalItem.setOpener(JournalScreen::open);
        // client entrypoints run after every mod's main one, so the button follows Cooking for Blockheads' own
        if (FabricLoader.getInstance().isModLoaded("cookingforblockheads")) CookingForBlockheadsClient.register();
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> DevExit.onClientStopping());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> ClientSync.disconnected());
        ClientRecipeSynchronizedEvent.EVENT.register((mc, recipes) -> KitchenRecipes.received(type -> recipes.getAllOfType((RecipeType) type)));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> ClientSync.tick());
    }

    /** The screen a menu opens: a client registry entry under the menu type's own name. */
    private static <M extends AbstractContainerMenu, U extends Screen & MenuAccess<M>> void screen(MenuType<M> type, MenuScreens.ScreenConstructor<M, U> screen) {
        Registry.register(BuiltInClientRegistries.MENU_SCREEN, BuiltInRegistries.MENU.getKey(type), screen);
    }

    /** A vanilla HUD element drawn our way. Its own per-frame update still runs: timers and animations live there. */
    private record Wrapped(HudElement vanilla, Consumer<GuiGraphicsExtractor> draw) implements HudElement {
        @Override
        public void update(DeltaTracker delta) {
            vanilla.update(delta);
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor g) {
            draw.accept(g);
        }
    }
}

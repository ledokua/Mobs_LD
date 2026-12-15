package net.ledok.mobs_ld.client;

import net.fabricmc.api.ClientModInitializer;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.ledok.mobs_ld.client.mob.HitTrackBaker;
import net.ledok.mobs_ld.mob.LdMob;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.BoggedRenderer;
import net.minecraft.client.renderer.entity.CreeperRenderer;
import net.minecraft.client.renderer.entity.HuskRenderer;
import net.minecraft.client.renderer.entity.SkeletonRenderer;
import net.minecraft.client.renderer.entity.SpiderRenderer;
import net.minecraft.client.renderer.entity.ZombieRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.ledok.mobs_ld.client.mob.BossPartRenderer;
import net.ledok.mobs_ld.client.mob.CinderBatRenderer;
import net.ledok.mobs_ld.client.mob.EmberPyromancerRenderer;
import net.ledok.mobs_ld.client.mob.AshenGuardianRenderer;
import net.ledok.mobs_ld.client.mob.DragonArmorNodeRenderer;
import net.ledok.mobs_ld.client.mob.WorldBreakerShrineRenderer;
import net.ledok.mobs_ld.client.mob.LdMobClientHooks;
import net.ledok.mobs_ld.client.mob.LdMobRenderer;
import net.ledok.mobs_ld.client.renderer.AttackPreviewRenderer;
import net.ledok.mobs_ld.client.renderer.AttackZoneVisualRenderer;
import net.ledok.mobs_ld.client.renderer.BladeTrailRenderer;
import net.ledok.mobs_ld.client.renderer.SandstoneSpikesRenderer;
import net.ledok.mobs_ld.client.vfx.KrampusBlockVfxRenderer;
import net.ledok.mobs_ld.client.vfx.SpellVfxManager;
import net.ledok.mobs_ld.client.vfx.SpellVfxRenderer;
import net.ledok.mobs_ld.mob.MobClientHooks;
import net.ledok.mobs_ld.mob.MobDeclaration;
import net.ledok.mobs_ld.mob.MobDeclarations;
import net.ledok.mobs_ld.network.RaidHudAlertPayload;
import net.ledok.mobs_ld.network.RaidHudStatePayload;
import net.ledok.mobs_ld.network.SpellVfxCancelPayload;
import net.ledok.mobs_ld.network.SpellVfxPayload;
import net.ledok.mobs_ld.registry.ModEntities;

import java.nio.file.Path;

public class MobsLdModClient implements ClientModInitializer {
    /** {@code /mobs_ldc bake <mob>}: write the mob's hit tracks (see {@link HitTrackBaker}). */
    private static int bake(FabricClientCommandSource source, String mob) {
        ResourceLocation id = mob.contains(":") ? ResourceLocation.parse(mob) : ResourceLocation.fromNamespaceAndPath("mobs_ld", mob);
        EntityType<LdMob> type = MobDeclarations.types().get(id);
        if (type == null) {
            source.sendError(Component.literal("Unknown data-driven mob " + id));
            return 0;
        }
        try {
            Path out = HitTrackBaker.bake(Minecraft.getInstance(), type, id);
            source.sendFeedback(Component.literal("Baked hit tracks for " + id + " -> " + out));
            return 1;
        } catch (Exception e) {
            source.sendError(Component.literal("Bake failed: " + e));
            return 0;
        }
    }

    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(ModEntities.ATTACK_ZONE_VISUAL, AttackZoneVisualRenderer::new);
        EntityRendererRegistry.register(ModEntities.BOSS_PART, BossPartRenderer::new);
        EntityRendererRegistry.register(ModEntities.DRAGON_ARMOR_NODE, DragonArmorNodeRenderer::new);
        EntityRendererRegistry.register(ModEntities.WORLD_BREAKER_SHRINE, WorldBreakerShrineRenderer::new);
        EntityRendererRegistry.register(ModEntities.CINDER_BAT, CinderBatRenderer::new);
        EntityRendererRegistry.register(ModEntities.EMBER_PYROMANCER, EmberPyromancerRenderer::new);
        EntityRendererRegistry.register(ModEntities.ASHEN_GUARDIAN, AshenGuardianRenderer::new);
        EntityRendererRegistry.register(ModEntities.DUNGEON_SKELETON, SkeletonRenderer::new);
        EntityRendererRegistry.register(ModEntities.DUNGEON_BOGGED, BoggedRenderer::new);
        EntityRendererRegistry.register(ModEntities.DUNGEON_ZOMBIE, ZombieRenderer::new);
        EntityRendererRegistry.register(ModEntities.DUNGEON_HUSK, HuskRenderer::new);
        EntityRendererRegistry.register(ModEntities.DUNGEON_CREEPER, CreeperRenderer::new);
        EntityRendererRegistry.register(ModEntities.DUNGEON_SPIDER, SpiderRenderer::new);
        AttackPreviewRenderer.register();
        BladeTrailRenderer.register();
        SandstoneSpikesRenderer.register();
        MobClientHooks.install(new LdMobClientHooks());
        for (MobDeclaration declaration : MobDeclarations.all()) {
            EntityRendererRegistry.register(MobDeclarations.types().get(declaration.id()),
                    context -> new LdMobRenderer(context, declaration));
        }

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
                ClientCommandManager.literal("mobs_ldc")
                        .then(ClientCommandManager.literal("bake")
                                .then(ClientCommandManager.argument("mob", StringArgumentType.word())
                                        .executes(ctx -> bake(ctx.getSource(), StringArgumentType.getString(ctx, "mob")))))));

        ClientPlayNetworking.registerGlobalReceiver(SpellVfxPayload.TYPE,
                (payload, context) -> context.client().execute(() -> SpellVfxManager.spawn(payload)));
        ClientPlayNetworking.registerGlobalReceiver(SpellVfxCancelPayload.TYPE,
                (payload, context) -> context.client().execute(() -> SpellVfxManager.cancel(payload.id())));
        ClientPlayNetworking.registerGlobalReceiver(RaidHudStatePayload.TYPE,
                (payload, context) -> context.client().execute(() -> RaidHudOverlay.onState(payload)));
        ClientPlayNetworking.registerGlobalReceiver(RaidHudAlertPayload.TYPE,
                (payload, context) -> context.client().execute(() -> RaidHudOverlay.onAlert(payload)));
        HudRenderCallback.EVENT.register(RaidHudOverlay::render);
        WorldRenderEvents.AFTER_ENTITIES.register(KrampusBlockVfxRenderer::renderAllBlocks);
        WorldRenderEvents.AFTER_TRANSLUCENT.register(SpellVfxRenderer::render);
        WorldRenderEvents.AFTER_TRANSLUCENT.register(WorldBreakerAtmosphere::render);

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            ScreenShake.tick();
            SpellVfxManager.tick(client);
            WorldBreakerAtmosphere.tick(client);
            RaidHudOverlay.tick(client);
        });
        // A shake, storm fog, or spell mid-decay must not carry across a disconnect into the next world.
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            ScreenShake.reset();
            SpellVfxManager.reset();
            WorldBreakerAtmosphere.reset();
            RaidHudOverlay.reset();
        });
    }
}

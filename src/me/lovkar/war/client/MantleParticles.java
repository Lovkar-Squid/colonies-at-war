package me.lovkar.war.client;

import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.MantleWagon;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

/**
 * Draws the Mantle wagon's three particles: the only client code of the mod that is not a module window. It is registered
 * from the client side alone ({@code value = Dist.CLIENT}): NeoForge never loads this class on a dedicated server, and no
 * class the server loads names it.
 *
 * <p>Each is one of the mod's pixel sprites ({@code textures/particle/}), drawn at full brightness, slow and fading:</p>
 * <ul>
 * <li>{@code mantle_mote}: a soft mint dust mote that drifts up and round the hood and twinkles (its four frames);</li>
 * <li>{@code mantle_glyph}: a tiny code glyph (one of six) that rises from a screen and fades;</li>
 * <li>{@code mantle_signal}: a thin ring that rises slowly above the hood and widens as it fades (its six frames).</li>
 * </ul>
 * <p>The server sends where and how fast ({@link MantleWagon}); everything else is here.</p>
 */
@EventBusSubscriber(modid = Warfare.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class MantleParticles {
    private MantleParticles() {
    }

    static {
        // seen by the rig: a dedicated server must never get here
        System.setProperty(MantleWagon.CLIENT_MARK, "loaded");
    }

    @SubscribeEvent
    public static void register(final RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(Warfare.MANTLE_MOTE.get(), sprites -> (type, level, x, y, z, dx, dy, dz) -> new Glow(level, x, y, z, dx, dy, dz, sprites, MantleWagon.MOTE));
        event.registerSpriteSet(Warfare.MANTLE_GLYPH.get(), sprites -> (type, level, x, y, z, dx, dy, dz) -> new Glow(level, x, y, z, dx, dy, dz, sprites, MantleWagon.GLYPH));
        event.registerSpriteSet(Warfare.MANTLE_SIGNAL.get(), sprites -> (type, level, x, y, z, dx, dy, dz) -> new Glow(level, x, y, z, dx, dy, dz, sprites, MantleWagon.SIGNAL));
    }

    /** One glowing sprite: no gravity, no collisions, full bright, fading in fast and out slowly. */
    static final class Glow extends TextureSheetParticle {
        private final SpriteSet sprites;
        private final int kind;
        private final int twinkle;
        private final float size;

        Glow(final ClientLevel level, final double x, final double y, final double z, final double dx, final double dy, final double dz,
             final SpriteSet sprites, final int kind) {
            super(level, x, y, z);
            this.sprites = sprites;
            this.kind = kind;
            this.xd = dx;
            this.yd = dy;
            this.zd = dz;
            this.gravity = 0f;
            this.friction = 0.985f;
            this.hasPhysics = false;
            this.twinkle = random.nextInt(4);
            switch (kind) {
                case MantleWagon.MOTE -> {
                    lifetime = 60 + random.nextInt(16);
                    size = 0.07f + random.nextFloat() * 0.03f;
                    setSprite(sprites.get(twinkle, 3));
                }
                case MantleWagon.GLYPH -> {
                    lifetime = 36 + random.nextInt(10);
                    size = 0.085f;
                    pickSprite(sprites);
                }
                default -> {
                    lifetime = 56;
                    size = 0.22f;
                    setSpriteFromAge(sprites);
                }
            }
            this.quadSize = size;
            this.alpha = 0f;
        }

        @Override
        public void tick() {
            super.tick();
            if (removed) {
                return;
            }
            final float v = age / (float) lifetime;
            float a = Math.min(1f, Math.min(v * 6f, (1f - v) * 2.2f));
            switch (kind) {
                case MantleWagon.MOTE -> {
                    // a slow swirl and a twinkle: the four frames in turn, and the light breathing
                    xd += Mth.sin(age * 0.15f + twinkle) * 0.0006f;
                    zd += Mth.cos(age * 0.15f + twinkle) * 0.0006f;
                    setSprite(sprites.get((age / 5 + twinkle) % 4, 3));
                    a *= 0.65f + 0.35f * Mth.sin(age * 0.7f + twinkle);
                }
                case MantleWagon.GLYPH -> a *= 0.9f;
                default -> {
                    // the ring grows as it rises and fades
                    setSpriteFromAge(sprites);
                    quadSize = size * (1f + 2.6f * v);
                    a = Math.min(1f, v * 8f) * (float) Math.pow(1f - v, 0.9);
                }
            }
            alpha = Mth.clamp(a, 0f, 1f);
        }

        @Override
        public ParticleRenderType getRenderType() {
            return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
        }

        @Override
        protected int getLightColor(final float partialTick) {
            return 0xF000F0;
        }
    }
}

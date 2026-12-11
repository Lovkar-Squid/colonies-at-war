package me.lovkar.war.particle;

import net.minecraft.core.particles.SimpleParticleType;

/**
 * One of the Mantle wagon's three particle types ({@code mantle_mote}, {@code mantle_glyph}, {@code mantle_signal}): a plain
 * particle with no options, like the vanilla ones, registered on both sides so the server can send it by its id. Drawn on
 * the client only, by {@code me.lovkar.war.client.MantleParticles}, the one piece of client code that is not a module window
 * (it is registered from the client side alone, so a dedicated server never loads it).
 *
 * <p>Its own class only because the vanilla constructor is not public.</p>
 */
public class MantleParticleType extends SimpleParticleType {
    public MantleParticleType() {
        super(false);
    }
}

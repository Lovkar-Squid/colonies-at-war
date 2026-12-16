package me.lovkar.savegate;

import me.lovkar.war.colony.ConvoyModule;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;

/** Headless test: a convoy manifest with lines over 99 saves without throwing and loads back whole. */
@Mod("savegate")
public class SaveGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("savegate");
    private int tick;
    private int checks;
    private int fails;

    public SaveGate(final IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[savegate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
    }

    private void onTick(final ServerTickEvent.Post e) {
        if (++tick != 40) {
            return;
        }
        final MinecraftServer server = e.getServer();
        try {
            run(server.registryAccess());
        } catch (final Throwable t) {
            fails++;
            LOGGER.error("[savegate] the probe broke", t);
        }
        LOGGER.info("[savegate] {} checks, {} failed", checks, fails);
        LOGGER.info("[savegate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
        server.halt(false);
    }

    private static int count(final ConvoyModule m, final net.minecraft.world.item.Item item) {
        int n = 0;
        for (final ItemStack s : m.manifest()) {
            if (s.is(item)) {
                n += s.getCount();
            }
        }
        return n;
    }

    private void run(final HolderLookup.Provider provider) throws Exception {
        final ConvoyModule out = new ConvoyModule();
        out.manifest().add(new ItemStack(Items.COBBLESTONE, 256));
        out.manifest().add(new ItemStack(Items.BREAD, 100));
        out.manifest().add(new ItemStack(Items.DIAMOND_SWORD, 3));
        out.manifest().add(new ItemStack(Items.ENDER_PEARL, 40));
        out.manifest().add(new ItemStack(Items.OAK_LOG, 64));

        final CompoundTag tag = new CompoundTag();
        boolean saved = true;
        try {
            out.serializeNBT(provider, tag);
        } catch (final Throwable t) {
            saved = false;
            LOGGER.error("[savegate] save threw", t);
        }
        check("a manifest with a line of 256 saves", saved, tag.getList("convoyManifest", 10).size() + " entries");

        // the colony writes its file the same way: through NbtIo, which is where the old 256 went wrong
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.write(tag, new DataOutputStream(bytes));
        final CompoundTag back = NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), NbtAccounter.unlimitedHeap());

        final ConvoyModule in = new ConvoyModule();
        in.deserializeNBT(provider, back);
        check("cobblestone 256 comes back whole", count(in, Items.COBBLESTONE) == 256, count(in, Items.COBBLESTONE));
        check("bread 100 comes back whole", count(in, Items.BREAD) == 100, count(in, Items.BREAD));
        check("3 swords come back", count(in, Items.DIAMOND_SWORD) == 3, count(in, Items.DIAMOND_SWORD));
        check("40 ender pearls come back", count(in, Items.ENDER_PEARL) == 40, count(in, Items.ENDER_PEARL));
        check("64 logs come back", count(in, Items.OAK_LOG) == 64, count(in, Items.OAK_LOG));
        check("one line per item after loading", in.manifest().size() == 5, in.manifest().size() + " lines");

        // a second save of what was loaded gives the same entries (no growth on every save)
        final CompoundTag again = new CompoundTag();
        in.serializeNBT(provider, again);
        check("saving again gives the same entries", again.getList("convoyManifest", 10).size() == tag.getList("convoyManifest", 10).size(),
                again.getList("convoyManifest", 10).size() + " vs " + tag.getList("convoyManifest", 10).size());
    }
}

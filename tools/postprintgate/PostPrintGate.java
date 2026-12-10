package me.lovkar.postprintgate;

import com.ldtteam.structurize.blueprints.v1.Blueprint;
import com.ldtteam.structurize.blueprints.v1.BlueprintUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Rig gate for the Caravan Post's five blueprints (0.4.0, C2).
 *
 * <p>Reads {@code caravanpost1..5.blueprint} out of the mod jar the way Structurize does
 * ({@code NbtIo.readCompressed} then {@code BlueprintUtil.readBlueprintFromNBT}) and checks, per level:
 * they parse; the sizes are equal and at most 25 x 24 x 25; every palette entry is a registered block,
 * except the post's hut block, which C3 registers (the gate logs whether it resolved); exactly one hut
 * block, at the same offset on every level and at the blueprint's primary offset; and the rack count
 * matches {@code RACKS} in tools/caravanpost.py.</p>
 */
@Mod("postprintgate")
public final class PostPrintGate {
    private static final Logger LOGGER = LoggerFactory.getLogger("postprintgate");
    private static final String HUT = "colonies_at_war:blockhutcaravanpost";
    private static final String RACK = "minecolonies:blockminecoloniesrack";
    private static final String PATH = "blueprints/colonies_at_war/colonies_at_war/caravanpost/caravanpost%d.blueprint";
    /** RACKS in tools/caravanpost.py, level 1 to 5. */
    private static final int[] RACKS = {2, 3, 4, 6, 8};
    private static final int[] MAX = {25, 24, 25};
    private static final int RUN_AT = 40;

    private int tick;
    private int fails;
    private int checks;
    private boolean finished;

    public PostPrintGate(final IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(this::onTick);
    }

    private void check(final String what, final boolean ok, final Object detail) {
        checks++;
        if (!ok) {
            fails++;
        }
        LOGGER.info("[postprintgate] CHECK {}: {} {}", what, ok ? "OK" : "FAIL", detail);
    }

    private void onTick(final ServerTickEvent.Post e) {
        if (finished) {
            return;
        }
        tick++;
        if (tick != RUN_AT) {
            return;
        }
        final MinecraftServer server = e.getServer();
        try {
            run(server);
        } catch (final Throwable t) {
            LOGGER.error("[postprintgate] the probe broke", t);
            check("probe runs", false, t.toString());
        }
        finished = true;
        LOGGER.info("[postprintgate] RESULT {}", fails == 0 && checks > 0 ? "PASS" : "FAIL");
        server.halt(false);
    }

    private static CompoundTag read(final int level) throws Exception {
        final Path file = ModList.get().getModFileById("colonies_at_war").getFile().findResource(PATH.formatted(level).split("/"));
        try (InputStream in = Files.newInputStream(file)) {
            return NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
        }
    }

    private void run(final MinecraftServer server) throws Exception {
        final List<int[]> sizes = new ArrayList<>();
        final List<BlockPos> huts = new ArrayList<>();
        for (int level = 1; level <= 5; level++) {
            final String tag = "caravanpost" + level;
            final CompoundTag root;
            final Blueprint bp;
            try {
                root = read(level);
                bp = BlueprintUtil.readBlueprintFromNBT(root, server.registryAccess());
            } catch (final Exception ex) {
                check(tag + " parses", false, ex.toString());
                continue;
            }
            check(tag + " parses", bp != null && bp.getSizeX() > 0, bp == null ? "null" : bp.getSizeX() + "x" + bp.getSizeY() + "x" + bp.getSizeZ());
            if (bp == null) {
                continue;
            }
            final int[] size = {bp.getSizeX(), bp.getSizeY(), bp.getSizeZ()};
            sizes.add(size);
            check(tag + " fits 25x24x25", size[0] <= MAX[0] && size[1] <= MAX[1] && size[2] <= MAX[2],
                    size[0] + "x" + size[1] + "x" + size[2]);

            // palette: raw names out of the file, so a block the game does not know cannot hide as air
            final ListTag palette = root.getList("palette", Tag.TAG_COMPOUND);
            final List<String> names = new ArrayList<>();
            final List<String> unknown = new ArrayList<>();
            boolean hutResolved = false;
            for (int i = 0; i < palette.size(); i++) {
                final String name = palette.getCompound(i).getString("Name");
                names.add(name);
                final boolean known = BuiltInRegistries.BLOCK.containsKey(ResourceLocation.parse(name));
                if (name.equals(HUT)) {
                    hutResolved = known;
                } else if (!known) {
                    unknown.add(name);
                }
            }
            check(tag + " palette resolves (" + palette.size() + " entries)", unknown.isEmpty(),
                    unknown.isEmpty() ? "hut block " + (hutResolved ? "registered" : "not registered yet (C3), tolerated") : unknown);

            // the hut block and the racks, counted from the block data
            final short[][][] structure = bp.getStructure();   // [y][z][x] -> palette index
            int hutCount = 0;
            int racks = 0;
            BlockPos hut = null;
            for (int y = 0; y < structure.length; y++) {
                for (int z = 0; z < structure[y].length; z++) {
                    for (int x = 0; x < structure[y][z].length; x++) {
                        final String name = names.get(structure[y][z][x] & 0xFFFF);
                        if (name.equals(HUT)) {
                            hutCount++;
                            hut = new BlockPos(x, y, z);
                        } else if (name.equals(RACK)) {
                            racks++;
                        }
                    }
                }
            }
            check(tag + " has exactly one hut block", hutCount == 1, hutCount + " at " + hut);
            huts.add(hut);
            check(tag + " primary offset is the hut", hut != null && hut.equals(bp.getPrimaryBlockOffset()),
                    hut + " vs " + bp.getPrimaryBlockOffset());
            check(tag + " racks match RACKS", racks == RACKS[level - 1], racks + " vs " + RACKS[level - 1]);
        }
        boolean same = sizes.size() == 5;
        for (final int[] s : sizes) {
            same &= s[0] == sizes.get(0)[0] && s[1] == sizes.get(0)[1] && s[2] == sizes.get(0)[2];
        }
        check("all five sizes are equal", same, sizes.stream().map(s -> s[0] + "x" + s[1] + "x" + s[2]).toList());
        boolean sameHut = huts.size() == 5;
        for (final BlockPos h : huts) {
            sameHut &= h != null && h.equals(huts.get(0));
        }
        check("the hut block is at the same offset on every level", sameHut, huts);
    }
}

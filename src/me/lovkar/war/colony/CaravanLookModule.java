package me.lovkar.war.colony;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModule;
import com.minecolonies.api.colony.buildings.modules.IPersistentModule;
import com.minecolonies.api.colony.buildings.modules.ITickingModule;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.Terms;
import me.lovkar.war.supporters.WagonStyles;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.jetbrains.annotations.NotNull;

import java.util.UUID;

/**
 * The Caravan Post's Wagon tab: which look the post's wagons wear ({@link WagonStyles}): Merchant for everyone, Country or
 * Painted for a colony whose owner supports Lovkar's mods. Cosmetic only.
 *
 * <p>The choice is saved per post under its own key, {@value #TAG}, and read with a default (Merchant), so worlds from 0.4.0
 * and 0.3.0 load. The tier that counts is the colony owner's, checked on the server when the choice is made
 * ({@link #choose}) and again every time a wagon is made ({@link #styleOf}): when the owner's tier no longer unlocks the
 * chosen look the wagon is a Merchant wagon and the choice stays, so it comes back with the tier.</p>
 */
public class CaravanLookModule extends AbstractBuildingModule implements IPersistentModule, ITickingModule {

    /** The save key: the chosen style's number. New in 0.4.1; missing means Merchant. */
    static final String TAG = "caravanWagonStyle";

    private int style = WagonStyles.MERCHANT;

    /** The post's Wagon module, or null. */
    public static CaravanLookModule of(final IBuilding post) {
        if (post == null) {
            return null;
        }
        try {
            return post.getFirstModuleOccurance(CaravanLookModule.class);
        } catch (final Throwable t) {
            return null;
        }
    }

    /** The colony's owner, or null. */
    public static UUID ownerOf(final IColony colony) {
        try {
            return colony == null || colony.getPermissions() == null ? null : colony.getPermissions().getOwner();
        } catch (final Throwable t) {
            return null;
        }
    }

    /** The style saved for this post, whether or not the owner's tier unlocks it now. */
    public int chosen() {
        return style;
    }

    /** The style a wagon of this post wears now: the saved choice when the owner's tier unlocks it, else Merchant. */
    public static int styleOf(final IBuilding post) {
        final CaravanLookModule module = of(post);
        if (module == null || post.getColony() == null) {
            return WagonStyles.MERCHANT;
        }
        return WagonStyles.effective(ownerOf(post.getColony()), module.style);
    }

    /**
     * Choose this style for the post's wagons. Null when done, else the reason (a lang key and its arguments, see
     * {@link Terms#reason}): there is no such style, or the colony owner's tier does not unlock it. Who may ask has been
     * checked by the caller.
     */
    public static String choose(final IBuilding post, final int style) {
        final CaravanLookModule module = of(post);
        if (module == null || post.getColony() == null || post.getBuildingLevel() <= 0) {
            return Terms.reason("com.colonies_at_war.caravan.no.post");
        }
        final WagonStyles.Style row = WagonStyles.of(style);
        if (row == null) {
            return Terms.reason("com.colonies_at_war.wagon.no.style", style);
        }
        if (!WagonStyles.unlocked(ownerOf(post.getColony()), style)) {
            return WarConfig.supporterLooks()
                    ? Terms.reason("com.colonies_at_war.wagon.no.tier", WagonStyles.title(row), WagonStyles.tierName(row.rank()))
                    : Terms.reason("com.colonies_at_war.wagon.no.off");
        }
        if (module.style != style) {
            module.style = style;
            module.markDirty();
            post.markDirty();
            Warfare.LOGGER.info("[caravan] the Caravan Post at {} of {} now has {} wagons", post.getPosition().toShortString(),
                    post.getColony().getName(), row.key());
        }
        return null;
    }

    // ------------------------------------------------------------------ the window kept current

    /** What the window was last told about the owner's looks (-1: nothing yet); not saved. */
    private int seen = -1;

    /**
     * The supporter list is fetched in the background and may change while nothing else touches the post: when the owner's
     * rank or the looks switch changes, the window is told again, so a new supporter sees the looks unlocked at once.
     */
    @Override
    public void onColonyTick(final @NotNull IColony colony) {
        final int now = (WarConfig.supporterLooks() ? 1 : 0) | (WagonStyles.rankOf(ownerOf(colony)) << 1);
        if (now != seen) {
            final boolean first = seen < 0;
            seen = now;
            if (!first && building != null) {
                markDirty();
                building.markDirty();
            }
        }
    }

    // ------------------------------------------------------------------ saved

    @Override
    public void serializeNBT(final HolderLookup.@NotNull Provider provider, final @NotNull CompoundTag tag) {
        tag.putInt(TAG, style);
    }

    @Override
    public void deserializeNBT(final HolderLookup.@NotNull Provider provider, final @NotNull CompoundTag tag) {
        // a post from before 0.4.1 has no choice: Merchant. An unknown number (a later style, a hand-edited file) is kept
        // as it is and shows as Merchant until the table knows it.
        style = tag.contains(TAG) ? tag.getInt(TAG) : WagonStyles.MERCHANT;
    }

    // ------------------------------------------------------------------ what the window is told

    @Override
    public void serializeToView(final @NotNull RegistryFriendlyByteBuf buf) {
        final IColony colony = building == null ? null : building.getColony();
        if (colony == null || !(building instanceof BuildingCaravanPost post)) {
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeBoolean(false);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            return;
        }
        final UUID owner = ownerOf(colony);
        buf.writeVarInt(post.getBuildingLevel());
        buf.writeVarInt(style);
        buf.writeVarInt(WagonStyles.effective(owner, style));
        buf.writeBoolean(WarConfig.supporterLooks());
        // only whether the owner is a supporter at all (which the unlocked looks below show anyway), never which tier:
        // the window needs no more, and nothing more about the supporter list leaves the server
        buf.writeVarInt(Math.min(1, WagonStyles.rankOf(owner)));
        buf.writeVarInt(WagonStyles.TABLE.size());
        for (final WagonStyles.Style row : WagonStyles.TABLE) {
            buf.writeVarInt(row.id());
            buf.writeUtf(row.key());
            buf.writeVarInt(row.rank());
            buf.writeBoolean(WagonStyles.unlocked(owner, row.id()));
        }
    }
}

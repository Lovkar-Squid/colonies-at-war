package me.lovkar.war.colony;

import me.lovkar.war.Count;
import com.google.common.reflect.TypeToken;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.buildings.modules.AbstractBuildingModule;
import com.minecolonies.api.colony.buildings.modules.IAltersRequiredItems;
import com.minecolonies.api.colony.buildings.modules.IPersistentModule;
import com.minecolonies.api.colony.buildings.modules.ITickingModule;
import com.minecolonies.api.colony.requestsystem.request.IRequest;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.Stack;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.api.util.InventoryUtils;
import com.minecolonies.api.util.ItemStackUtils;
import com.minecolonies.api.util.WorldUtil;
import me.lovkar.war.WarConfig;
import me.lovkar.war.Warfare;
import me.lovkar.war.campaign.Campaigns;
import me.lovkar.war.campaign.Caravans;
import me.lovkar.war.campaign.Market;
import me.lovkar.war.campaign.Plunder;
import me.lovkar.war.campaign.Terms;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;
import org.apache.logging.log4j.util.TriConsumer;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The Caravan Post's bay: what each neighbour is to be sent, and how much of it is here.
 *
 * <p>The War Room's convoy manifest, grown a column: every line says where it goes. The goods are
 * gathered the way every MineColonies hut gathers - the post asks the request system for what it is
 * short of, a courier walks it over from the warehouse, and it sits in the post's racks until a
 * caravan takes it. A player may carry it over himself just as well; the bay counts, it does not
 * care who brought it. One kind of item wanted by two lines is shared between them in the order
 * the lines were made, so the first neighbour on the list is the first to be ready.</p>
 *
 * <p>A destination's lines may never ask for more than one caravan carries
 * ({@link BuildingCaravanPost#stacks}): a load that does not fit is refused, with the cap and the
 * room left in the reason, rather than left to wait for a second trip nobody asked for.</p>
 *
 * <p>Gifts are the lines a player makes ({@code send}). The {@link Market} makes the others - a
 * trade's half, an ask or a builder's help someone took on - and those are nobody's to unload: they
 * are gathered the same way, and once one is complete it is packed or sent by itself, so an ally who
 * accepted and logged off still delivers. Each of them fits one caravan on its own and does not
 * count against the gift caps.</p>
 */
public class CaravanBayModule extends AbstractBuildingModule implements IPersistentModule, ITickingModule, IAltersRequiredItems {

    private static final String TAG_LINES = "caravanBay";
    /** The most colonies the window is told about: the nearest. */
    public static final int MOST_PLACES = 64;
    /** Colony ticks between two refreshes of the window, when nothing else changed. */
    private static final int REFRESH = 4;

    /** One line of the manifest: a kind, how many, and where it goes. */
    public static final class Line {
        public final int to;
        /** The kind, always a count of one; the count is {@link #count}. */
        public final ItemStack kind;
        public int count;
        /** {@code send} for a gift; {@code trade}, {@code ask} or {@code help} for a line the Market keeps. */
        public final String purpose;
        public final long ref;

        public Line(final int to, final ItemStack kind, final int count, final String purpose, final long ref) {
            this.to = to;
            this.kind = kind.copyWithCount(1);
            this.count = count;
            this.purpose = purpose == null ? Caravans.SEND : purpose;
            this.ref = ref;
        }

        boolean sameAs(final int to, final ItemStack kind, final String purpose, final long ref) {
            return this.to == to && this.ref == ref && this.purpose.equals(purpose == null ? Caravans.SEND : purpose)
                    && ItemStackUtils.compareItemStacksIgnoreStackSize(this.kind, kind, false, true);
        }
    }

    /** In the order they were made: the order a shared kind is handed out in. */
    private final List<Line> lines = new ArrayList<>();
    private int sinceRefresh = 0;

    /** How many stacks a count of this item is: a line of 100 bread is two. */
    public static int stacksOf(final ItemStack kind, final int count) {
        final int max = Math.max(1, kind.getMaxStackSize());
        return (Math.max(0, count) + max - 1) / max;
    }

    /** A caravan's escort in words, for the window and the commands: "no escort", "one guard", "3 guards". */
    public static Component escortWords(final int guards) {
        return guards <= 0 ? Component.translatable("com.colonies_at_war.caravan.escort.none")
                : guards == 1 ? Component.translatable("com.colonies_at_war.caravan.escort.one")
                : Count.of(Count.Noun.GUARD, guards);
    }

    public List<Line> lines() {
        return new ArrayList<>(lines);
    }

    /** Whether this line is a gift: one a player put on and may take off. */
    public static boolean gift(final Line line) {
        return Caravans.SEND.equals(line.purpose);
    }

    public List<Line> linesFor(final int to) {
        final List<Line> out = new ArrayList<>();
        for (final Line line : lines) {
            if (line.to == to) {
                out.add(line);
            }
        }
        return out;
    }

    private static boolean sameKind(final ItemStack a, final ItemStack b) {
        return ItemStackUtils.compareItemStacksIgnoreStackSize(a, b, false, true);
    }

    /** How many of this kind are in the post's racks, counting up to {@code atMost}. */
    private int inPost(final ItemStack kind, final int atMost) {
        if (building == null || atMost <= 0) {
            return 0;
        }
        try {
            return InventoryUtils.hasBuildingEnoughElseCount(building, new ItemStorage(kind, true), atMost);
        } catch (final Throwable t) {
            return 0;
        }
    }

    /** Every line's count of this kind, added up. */
    private int wantedOf(final ItemStack kind) {
        int sum = 0;
        for (final Line line : lines) {
            if (sameKind(line.kind, kind)) {
                sum += line.count;
            }
        }
        return sum;
    }

    /**
     * How much of a line has reached the post. The post's goods of one kind are handed to that
     * kind's lines in the order they were made.
     */
    public int loaded(final Line line) {
        int have = inPost(line.kind, wantedOf(line.kind));
        for (final Line one : lines) {
            if (!sameKind(one.kind, line.kind)) {
                continue;
            }
            final int share = Math.min(have, one.count);
            if (one == line) {
                return share;
            }
            have -= share;
        }
        return 0;
    }

    /** The gift lines for {@code to}, in stacks: what Send takes and what the caps count. */
    public int wantedStacks(final int to) {
        int stacks = 0;
        for (final Line line : lines) {
            if (line.to == to && gift(line)) {
                stacks += stacksOf(line.kind, line.count);
            }
        }
        return stacks;
    }

    /** The gift lines for {@code to}, in items: how big a load the manifest asks for. */
    public int wantedItems(final int to) {
        int items = 0;
        for (final Line line : lines) {
            if (line.to == to && gift(line)) {
                items += line.count;
            }
        }
        return items;
    }

    /** The gift lines for {@code to}, in items: how much of the manifest has reached the post. */
    public int loadedItems(final int to) {
        int items = 0;
        for (final Line line : lines) {
            if (line.to == to && gift(line)) {
                items += loaded(line);
            }
        }
        return items;
    }

    /** How many of a kind are on the manifest for {@code to} as gifts, all its lines added up. */
    public int countFor(final int to, final ItemStack kind) {
        int items = 0;
        for (final Line line : lines) {
            if (line.to == to && gift(line) && sameKind(line.kind, kind)) {
                items += line.count;
            }
        }
        return items;
    }

    public int loadedStacks(final int to) {
        int stacks = 0;
        for (final Line line : lines) {
            if (line.to == to && gift(line)) {
                stacks += stacksOf(line.kind, loaded(line));
            }
        }
        return stacks;
    }

    private int wantedStacksAll() {
        int stacks = 0;
        for (final Line line : lines) {
            if (gift(line)) {
                stacks += stacksOf(line.kind, line.count);
            }
        }
        return stacks;
    }

    /**
     * {@code count} more of a kind for colony {@code to}. Null when it is on the manifest, else the
     * reason it is not: the destination, the item, the count, or a load past what one caravan carries.
     */
    public String add(final int to, final ItemStack kind, final int count, final String purpose, final long ref) {
        final IColony mine = building == null ? null : building.getColony();
        if (mine == null || !(mine.getWorld() instanceof ServerLevel level)) {
            return Terms.reason("com.colonies_at_war.caravan.stand_in_colony");
        }
        final String no = Caravans.cannotReach(level, mine, to);
        if (no != null) {
            return no;
        }
        if (kind == null || kind.isEmpty()) {
            return Terms.reason("com.colonies_at_war.caravan.no.item");
        }
        if (count <= 0) {
            return Terms.reason("com.colonies_at_war.caravan.no.count");
        }
        final int cap = BuildingCaravanPost.stacks(building);
        if (cap <= 0) {
            return Terms.reason("com.colonies_at_war.caravan.no.post");
        }
        Line line = null;
        for (final Line one : lines) {
            if (one.sameAs(to, kind, purpose, ref)) {
                line = one;
                break;
            }
        }
        final int before = line == null ? 0 : stacksOf(line.kind, line.count);
        final int after = stacksOf(kind, (line == null ? 0 : line.count) + count);
        final int forThem = wantedStacks(to) - before + after;
        if (forThem > cap) {
            return Terms.reason("com.colonies_at_war.caravan.no.too_much", cap, Math.max(0, cap - wantedStacks(to)));
        }
        if (wantedStacksAll() - before + after > cap * 3) {
            return Terms.reason("com.colonies_at_war.caravan.no.bay_full", cap * 3);
        }
        if (line == null) {
            lines.add(new Line(to, kind, count, purpose, ref));
        } else {
            line.count += count;
        }
        markDirty();
        return null;
    }

    /**
     * A line the {@link Market} keeps: a trade's half, an ask or a builder's help, for colony
     * {@code to}. It has to fit one caravan by itself; it is not held to the gift caps, and the
     * Market has already said who may deal with whom. Null when it is on the manifest.
     */
    public String addMarket(final int to, final ItemStack kind, final int count, final String purpose, final long ref) {
        if (kind == null || kind.isEmpty()) {
            return Terms.reason("com.colonies_at_war.caravan.no.item");
        }
        if (count <= 0) {
            return Terms.reason("com.colonies_at_war.caravan.no.count");
        }
        final int cap = BuildingCaravanPost.stacks(building);
        if (cap <= 0) {
            return Terms.reason("com.colonies_at_war.caravan.no.post");
        }
        if (stacksOf(kind, count) > cap) {
            return Terms.reason("com.colonies_at_war.market.no.too_big", count + " " + kind.getHoverName().getString(), cap);
        }
        drop(purpose, ref);
        lines.add(new Line(to, kind, count, purpose, ref));
        markDirty();
        return null;
    }

    /** The Market's line for this dealing, or null. */
    public Line lineFor(final String purpose, final long ref) {
        for (final Line line : lines) {
            if (line.ref == ref && line.purpose.equals(purpose)) {
                return line;
            }
        }
        return null;
    }

    /** The Market's line for this dealing, torn up. The goods stay where they are. */
    public void drop(final String purpose, final long ref) {
        if (lines.removeIf(line -> line.ref == ref && line.purpose.equals(purpose))) {
            markDirty();
        }
    }

    /**
     * A complete Market line, out of the post whole: exactly its count, as full stacks, and the line
     * gone. All or nothing - if the racks turn out to hold less after all, what was taken goes back
     * and nothing changes.
     */
    public List<ItemStack> takeLine(final Line line) {
        final List<ItemStack> out = new ArrayList<>();
        if (building == null || line == null || !lines.contains(line) || loaded(line) < line.count) {
            return out;
        }
        final List<IItemHandler> handlers = new ArrayList<>();
        try {
            handlers.addAll(InventoryUtils.getItemHandlersFromProvider(building));
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] could not open the post's racks: {}", t.toString());
            return out;
        }
        int taken = 0;
        for (final IItemHandler handler : handlers) {
            for (int slot = 0; slot < handler.getSlots() && taken < line.count; slot++) {
                if (!sameKind(handler.getStackInSlot(slot), line.kind)) {
                    continue;
                }
                final ItemStack got = handler.extractItem(slot, line.count - taken, false);
                if (!got.isEmpty()) {
                    taken += got.getCount();
                    merge(out, got);
                }
            }
        }
        if (taken < line.count) {
            for (final ItemStack stack : out) {
                try {
                    InventoryUtils.addItemStackToProvider(building, stack);
                } catch (final Throwable t) {
                    Warfare.LOGGER.warn("[caravan] could not put {} back into the post: {}", stack, t.toString());
                }
            }
            return new ArrayList<>();
        }
        lines.remove(line);
        markDirty();
        Warfare.LOGGER.info("[caravan] {} x{} taken out of the post whole for {} #{}", line.kind.getHoverName().getString(),
                line.count, line.purpose, line.ref);
        return out;
    }

    /**
     * Take some of a kind off colony {@code to}'s lines, or the whole line when {@code count} is
     * not positive. The goods stay where they are.
     *
     * @return how many came off
     */
    public int unload(final int to, final ItemStack kind, final int count) {
        int off = 0;
        for (final Line line : new ArrayList<>(lines)) {
            if (line.to != to || !sameKind(line.kind, kind) || !Caravans.SEND.equals(line.purpose)) {
                continue;
            }
            final int take = count <= 0 ? line.count : Math.min(line.count, count - off);
            line.count -= take;
            off += take;
            if (line.count <= 0) {
                lines.remove(line);
            }
            if (count > 0 && off >= count) {
                break;
            }
        }
        if (off > 0) {
            markDirty();
        }
        return off;
    }

    /** Every gift line for colony {@code to}, torn up. The goods stay; the couriers stop. */
    public void clear(final int to) {
        if (lines.removeIf(line -> line.to == to && Caravans.SEND.equals(line.purpose))) {
            markDirty();
        }
    }

    /**
     * Out of the post for a caravan to {@code to}: what has arrived of its lines, at most
     * {@code stacks} stacks, the lines in the order they were made. Lines are reduced by what was
     * taken; what has not come stays wanted for the next caravan.
     */
    public List<ItemStack> take(final int to, final int stacks) {
        final List<ItemStack> out = new ArrayList<>();
        if (building == null || stacks <= 0) {
            return out;
        }
        final Map<Line, Integer> share = new LinkedHashMap<>();
        for (final Line line : lines) {
            if (line.to == to && gift(line)) {
                share.put(line, loaded(line));
            }
        }
        final List<IItemHandler> handlers = new ArrayList<>();
        try {
            handlers.addAll(InventoryUtils.getItemHandlersFromProvider(building));
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] could not open the post's racks: {}", t.toString());
            return out;
        }
        lines:
        for (final Map.Entry<Line, Integer> entry : share.entrySet()) {
            final Line line = entry.getKey();
            final int mayTake = Math.min(line.count, entry.getValue());
            int taken = 0;
            for (final IItemHandler handler : handlers) {
                for (int slot = 0; slot < handler.getSlots() && taken < mayTake; slot++) {
                    if (!sameKind(handler.getStackInSlot(slot), line.kind)) {
                        continue;
                    }
                    final int room = roomFor(out, line.kind, stacks);
                    if (room <= 0) {
                        reduce(line, taken);
                        break lines;
                    }
                    final ItemStack got = handler.extractItem(slot, Math.min(mayTake - taken, room), false);
                    if (got.isEmpty()) {
                        continue;
                    }
                    taken += got.getCount();
                    merge(out, got);
                }
            }
            reduce(line, taken);
        }
        markDirty();
        Warfare.LOGGER.info("[caravan] {} stack(s) taken out of the post for colony {}, {} line(s) still wanted for it",
                out.size(), to, linesFor(to).size());
        return out;
    }

    private void reduce(final Line line, final int taken) {
        if (taken <= 0) {
            return;
        }
        line.count -= taken;
        if (line.count <= 0) {
            lines.remove(line);
        }
    }

    /** How many more of this kind fit under a cap of {@code stacks} stacks. */
    private static int roomFor(final List<ItemStack> goods, final ItemStack kind, final int stacks) {
        final int max = Math.max(1, kind.getMaxStackSize());
        int room = Math.max(0, stacks - goods.size()) * max;
        for (final ItemStack stack : goods) {
            if (sameKind(stack, kind)) {
                room += Math.max(0, stack.getMaxStackSize() - stack.getCount());
            }
        }
        return room;
    }

    /** Into the goods, topping up a half-full stack of the same kind first; never past a full stack. */
    private static void merge(final List<ItemStack> goods, final ItemStack got) {
        for (final ItemStack stack : goods) {
            if (got.isEmpty()) {
                return;
            }
            if (sameKind(stack, got) && stack.getCount() < stack.getMaxStackSize()) {
                final int fits = Math.min(got.getCount(), stack.getMaxStackSize() - stack.getCount());
                stack.grow(fits);
                got.shrink(fits);
            }
        }
        if (!got.isEmpty()) {
            goods.add(got);
        }
    }

    // ------------------------------------------------------------------ the couriers

    /**
     * Every colony tick: one request a kind for what is still short over all its lines, withdrawn
     * once it has come or nobody wants it any more.
     */
    @Override
    public void onColonyTick(final @NotNull IColony colony) {
        if (building == null || !WorldUtil.isBlockLoaded(colony.getWorld(), building.getPosition())) {
            return;
        }
        if (++sinceRefresh >= REFRESH) {
            sinceRefresh = 0;
            markDirty();                       // loaded counts, carters and trips move on their own
        }
        try {
            final List<IRequest<? extends Stack>> open = openRequests();
            final List<ItemStack> kinds = new ArrayList<>();
            for (final Line line : lines) {
                if (kinds.stream().noneMatch(k -> sameKind(k, line.kind))) {
                    kinds.add(line.kind);
                }
            }
            for (final ItemStack kind : kinds) {
                final int wanted = wantedOf(kind);
                final int short_ = wanted - inPost(kind, wanted);
                final IRequest<? extends Stack> request = matching(open, kind);
                if (short_ > 0 && request == null) {
                    // MineColonies takes one stack to a request (a count past the stack size is refused with a warning):
                    // one stack now, and the next one when this is brought, until the line is here
                    final int stack = Math.min(short_, Math.max(1, kind.getMaxStackSize()));
                    final Stack ask = new Stack(kind.copyWithCount(stack), false, true, ItemStackUtils.EMPTY, stack, 1);
                    final IToken<?> token = building.createRequest(ask, true);
                    Warfare.LOGGER.info("[caravan] {}'s Caravan Post asks the couriers for {} x{}{}",
                            colony.getName(), kind.getHoverName().getString(), stack, token == null ? " - refused" : "");
                } else if (short_ <= 0 && request != null) {
                    colony.getRequestManager().updateRequestState(request.getId(), RequestState.CANCELLED);
                }
            }
            for (final IRequest<? extends Stack> request : open) {
                if (kinds.stream().noneMatch(k -> sameKind(k, request.getRequest().getStack()))) {
                    colony.getRequestManager().updateRequestState(request.getId(), RequestState.CANCELLED);
                }
            }
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] the bay could not ask for its goods: {}", t.toString());
        }
        try {
            reclaim(colony);
        } catch (final Throwable t) {
            Warfare.LOGGER.debug("[caravan] the bay could not take its goods back from the carters: {}", t.toString());
        }
        if (building instanceof BuildingCaravanPost post && colony.getWorld() instanceof ServerLevel level) {
            try {
                Market.bayTick(level, colony, post, this);
            } catch (final Throwable t) {
                Warfare.LOGGER.warn("[caravan] the bay's trade, ask and help lines could not move on: {}", t.toString());
            }
        }
    }

    /** What a carter who took line goods to eat may keep of them: a meal. */
    public static final int MEAL = 2;

    /**
     * MineColonies feeds a hungry worker from his own work building, a whole rack slot at a time: a carter took a loaded line's
     * bread to eat and the post read "nothing has reached the post yet" (0.4.1, W8). Line goods in the post's carters' pockets
     * go back to the post at once while it is short of them, all but a meal of food; the bay asks the couriers for what was eaten.
     */
    private void reclaim(final IColony colony) {
        if (lines.isEmpty() || building == null) {
            return;
        }
        final List<ItemStack> kinds = new ArrayList<>();
        for (final Line line : lines) {
            if (kinds.stream().noneMatch(k -> sameKind(k, line.kind))) {
                kinds.add(line.kind);
            }
        }
        for (final ICitizenData carter : building.getAllAssignedCitizen()) {
            final com.minecolonies.api.entity.citizen.AbstractEntityCitizen hand = carter.getEntity().orElse(null);
            if (hand == null || !hand.isAlive()) {
                continue;
            }
            final IItemHandler pockets = hand.getInventoryCitizen();
            for (final ItemStack kind : kinds) {
                final int wanted = wantedOf(kind);
                int give = wanted - inPost(kind, wanted);
                if (give <= 0) {
                    continue;
                }
                int held = 0;
                for (int slot = 0; slot < pockets.getSlots(); slot++) {
                    if (sameKind(pockets.getStackInSlot(slot), kind)) {
                        held += pockets.getStackInSlot(slot).getCount();
                    }
                }
                give = Math.min(give, held - (kind.has(net.minecraft.core.component.DataComponents.FOOD) ? MEAL : 0));
                int back = 0;
                for (int slot = pockets.getSlots() - 1; slot >= 0 && back < give; slot--) {
                    if (!sameKind(pockets.getStackInSlot(slot), kind)) {
                        continue;
                    }
                    final ItemStack taken = pockets.extractItem(slot, give - back, false);
                    final ItemStack left = InventoryUtils.addItemStackToProviderWithResult(building, taken);
                    if (!left.isEmpty()) {
                        pockets.insertItem(slot, left, false);
                    }
                    back += taken.getCount() - left.getCount();
                    if (!left.isEmpty()) {
                        break;                                     // the post is full: the rest stays with him
                    }
                }
                if (back > 0) {
                    Warfare.LOGGER.info("[caravan] {}'s carter {} put {} {} back in the post: they are loaded for a caravan",
                            colony.getName(), carter.getName(), back, kind.getHoverName().getString());
                    markDirty();
                }
            }
        }
    }

    private List<IRequest<? extends Stack>> openRequests() {
        final List<IRequest<? extends Stack>> out = new ArrayList<>();
        final Map<TypeToken<?>, Collection<IToken<?>>> byType = building.getOpenRequestsByRequestableType();
        for (final Map.Entry<TypeToken<?>, Collection<IToken<?>>> entry : byType.entrySet()) {
            for (final IToken<?> token : entry.getValue()) {
                final IRequest<?> request = building.getColony().getRequestManager().getRequestForToken(token);
                if (request != null && request.getRequest() instanceof Stack) {
                    @SuppressWarnings("unchecked")
                    final IRequest<? extends Stack> stack = (IRequest<? extends Stack>) request;
                    out.add(stack);
                }
            }
        }
        return out;
    }

    private static IRequest<? extends Stack> matching(final List<IRequest<? extends Stack>> open, final ItemStack kind) {
        for (final IRequest<? extends Stack> request : open) {
            if (sameKind(request.getRequest().getStack(), kind)) {
                return request;
            }
        }
        return null;
    }

    /** The bay's goods are the post's to keep, not the warehouse's to fetch back. */
    @Override
    public void alterItemsToBeKept(final TriConsumer<Predicate<ItemStack>, Integer, Boolean> consumer) {
        final List<ItemStack> kinds = new ArrayList<>();
        for (final Line line : lines) {
            if (kinds.stream().noneMatch(k -> sameKind(k, line.kind))) {
                kinds.add(line.kind);
            }
        }
        for (final ItemStack kind : kinds) {
            consumer.accept(stack -> sameKind(stack, kind), wantedOf(kind), false);
        }
    }

    // ------------------------------------------------------------------ saved

    @Override
    public void serializeNBT(final HolderLookup.@NotNull Provider provider, final @NotNull CompoundTag tag) {
        final ListTag list = new ListTag();
        for (final Line line : lines) {
            final CompoundTag one = new CompoundTag();
            one.putInt("to", line.to);
            one.put("kind", line.kind.copyWithCount(1).save(provider));
            one.putInt("count", line.count);
            one.putString("purpose", line.purpose);
            one.putLong("ref", line.ref);
            list.add(one);
        }
        tag.put(TAG_LINES, list);
    }

    @Override
    public void deserializeNBT(final HolderLookup.@NotNull Provider provider, final @NotNull CompoundTag tag) {
        lines.clear();
        final ListTag list = tag.getList(TAG_LINES, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            final CompoundTag one = list.getCompound(i);
            final ItemStack kind = ItemStack.parseOptional(provider, one.getCompound("kind"));
            final int count = one.getInt("count");
            if (!kind.isEmpty() && count > 0) {
                lines.add(new Line(one.getInt("to"), kind, count, one.contains("purpose") ? one.getString("purpose") : Caravans.SEND,
                        one.getLong("ref")));
            }
        }
    }

    // ------------------------------------------------------------------ what the window is told

    /** A colony the post could send to, or has lines for; {@code reason} is why not, or "". */
    private record Place(int id, String name, boolean ally, int blocks, int ticks, String reason, String bird, int birdTicks,
                         String birdReason) {
        boolean open() {
            return reason.isEmpty();
        }
    }

    /** The nearest colonies a caravan may go to (64 at most), and any other this bay still has lines for. */
    private List<Place> places(final ServerLevel level, final IColony mine) {
        final List<Place> out = new ArrayList<>();
        if (!(building instanceof BuildingCaravanPost post)) {
            return out;
        }
        final Map<Integer, Place> byId = new HashMap<>();
        for (final IColony other : IColonyManager.getInstance().getColonies(level)) {
            if (other.getID() == mine.getID()) {
                continue;
            }
            final int blocks = Caravans.blocksBetween(mine, other);
            final String no = Caravans.cannotReach(level, mine, other.getID());
            final Caravans.BirdPlan bird = Caravans.planBird(level, mine, post, other.getID(), Caravans.BY_BIRD);
            final int ticks = Caravans.tripTicks(post, other);
            byId.put(other.getID(), new Place(other.getID(), other.getName(), Standing.allied(mine, other.getID()), blocks,
                    ticks, no == null ? "" : no, bird.kind() == null ? "" : bird.kind(),
                    Caravans.birdTicks(bird.kind() == null ? Caravans.KIND_PIGEON : bird.kind(), ticks),
                    bird.reason() == null ? "" : bird.reason()));
        }
        final List<Place> sorted = new ArrayList<>(byId.values());
        sorted.sort(Comparator.comparingInt(Place::blocks));
        for (final Place p : sorted) {
            final boolean hasLines = !linesFor(p.id()).isEmpty();
            if ((p.open() && out.size() < MOST_PLACES) || hasLines) {
                out.add(p);
            }
        }
        return out;
    }

    /** A carter as the window shows him: his name, what he is doing, and whether he could go now. */
    private record Carter(String name, String key, String arg, boolean free) {
    }

    /** The status lines that belong to a trip: shown only while he has one. */
    private static final Set<String> TRIP_LINES = Set.of(
            "com.colonies_at_war.caravan.status.loading",
            "com.colonies_at_war.caravan.status.walking",
            "com.colonies_at_war.caravan.status.escort",
            "com.colonies_at_war.caravan.status.road",
            "com.colonies_at_war.caravan.status.home");

    private List<Carter> carters(final ServerLevel level, final IColony mine) {
        final List<Carter> out = new ArrayList<>();
        final List<ICitizenData> free = Caravans.freeCarters(level, mine, building);
        for (final ICitizenData one : Caravans.carters(building)) {
            final Caravans.Trip t = Caravans.tripFor(level, mine.getID(), one.getId());
            final JobCarter job = one.getJob(JobCarter.class);
            String key = job == null ? "com.colonies_at_war.caravan.status.waiting" : job.getStatusKey();
            String arg = job == null ? "" : job.getStatusArg();
            if (t != null && Caravans.OUT.equals(t.phase)) {
                key = "com.colonies_at_war.caravan.status.road";
                arg = t.toName;
            } else if (t != null && Caravans.BACK.equals(t.phase)) {
                key = "com.colonies_at_war.caravan.status.home";
                arg = t.toName;
            } else if (t != null && !"com.colonies_at_war.caravan.status.walking".equals(key)
                    && !"com.colonies_at_war.caravan.status.escort".equals(key)) {
                key = "com.colonies_at_war.caravan.status.loading";
                arg = t.toName;
            } else if (t == null && TRIP_LINES.contains(key)) {
                // home again, and his AI has not reached the post yet to say what he is at
                key = "com.colonies_at_war.caravan.status.waiting";
                arg = "";
            }
            out.add(new Carter(one.getName(), key, arg, free.contains(one)));
        }
        return out;
    }

    private static int ticksLeft(final Caravans.Trip t, final long now) {
        if (Caravans.OUT.equals(t.phase)) {
            return (int) Math.max(0, t.arrive - now);
        }
        if (Caravans.BACK.equals(t.phase)) {
            return (int) Math.max(0, t.home - now);
        }
        return 0;
    }

    @Override
    public void serializeToView(final @NotNull RegistryFriendlyByteBuf buf) {
        final IColony mine = building == null ? null : building.getColony();
        if (mine == null || !(mine.getWorld() instanceof ServerLevel level)) {
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeBoolean(false);
            buf.writeVarInt(0);
            buf.writeBoolean(false);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            buf.writeVarInt(0);
            return;
        }
        final long now = level.getServer().overworld().getGameTime();
        final List<Place> places = places(level, mine);
        final List<Line> all = lines();
        final List<Carter> carters = carters(level, mine);
        final List<Caravans.Trip> trips = Caravans.involving(level, mine.getID());
        buf.writeVarInt(building.getBuildingLevel());
        buf.writeVarInt(BuildingCaravanPost.stacks(building));
        final BuildingCaravanPost here = building instanceof BuildingCaravanPost post ? post : null;
        final CaravanGuardsModule assigned = CaravanGuardsModule.of(here);
        buf.writeVarInt(BuildingCaravanPost.slots(building.getBuildingLevel()));
        buf.writeVarInt(Campaigns.escortFit(mine, here));
        // whether those are the post's own assigned guards, or the War Room's it would borrow
        buf.writeBoolean(assigned != null && assigned.count() > 0);
        buf.writeVarInt(Plunder.count(Caravans.porch(level, mine.getID())));
        buf.writeBoolean(WarConfig.caravans());
        final BuildingCaravanPost loft = building instanceof BuildingCaravanPost post ? post : null;
        buf.writeVarInt(Caravans.birdsAtHome(level, loft, Caravans.KIND_PIGEON));
        buf.writeVarInt(Caravans.kept(loft, Caravans.KIND_PIGEON));
        buf.writeVarInt(Caravans.birdsAtHome(level, loft, Caravans.KIND_EAGLE));
        buf.writeVarInt(Caravans.kept(loft, Caravans.KIND_EAGLE));
        buf.writeVarInt(places.size());
        for (final Place p : places) {
            buf.writeVarInt(p.id());
            buf.writeUtf(p.name());
            buf.writeBoolean(p.ally());
            buf.writeVarInt(p.blocks());
            buf.writeVarInt(p.ticks());
            buf.writeUtf(p.reason());
            buf.writeUtf(p.bird());
            buf.writeVarInt(p.birdTicks());
            buf.writeUtf(p.birdReason());
        }
        buf.writeVarInt(all.size());
        for (final Line line : all) {
            buf.writeVarInt(line.to);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, line.kind);
            buf.writeVarInt(line.count);
            buf.writeVarInt(loaded(line));
            buf.writeUtf(line.purpose);
            buf.writeVarLong(line.ref);
        }
        buf.writeVarInt(carters.size());
        for (final Carter c : carters) {
            buf.writeUtf(c.name());
            buf.writeUtf(c.key());
            buf.writeUtf(c.arg());
            buf.writeBoolean(c.free());
        }
        buf.writeVarInt(trips.size());
        for (final Caravans.Trip t : trips) {
            buf.writeVarLong(t.id);
            buf.writeBoolean(t.from == mine.getID());
            buf.writeUtf(t.from == mine.getID() ? t.toName : t.fromName);
            buf.writeUtf(t.phase);
            buf.writeVarInt(ticksLeft(t, now));
            buf.writeVarInt(t.guards.length);
            buf.writeVarInt(Plunder.count(t.goods));
            buf.writeVarInt(t.robbed);
            buf.writeVarInt(t.setOutWith);
            buf.writeUtf(t.kind);
        }
    }

    /** The post's bay, or null. */
    public static CaravanBayModule of(final IBuilding post) {
        if (post == null) {
            return null;
        }
        try {
            return post.getFirstModuleOccurance(CaravanBayModule.class);
        } catch (final Throwable t) {
            return null;
        }
    }
}

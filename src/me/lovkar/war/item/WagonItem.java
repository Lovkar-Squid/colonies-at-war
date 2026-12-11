package me.lovkar.war.item;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;

/**
 * {@code colonies_at_war:wagon}: the token a caravan wagon's item display shows.
 *
 * <p>It is never in anyone's inventory or the creative tab (like the two messenger birds, whose tokens it copies): a wagon
 * in the world is an {@code item_display} entity carrying this item, and the picture is the item model that the stack's
 * custom model data selects through the {@code overrides} list of {@code models/item/wagon.json}. All of that is written
 * by {@code tools/make_wagons.py}, which is also where the models are drawn.</p>
 *
 * <p>The custom model data is</p>
 * <pre>    cmd = style * 100 + level * 10 + pose</pre>
 * <p>style 0 is B "Merchant", the look everyone gets; 1 is A "Country" and 2 is C "Painted" (looks for supporters,
 * {@link me.lovkar.war.supporters.WagonStyles}) and so is 3, "Mantle"; level is the Caravan Post's level, 2 to 5; pose is 0 or 1, the two
 * positions of the wheels (22.5 degrees apart), swapped while the wagon rolls so the wheels seem to turn. The Mantle wagon has a
 * third pose, 2: its body alone, worn while its moving parts ride on it as displays of their own
 * ({@link me.lovkar.war.campaign.MantleWagon}); its poses 0 and 1 are the whole wagon standing still.</p>
 */
public class WagonItem extends Item {
    public WagonItem(final Properties properties) {
        super(properties.stacksTo(1));
    }

    /** The custom model data of a wagon: style, level, wheel pose. */
    public static int cmd(final int style, final int level, final int pose) {
        return style * 100 + level * 10 + pose;
    }

    public static int styleOf(final int cmd) {
        return cmd / 100;
    }

    public static int levelOf(final int cmd) {
        return cmd / 10 % 10;
    }

    public static int poseOf(final int cmd) {
        return cmd % 10;
    }

    /** The token in this style, level and wheel pose. */
    public static ItemStack stack(final Item item, final int style, final int level, final int pose) {
        final ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(cmd(style, level, pose)));
        return stack;
    }

    /** The custom model data a stack carries, or -1. */
    public static int cmdOf(final ItemStack stack) {
        final CustomModelData data = stack == null ? null : stack.get(DataComponents.CUSTOM_MODEL_DATA);
        return data == null ? -1 : data.value();
    }
}

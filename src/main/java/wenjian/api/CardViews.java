package wenjian.api;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Register during mod setup on both sides. Only the logical server calls the print provider.
 * A provider can decline by returning null. No copy is registered in the book archive. */
public final class CardViews {
    private CardViews() {}
    private static final ConcurrentHashMap<ResourceLocation, BiFunction<ServerPlayer,ItemStack,CardFace>> VIEWS=new ConcurrentHashMap<>();
    public static void register(ResourceLocation item, BiFunction<ServerPlayer,ItemStack,CardFace> provider) {
        if(VIEWS.putIfAbsent(item,provider)!=null) throw new IllegalStateException("Duplicate card view: "+item);
    }
    public static boolean accepts(ItemStack stack) {
        return stack.getCount()==1 && !stack.isEmpty() && VIEWS.containsKey(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }
    public static CardFace print(ServerPlayer owner,ItemStack stack) {
        if(!accepts(stack))return null;
        try {
            return VIEWS.get(BuiltInRegistries.ITEM.getKey(stack.getItem())).apply(owner,stack.copy());
        } catch (RuntimeException invalid) {
            return null;
        }
    }
}

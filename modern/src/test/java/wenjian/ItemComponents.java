package wenjian;

import net.minecraft.core.registries.BuiltInRegistries;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.server.RegistryLayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.tags.TagLoader;
import net.neoforged.neoforge.registries.DataPackRegistriesHooks;

/** FML's JUnit launcher registers items but does not run a world resource reload. */
public final class ItemComponents {
    private ItemComponents() {}
    private static RegistryAccess.Frozen registry;
    public static synchronized RegistryAccess.Frozen bind() {
        if (registry != null) return registry;
        var layers = RegistryLayer.createRegistryAccess();
        try (var pack = new MultiPackResourceManager(PackType.SERVER_DATA, List.of(ServerPacksSource.createVanillaPackSource()))) {
            var access = layers.getAccessForLoading(RegistryLayer.WORLDGEN);
            var tags = TagLoader.loadTagsForExistingRegistries(pack, access);
            var worldgen = RegistryDataLoader.load(pack, TagLoader.buildUpdatedLookups(access, tags),
                    DataPackRegistriesHooks.getDataPackRegistries(), Runnable::run, tags).join();
            tags.forEach(tag -> tag.apply());
            var registries = layers.replaceFrom(RegistryLayer.WORLDGEN, worldgen).compositeAccess();
            BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(registries).forEach(entry -> entry.apply());
            registry = registries;
            return registry;
        }
    }
}

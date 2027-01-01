package wenjian;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.InputStreamReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.advancements.Advancement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.junit.jupiter.api.Test;
import wenjian.gru.DocumentPolicy;
import static org.junit.jupiter.api.Assertions.*;

class ResourceTest {
    @Test void placedCopiesPersistTheirHandleWithoutSendingItToBystanders() {
        var registries = ItemComponents.bind();
        var book = new ItemStack(Wenjian.JOURNAL.get());
        var archive = new Archive();
        archive.bind(book,null).leaves[0] = "玩家私有手记";
        var id = Archive.id(book);
        assertNotNull(id);
        var pos = new BlockPos(3,65,2);
        var state = Wenjian.PLACED.get().defaultBlockState().setValue(PlacedBook.KIND,3);
        var placed = new PlacedBook.Copy(pos,state);
        placed.put(book);
        var saved = placed.saveWithFullMetadata(registries);
        assertFalse(saved.toString().contains("玩家私有手记"));
        var restored = assertInstanceOf(PlacedBook.Copy.class, BlockEntity.loadStatic(pos,state,saved,registries));
        assertFalse(restored.getUpdateTag(registries).contains("Book"));
        assertEquals(id, Archive.id(restored.take()));
        assertTrue(restored.take().isEmpty());
    }

    private JsonObject json(String path) throws IOException {
        var stream = getClass().getResourceAsStream(path);
        assertNotNull(stream, path);
        try (var input = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(input).getAsJsonObject();
        }
    }

    @Test void recordsCraftAfterRegistryAndComponentLoading() throws IOException {
        var ops = ItemComponents.bind().createSerializationContext(JsonOps.INSTANCE);
        for (String id : List.of("field_notebook", "statement")) {
            var recipe = Recipe.CODEC.parse(ops, json("/data/wenjian/recipe/" + id + ".json")).getOrThrow();
            var craft = assertInstanceOf(ShapelessRecipe.class, recipe);
            boolean journal = id.equals("field_notebook");
            var input = CraftingInput.of(2, 2, List.of(new ItemStack(Items.FEATHER), new ItemStack(Items.INK_SAC),
                    new ItemStack(journal ? Items.COPPER_INGOT : Items.RED_DYE), new ItemStack(journal ? Items.BOOK : Items.PAPER)));
            assertTrue(craft.matches(input, null));
            var result = craft.assemble(input);
            assertEquals(Identifier.fromNamespaceAndPath("wenjian", id), result.get(DataComponents.ITEM_MODEL));
            assertEquals(1, result.getMaxStackSize());
            Advancement.CODEC.parse(ops, json("/data/wenjian/advancement/recipes/misc/" + id + ".json")).getOrThrow();
        }
    }

    @Test void coverDefinitionsAndLegacyBinderThresholdsExist() throws IOException {
        for (var cover : DocumentPolicy.Cover.values()) {
            var definition = json("/assets/wenjian/items/" + cover.model + ".json").getAsJsonObject("model");
            assertEquals("wenjian:item/" + cover.model, definition.get("model").getAsString());
            json("/assets/wenjian/models/item/" + cover.model + ".json");
        }
        var binder = json("/assets/wenjian/items/binder.json").getAsJsonObject("model");
        assertEquals("minecraft:range_dispatch", binder.get("type").getAsString());
        int threshold = 19701;
        for (var entry : binder.getAsJsonArray("entries")) {
            assertEquals(threshold++, entry.getAsJsonObject().get("threshold").getAsInt());
        }
        assertEquals(19706, threshold);
    }
}

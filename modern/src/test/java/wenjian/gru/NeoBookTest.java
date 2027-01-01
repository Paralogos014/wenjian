package wenjian.gru;

import net.minecraft.core.UUIDUtil;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.*;
import org.junit.jupiter.api.*;
import wenjian.reader.Shelf;
import wenjian.gru.DocumentPolicy.Cover;
import static net.minecraft.core.component.DataComponents.*;
import static org.junit.jupiter.api.Assertions.*;

class NeoBookTest {
    @BeforeAll static void bootstrap() { wenjian.ItemComponents.bind(); }
    private static ItemStack cloneBook(ItemStack written){
        var slots=NonNullList.withSize(9,ItemStack.EMPTY);
        slots.set(0,written);slots.set(1,new ItemStack(Items.WRITABLE_BOOK));slots.set(2,new ItemStack(Items.WRITABLE_BOOK));
        var recipe=new BookCloningRecipe(Ingredient.of(Items.WRITTEN_BOOK),Ingredient.of(Items.WRITABLE_BOOK),
                BookCloningRecipe.DEFAULT_BOOK_GENERATION_RANGES,new ItemStackTemplate(Items.WRITTEN_BOOK));
        var input=CraftingInput.of(3,3,slots);
        // Generation limits moved into the matching phase of vanilla crafting.
        return recipe.matches(input,null) ? recipe.assemble(input) : ItemStack.EMPTY;
    }
    @Test void stylesArePerStackAndReversible(){
        var normal=new ItemStack(Items.BOOK);
        assertEquals(64,normal.getMaxStackSize());
        for(var cover:Cover.values()){
            var blank=Books.styled(normal,cover);
            assertTrue(blank.is(Items.BOOK));assertTrue(Books.blank(blank));assertTrue(Books.plain(blank));
            assertEquals(1,blank.getMaxStackSize());assertEquals(cover,Books.cover(blank));
            assertTrue(ItemStack.isSameItemSameComponents(normal,Books.styled(blank,null)));
        }
        assertNull(Books.cover(normal));assertEquals(64,normal.getMaxStackSize());
    }
    @Test void signedDocumentCopiesAndStacksUsingVanillaRecipe(){
        var edition=new Library.Edition(UUID.randomUUID(),UUID.randomUUID(),1,new Shelf.Ref("secret.pdf","hash",1),
                DocumentPolicy.parse("{\"id\":\"file\"}"),true,0,false,false,0);
        var blank=Books.styled(new ItemStack(Items.BOOK),Cover.SLIP);
        blank.set(CUSTOM_NAME,Component.literal("secret.pdf"));
        var signed=Books.signed(blank,Cover.SLIP,edition,"Max");
        assertTrue(signed.is(Items.WRITTEN_BOOK));assertEquals(16,signed.getMaxStackSize());
        assertEquals(Cover.SLIP.title,signed.get(WRITTEN_BOOK_CONTENT).title().raw());
        assertNull(signed.get(CUSTOM_NAME));assertFalse(Books.plain(signed));
        assertFalse(signed.get(CUSTOM_DATA).copyTag().toString().contains("secret"));
        assertThrows(IllegalArgumentException.class,()->Books.styled(signed,Cover.BINDER));
        var copy=cloneBook(signed);
        assertEquals(2,copy.getCount());assertEquals(edition.key(),Books.id(copy));
        assertEquals(Cover.SLIP,Books.cover(copy));assertEquals(1,copy.get(WRITTEN_BOOK_CONTENT).generation());
        assertTrue(ItemStack.isSameItemSameComponents(copy,cloneBook(signed)));
        var last=cloneBook(copy.copyWithCount(1));
        assertEquals(2,last.get(WRITTEN_BOOK_CONTENT).generation());assertTrue(cloneBook(last.copyWithCount(1)).isEmpty());
    }
    @Test void leaveForeignBooksAlone(){
        assertFalse(Books.handles(new ItemStack(Items.BOOK,2)));
        assertFalse(Books.handles(new ItemStack(Items.WRITABLE_BOOK)));
        assertFalse(Books.handles(new ItemStack(Items.WRITTEN_BOOK)));
        var foreign=new ItemStack(Items.BOOK);
        CustomData.update(CUSTOM_DATA,foreign,data->data.store("WenjianCopy", UUIDUtil.CODEC, UUID.randomUUID()));
        assertFalse(Books.handles(foreign));
        var modified=new ItemStack(Items.BOOK);
        modified.set(MAX_STACK_SIZE,13);
        assertFalse(Books.handles(modified));
    }
}
